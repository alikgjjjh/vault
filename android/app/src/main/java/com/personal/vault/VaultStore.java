package com.personal.vault;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * الخزنة المشفّرة.
 *  - اشتقاق المفتاح: PBKDF2-HMAC-SHA256 بـ 600,000 تكرار وملح عشوائي 16 بايت.
 *  - التشفير: AES-256-GCM مع IV جديد في كل حفظ.
 *  - الملف: JSON فيه (الملح، IV، النص المشفّر) فقط، ولا شيء بنص صريح.
 *  - الكتابة ذرّية (ملف مؤقت ثم إعادة تسمية) مع نسخة .bak من الملف السابق.
 *  - المفتاح والسجلات المفكوكة تبقى في الذاكرة فقط وتُمسح عند القفل.
 */
public final class VaultStore {
    private static final String FILE = "vault.json";
    private static final String BAK = "vault.json.bak";
    private static final int ITERATIONS = 600_000;
    private static final long AUTO_LOCK_MS = 5 * 60 * 1000L;
    private static final byte[] AAD = "vault-v1".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RNG = new SecureRandom();

    private static VaultStore instance;

    public static synchronized VaultStore get(Context ctx) {
        if (instance == null) instance = new VaultStore(ctx.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private byte[] key;                 // null = مقفلة
    private byte[] salt;
    private int iterations = ITERATIONS;
    private final List<Entry> entries = new ArrayList<>();
    private long lastActivity;
    private long lastAuth;              // آخر تحقق (كلمة رئيسية أو بصمة)
    private static final long AUTH_WINDOW_MS = 45_000L;

    private VaultStore(Context ctx) { this.ctx = ctx; }

    // ---------- تأخير بعد المحاولات الخاطئة ----------
    private android.content.SharedPreferences tsp() {
        return ctx.getSharedPreferences("vault_throttle", Context.MODE_PRIVATE);
    }

    /** كم بقي من الانتظار (بالملّي ثانية) قبل السماح بمحاولة كلمة رئيسية جديدة. */
    public synchronized long throttleWaitMs() {
        long w = tsp().getLong("until", 0L) - System.currentTimeMillis();
        return w > 0 ? w : 0;
    }

    private void noteFail() {
        android.content.SharedPreferences sp = tsp();
        int n = sp.getInt("fails", 0) + 1;
        long until = 0L;
        if (n >= 5) {
            long sec = Math.min(3600L, 30L << Math.min(n - 5, 7));
            until = System.currentTimeMillis() + sec * 1000L;
        }
        sp.edit().putInt("fails", n).putLong("until", until).apply();
    }

    private void noteOk() { tsp().edit().clear().apply(); }

    private File file() { return new File(ctx.getFilesDir(), FILE); }
    private File bak() { return new File(ctx.getFilesDir(), BAK); }

    public synchronized boolean exists() { return file().exists(); }

    public synchronized boolean isUnlocked() {
        if (key == null) return false;
        if (System.currentTimeMillis() - lastActivity > AUTO_LOCK_MS) {
            lock();
            return false;
        }
        return true;
    }

    private void touch() { lastActivity = System.currentTimeMillis(); }

    public synchronized void markAuth() { lastAuth = System.currentTimeMillis(); }

    /** هل تحقق المستخدم قبل أقل من 45 ثانية؟ */
    public synchronized boolean recentAuth(long maxAgeMs) {
        return key != null && System.currentTimeMillis() - lastAuth <= maxAgeMs;
    }

    public File vaultFile() { return file(); }

    /** يفتح نسخة احتياطية بكلمتها ويعيد عدد العناصر، دون أن يغيّر الخزنة. -1 = كلمة خاطئة أو ملف تالف. */
    public int checkBackup(File backup, String password) {
        try {
            JSONObject h = new JSONObject(readAll(backup));
            byte[] s = Base64.decode(h.getString("salt"), Base64.NO_WRAP);
            byte[] k = derive(password, s, h.getInt("iter"));
            List<Entry> list = decrypt(h, k);
            Arrays.fill(k, (byte) 0);
            return list.size();
        } catch (Exception e) {
            return -1;
        }
    }

    public synchronized boolean recentAuth() {
        return key != null && System.currentTimeMillis() - lastAuth <= AUTH_WINDOW_MS;
    }

    public synchronized boolean verifyKey(byte[] k) {
        return key != null && java.security.MessageDigest.isEqual(k, key);
    }

    public synchronized boolean verifyPassword(String pw) {
        if (key == null) return false;
        if (throttleWaitMs() > 0) return false;
        try {
            byte[] d = derive(pw, salt, iterations);
            boolean ok = java.security.MessageDigest.isEqual(d, key);
            Arrays.fill(d, (byte) 0);
            if (ok) noteOk(); else noteFail();
            return ok;
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized Entry get(String id) {
        requireUnlocked();
        touch();
        for (Entry e : entries) if (e.id.equals(id)) return e;
        return null;
    }

    public synchronized void lock() {
        if (key != null) Arrays.fill(key, (byte) 0);
        key = null;
        lastAuth = 0;
        entries.clear();
    }

    // ---------- إنشاء وفتح ----------

    public synchronized void create(String password) throws Exception {
        if (exists()) throw new IllegalStateException("exists");
        salt = new byte[16];
        RNG.nextBytes(salt);
        iterations = ITERATIONS;
        key = derive(password, salt, iterations);
        entries.clear();
        touch();
        markAuth();
        save();
    }

    public synchronized boolean unlock(String password) {
        if (throttleWaitMs() > 0) return false;
        try {
            JSONObject h = new JSONObject(readAll(file()));
            byte[] s = Base64.decode(h.getString("salt"), Base64.NO_WRAP);
            int it = h.getInt("iter");
            byte[] k = derive(password, s, it);
            List<Entry> list = decrypt(h, k);
            lock();
            salt = s;
            iterations = it;
            key = k;
            entries.addAll(list);
            touch();
            markAuth();
            noteOk();
            return true;
        } catch (Exception e) {
            noteFail();
            return false;
        }
    }

    /** فتح بمفتاح جاهز (من البصمة). يرجع false لو المفتاح لا يطابق الخزنة. */
    public synchronized boolean unlockWithKey(byte[] k) {
        try {
            JSONObject h = new JSONObject(readAll(file()));
            byte[] s = Base64.decode(h.getString("salt"), Base64.NO_WRAP);
            int it = h.getInt("iter");
            List<Entry> list = decrypt(h, k);
            lock();
            salt = s;
            iterations = it;
            key = Arrays.copyOf(k, k.length);
            entries.addAll(list);
            touch();
            markAuth();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized byte[] copyKey() {
        requireUnlocked();
        return Arrays.copyOf(key, key.length);
    }

    // ---------- السجلات ----------

    public synchronized List<Entry> list() {
        requireUnlocked();
        touch();
        return new ArrayList<>(entries);
    }

    public synchronized List<Entry> match(String webDomain, String pkg) {
        requireUnlocked();
        touch();
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) if (e.matches(webDomain, pkg)) out.add(e);
        return out;
    }

    public synchronized void put(Entry e) throws Exception {
        requireUnlocked();
        e.updated = System.currentTimeMillis();
        boolean found = false;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id.equals(e.id)) { entries.set(i, e); found = true; break; }
        }
        if (!found) entries.add(e);
        touch();
        save();
    }

    public synchronized void remove(String id) throws Exception {
        requireUnlocked();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id.equals(id)) { entries.remove(i); break; }
        }
        touch();
        save();
    }

    public synchronized boolean changePassword(String oldPw, String newPw) throws Exception {
        requireUnlocked();
        byte[] check = derive(oldPw, salt, iterations);
        boolean ok = java.security.MessageDigest.isEqual(check, key);
        Arrays.fill(check, (byte) 0);
        if (!ok) return false;
        byte[] newSalt = new byte[16];
        RNG.nextBytes(newSalt);
        byte[] newKey = derive(newPw, newSalt, ITERATIONS);
        Arrays.fill(key, (byte) 0);
        key = newKey;
        salt = newSalt;
        iterations = ITERATIONS;
        touch();
        save();
        return true;
    }

    // ---------- النسخ الاحتياطي ----------

    /** الملف المشفّر نفسه، آمن للتصدير. */
    public synchronized File exportFile() throws Exception {
        requireUnlocked();
        save(); // نتأكد أن الملف يطابق الذاكرة
        File out = new File(ctx.getCacheDir(), "vault-backup.json");
        copy(file(), out);
        return out;
    }

    /** يتحقق من كلمة سر النسخة ثم يستبدل بها الخزنة الحالية. */
    public synchronized boolean restore(File backup, String password) {
        try {
            String text = readAll(backup);
            JSONObject h = new JSONObject(text);
            byte[] s = Base64.decode(h.getString("salt"), Base64.NO_WRAP);
            int it = h.getInt("iter");
            byte[] k = derive(password, s, it);
            decrypt(h, k); // يرمي استثناء لو الكلمة خطأ
            if (file().exists()) copy(file(), bak());
            copy(backup, file());
            lock();
            noteOk(); // كلمة النسخة صحيحة أصلاً، فلا نحجب الفتح بسبب محاولات سابقة
            return unlock(password);
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- الداخلي ----------

    private void requireUnlocked() {
        if (!isUnlocked()) throw new IllegalStateException("locked");
    }

    private static byte[] derive(String password, byte[] salt, int iter) throws Exception {
        char[] pw = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(pw, salt, iter, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
            Arrays.fill(pw, '\0');
        }
    }

    private void save() throws Exception {
        JSONArray arr = new JSONArray();
        for (Entry e : entries) arr.put(e.toJson());
        byte[] plain = arr.toString().getBytes(StandardCharsets.UTF_8);

        byte[] iv = new byte[12];
        RNG.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(AAD);
        byte[] ct = c.doFinal(plain);
        Arrays.fill(plain, (byte) 0);

        JSONObject h = new JSONObject();
        h.put("v", 1);
        h.put("kdf", "PBKDF2-HMAC-SHA256");
        h.put("iter", iterations);
        h.put("salt", Base64.encodeToString(salt, Base64.NO_WRAP));
        h.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
        h.put("ct", Base64.encodeToString(ct, Base64.NO_WRAP));

        File tmp = new File(ctx.getFilesDir(), FILE + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(h.toString().getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        }
        if (file().exists()) copy(file(), bak());
        if (!tmp.renameTo(file())) throw new java.io.IOException("rename failed");
        AutoBackup.onSaved(ctx, file());
    }

    private static List<Entry> decrypt(JSONObject h, byte[] k) throws Exception {
        byte[] iv = Base64.decode(h.getString("iv"), Base64.NO_WRAP);
        byte[] ct = Base64.decode(h.getString("ct"), Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(AAD);
        byte[] plain = c.doFinal(ct);
        try {
            JSONArray arr = new JSONArray(new String(plain, StandardCharsets.UTF_8));
            List<Entry> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) out.add(Entry.fromJson(arr.getJSONObject(i)));
            return out;
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    private static String readAll(File f) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static void copy(File from, File to) throws Exception {
        java.nio.file.Files.copy(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
