package com.personal.vault;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.view.autofill.AutofillManager;

import androidx.activity.result.ActivityResult;
import androidx.core.content.FileProvider;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.io.FileOutputStream;

@CapacitorPlugin(name = "Vault")
public class VaultPlugin extends Plugin {

    private VaultStore store() { return VaultStore.get(getContext()); }

    private boolean guard(PluginCall call) {
        if (!store().isUnlocked()) {
            call.reject("locked", "locked");
            return false;
        }
        return true;
    }

    /** عمليات الأسرار تتطلب تحققاً حديثاً (بصمة أو كلمة رئيسية) حتى والخزنة مفتوحة. */
    private boolean needAuth(PluginCall call) {
        if (!guard(call)) return false;
        if (VaultPrefs.revealAuth(getContext()) && !store().recentAuth()) {
            call.reject("reauth", "reauth");
            return false;
        }
        return true;
    }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject r = new JSObject();
        r.put("exists", store().exists());
        r.put("unlocked", store().isUnlocked());
        boolean af = false, bs = false;
        try {
            AutofillManager am = getContext().getSystemService(AutofillManager.class);
            af = am != null && am.hasEnabledAutofillServices();
        } catch (Throwable ignored) { }
        try { bs = BioAuth.supported(getContext()); } catch (Throwable ignored) { }
        r.put("autofillEnabled", af);
        r.put("bioSupported", bs);
        r.put("bioEnabled", BioAuth.enabled(getContext()));
        r.put("bioReason", BioAuth.reason(getContext()));
        r.put("bioDetail", BioAuth.lastError);
        r.put("revealAuth", VaultPrefs.revealAuth(getContext()));
        r.put("lockAfter", VaultPrefs.lockAfterSec(getContext()));
        r.put("strictFill", VaultPrefs.strictFill(getContext()));
        r.put("phrase", VaultPrefs.phrase(getContext()));
        r.put("clipSec", VaultPrefs.clipSec(getContext()));
        r.put("lastBackup", VaultPrefs.lastBackup(getContext()));
        r.put("journalLock", VaultPrefs.journalLock(getContext()));
        r.put("remindHour", VaultPrefs.remindHour(getContext()));
        r.put("remindMin", VaultPrefs.remindMin(getContext()));
        r.put("autoOn", !VaultPrefs.autoUri(getContext()).isEmpty());
        r.put("autoName", autoName());
        r.put("autoLast", VaultPrefs.autoLast(getContext()));
        r.put("autoErr", VaultPrefs.autoErr(getContext()));
        r.put("throttleWait", (int) (store().throttleWaitMs() / 1000L));
        call.resolve(r);
    }

    /** إعدادات الأمان غير السرّية: الوضع الصارم وعبارة الأمان. */
    @PluginMethod
    public void setPrefs(PluginCall call) {
        if (call.hasOption("strictFill")) VaultPrefs.setStrictFill(getContext(), Boolean.TRUE.equals(call.getBoolean("strictFill")));
        if (call.hasOption("revealAuth")) VaultPrefs.setRevealAuth(getContext(), Boolean.TRUE.equals(call.getBoolean("revealAuth")));
        if (call.hasOption("lockAfter")) VaultPrefs.setLockAfterSec(getContext(), call.getInt("lockAfter", 60));
        if (call.hasOption("phrase")) VaultPrefs.setPhrase(getContext(), call.getString("phrase", ""));
        if (call.hasOption("journalLock")) VaultPrefs.setJournalLock(getContext(), Boolean.TRUE.equals(call.getBoolean("journalLock")));
        if (call.hasOption("clipSec")) VaultPrefs.setClipSec(getContext(), call.getInt("clipSec", 30));
        call.resolve();
    }

    // ---------- البصمة ----------

    @SuppressLint("NewApi")
    @PluginMethod
    public void enableBiometric(PluginCall call) {
        if (!guard(call)) return;
        if (Build.VERSION.SDK_INT < 30 || !BioAuth.supported(getContext())) { call.reject("unsupported"); return; }
        final byte[] k;
        try {
            k = store().copyKey();
        } catch (Exception e) {
            call.reject("locked", "locked");
            return;
        }
        getActivity().runOnUiThread(() -> BioAuth.enable(getActivity(), k, (ok, key, err) -> {
            Arrays.fill(k, (byte) 0);
            JSObject r = new JSObject();
            r.put("ok", ok);
            if (!ok) r.put("error", err);
            call.resolve(r);
        }));
    }

    @PluginMethod
    public void disableBiometric(PluginCall call) {
        BioAuth.disable(getContext());
        call.resolve();
    }

    @SuppressLint("NewApi")
    @PluginMethod
    public void unlockBiometric(PluginCall call) {
        if (Build.VERSION.SDK_INT < 30 || !BioAuth.supported(getContext()) || !BioAuth.enabled(getContext())) {
            call.reject("unsupported");
            return;
        }
        getActivity().runOnUiThread(() -> BioAuth.unlock(getActivity(), (good, key, err) -> {
            boolean opened = false;
            if (good && key != null) {
                opened = store().unlockWithKey(key);
                Arrays.fill(key, (byte) 0);
                if (!opened) BioAuth.disable(getContext());
            }
            JSObject r = new JSObject();
            r.put("ok", opened);
            if (!opened) r.put("error", good ? "stale" : err);
            call.resolve(r);
        }));
    }

    @PluginMethod
    public void create(PluginCall call) {
        String pw = call.getString("password");
        if (pw == null || pw.length() < 8) { call.reject("weak"); return; }
        new Thread(() -> {
            try {
                store().create(pw);
                call.resolve();
            } catch (Exception e) {
                call.reject("create_failed");
            }
        }).start();
    }

    @PluginMethod
    public void unlock(PluginCall call) {
        String pw = call.getString("password");
        if (pw == null) { call.reject("bad"); return; }
        new Thread(() -> {
            boolean ok = store().unlock(pw);
            JSObject r = new JSObject();
            r.put("ok", ok);
            int wait = (int) (store().throttleWaitMs() / 1000L);
            if (!ok && wait > 0) { r.put("throttled", true); r.put("wait", wait + 1); }
            call.resolve(r);
        }).start();
    }

    @PluginMethod
    public void lock(PluginCall call) {
        store().lock();
        call.resolve();
    }

    @PluginMethod
    public void list(PluginCall call) {
        if (!guard(call)) return;
        try {
            JSArray arr = new JSArray();
            for (Entry e : store().list()) arr.put(e.toMeta());
            JSObject r = new JSObject();
            r.put("entries", arr);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("list_failed");
        }
    }

    /** سجل كامل بأسراره، بعد تحقق حديث. */
    @PluginMethod
    public void get(PluginCall call) {
        if (!needAuth(call)) return;
        try {
            Entry e = store().get(call.getString("id", ""));
            if (e == null) { call.reject("not_found"); return; }
            if ("journal".equals(e.type) && VaultPrefs.journalLock(getContext()) && !store().recentAuth(10000L)) {
                call.reject("reauth", "reauth");
                return;
            }
            call.resolve(new JSObject(e.toJsonLite().toString()));
        } catch (Exception e) {
            call.reject("get_failed");
        }
    }

    /** فحص صحة كلمات المرور: يعيد معرّفات فقط (بلا أي سر)، بعد تحقق حديث. */
    @PluginMethod
    public void health(PluginCall call) {
        if (!needAuth(call)) return;
        try {
            HashMap<String, List<String>> byPw = new HashMap<>();
            JSArray weak = new JSArray();
            JSArray old = new JSArray();
            JSArray reused = new JSArray();
            long now = System.currentTimeMillis();
            long sixMonths = 180L * 24L * 3600L * 1000L;
            for (Entry e : store().list()) {
                if (!"login".equals(e.type) || e.deleted > 0) continue;
                String pw = e.password == null ? "" : e.password;
                if (pw.isEmpty()) continue;
                if (isWeakPassword(pw)) weak.put(e.id);
                if (now - e.updated > sixMonths) old.put(e.id);
                List<String> ids = byPw.get(pw);
                if (ids == null) { ids = new ArrayList<>(); byPw.put(pw, ids); }
                ids.add(e.id);
            }
            for (List<String> ids : byPw.values()) {
                if (ids.size() > 1) for (String id : ids) reused.put(id);
            }
            JSObject r = new JSObject();
            r.put("weak", weak);
            r.put("old", old);
            r.put("reused", reused);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("health_failed");
        }
    }

    private static boolean isWeakPassword(String p) {
        if (p.length() < 10) return true;
        int classes = 0;
        boolean lower = false, upper = false, digit = false, other = false;
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c >= 'a' && c <= 'z') lower = true;
            else if (c >= 'A' && c <= 'Z') upper = true;
            else if (c >= '0' && c <= '9') digit = true;
            else other = true;
        }
        if (lower) classes++;
        if (upper) classes++;
        if (digit) classes++;
        if (other) classes++;
        if (classes < 2 && p.length() < 16) return true;
        for (int i = 0; i + 2 < p.length(); i++) {
            if (p.charAt(i) == p.charAt(i + 1) && p.charAt(i) == p.charAt(i + 2)) return true;
        }
        return false;
    }

    @PluginMethod
    public void reauthPassword(PluginCall call) {
        if (!guard(call)) return;
        String pw = call.getString("password");
        if (pw == null) { call.reject("bad"); return; }
        new Thread(() -> {
            boolean ok = store().verifyPassword(pw);
            if (ok) store().markAuth();
            JSObject r = new JSObject();
            r.put("ok", ok);
            int wait = (int) (store().throttleWaitMs() / 1000L);
            if (!ok && wait > 0) { r.put("throttled", true); r.put("wait", wait + 1); }
            call.resolve(r);
        }).start();
    }

    @SuppressLint("NewApi")
    @PluginMethod
    public void reauthBiometric(PluginCall call) {
        if (!guard(call)) return;
        if (Build.VERSION.SDK_INT < 30 || !BioAuth.supported(getContext()) || !BioAuth.enabled(getContext())) {
            call.reject("unsupported");
            return;
        }
        getActivity().runOnUiThread(() -> BioAuth.unlock(getActivity(), (good, key, err) -> {
            boolean ok = false;
            if (good && key != null) {
                ok = store().verifyKey(key);
                Arrays.fill(key, (byte) 0);
                if (ok) store().markAuth();
            }
            JSObject r = new JSObject();
            r.put("ok", ok);
            if (!ok) r.put("error", good ? "stale" : err);
            call.resolve(r);
        }));
    }

    @PluginMethod
    public void save(PluginCall call) {
        if (!needAuth(call)) return;
        try {
            JSObject o = call.getObject("entry");
            Entry e = Entry.fromJson(o);
            if (o.optString("id", "").isEmpty()) e.id = Entry.create().id;
            e.mergeAttsFrom(store().get(e.id));
            long total = 0;
            for (int i = 0; i < e.atts.length(); i++) total += e.atts.optJSONObject(i).optString("data", "").length();
            if (total > 14_000_000L) { call.reject("too_big", "too_big"); return; }
            store().put(e);
            call.resolve(new JSObject(e.toJsonLite().toString()));
        } catch (Exception e) {
            call.reject("save_failed");
        }
    }

    @PluginMethod
    public void remove(PluginCall call) {
        if (!needAuth(call)) return;
        try {
            store().remove(call.getString("id"));
            call.resolve();
        } catch (Exception e) {
            call.reject("remove_failed");
        }
    }

    @PluginMethod
    public void changePassword(PluginCall call) {
        if (!guard(call)) return;
        String oldPw = call.getString("oldPassword");
        String newPw = call.getString("newPassword");
        if (oldPw == null || newPw == null || newPw.length() < 8) { call.reject("weak"); return; }
        new Thread(() -> {
            try {
                boolean ok = store().changePassword(oldPw, newPw);
                if (ok) BioAuth.disable(getContext()); // المفتاح تغيّر، تُفعَّل البصمة من جديد
                JSObject r = new JSObject();
                r.put("ok", ok);
                call.resolve(r);
            } catch (Exception e) {
                call.reject("change_failed");
            }
        }).start();
    }

    /** نسخ سر إلى الحافظة، تُمسح بعد المدة المختارة في الإعدادات (الافتراضي 30 ثانية). */
    @PluginMethod
    public void copySecret(PluginCall call) {
        String text = call.getString("text", "");
        ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("vault", text);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        cm.setPrimaryClip(clip);
        final long clearMs = VaultPrefs.clipSec(getContext()) * 1000L;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                ClipData cur = cm.getPrimaryClip();
                if (cur != null && cur.getItemCount() > 0 && text.contentEquals(cur.getItemAt(0).coerceToText(getContext()))) {
                    cm.clearPrimaryClip();
                }
            } catch (Exception ignored) { }
        }, clearMs);
        call.resolve();
    }

    @PluginMethod
    public void openAutofillSettings(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                    Uri.parse("package:" + getContext().getPackageName()));
            getActivity().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject("no_settings");
        }
    }

    // ---------- النسخ الاحتياطي ----------

    /** يشارك ملف النسخة المشفّر (احفظه في Drive أو أرسله لنفسك). */
    @PluginMethod
    public void exportBackup(PluginCall call) {
        if (!needAuth(call)) return;
        try {
            File f = store().exportFile();
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/json");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(send, "حفظ النسخة الاحتياطية المشفّرة"));
            VaultPrefs.markBackup(getContext());
            call.resolve();
        } catch (Exception e) {
            call.reject("export_failed");
        }
    }

    @PluginMethod
    public void pickBackup(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(call, i, "pickBackupResult");
    }

    @ActivityCallback
    private void pickBackupResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) {
            call.reject("cancelled");
            return;
        }
        try (InputStream in = getContext().getContentResolver().openInputStream(result.getData().getData());
             OutputStream out = new FileOutputStream(new File(getContext().getCacheDir(), "pending-restore.json"))) {
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 20L * 1024 * 1024) throw new java.io.IOException("too big");
                out.write(buf, 0, n);
            }
            call.resolve();
        } catch (Exception e) {
            call.reject("read_failed");
        }
    }

    /** يختار ملفاً نصياً (CSV) ويعيد محتواه للواجهة فقط، دون حفظه في أي مكان. */
    @PluginMethod
    public void pickText(PluginCall call) {
        if (!guard(call)) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(call, i, "pickTextResult");
    }

    @ActivityCallback
    private void pickTextResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) {
            call.reject("cancelled");
            return;
        }
        try (InputStream in = getContext().getContentResolver().openInputStream(result.getData().getData())) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 5L * 1024 * 1024) throw new java.io.IOException("too big");
                out.write(buf, 0, n);
            }
            JSObject r = new JSObject();
            r.put("text", new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            call.resolve(r);
        } catch (Exception e) {
            call.reject("read_failed");
        }
    }

    @PluginMethod
    public void applyBackup(PluginCall call) {
        String pw = call.getString("password");
        if (pw == null) { call.reject("bad"); return; }
        new Thread(() -> {
            File f = new File(getContext().getCacheDir(), "pending-restore.json");
            boolean ok = f.exists() && store().restore(f, pw);
            if (ok) { BioAuth.disable(getContext()); VaultPrefs.markBackup(getContext()); }
            f.delete();
            JSObject r = new JSObject();
            r.put("ok", ok);
            call.resolve(r);
        }).start();
    }

    // ---------- النسخ التلقائي إلى مجلد ----------

    private String autoName() {
        try {
            String u = VaultPrefs.autoUri(getContext());
            if (u.isEmpty()) return "";
            String id = android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(u));
            int c = id.indexOf(':');
            return c >= 0 ? id.substring(c + 1) : id;
        } catch (Throwable t) {
            return "";
        }
    }

    @PluginMethod
    public void pickBackupFolder(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        startActivityForResult(call, i, "pickFolderResult");
    }

    @ActivityCallback
    private void pickFolderResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) {
            call.reject("cancelled");
            return;
        }
        final Uri uri = result.getData().getData();
        new Thread(() -> {
            try {
                getContext().getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                VaultPrefs.setAutoUri(getContext(), uri.toString());
                boolean ok = AutoBackup.runNow(getContext(), store().vaultFile());
                JSObject r = new JSObject();
                r.put("ok", ok);
                r.put("name", autoName());
                call.resolve(r);
            } catch (Throwable t) {
                call.reject("folder_failed");
            }
        }).start();
    }

    @PluginMethod
    public void clearBackupFolder(PluginCall call) {
        try {
            String u = VaultPrefs.autoUri(getContext());
            if (!u.isEmpty()) {
                getContext().getContentResolver().releasePersistableUriPermission(Uri.parse(u),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            }
        } catch (Throwable ignored) { }
        VaultPrefs.setAutoUri(getContext(), "");
        call.resolve();
    }

    @PluginMethod
    public void backupNow(PluginCall call) {
        new Thread(() -> {
            boolean ok = AutoBackup.runNow(getContext(), store().vaultFile());
            JSObject r = new JSObject();
            r.put("ok", ok);
            call.resolve(r);
        }).start();
    }

    /** يتحقق من أن ملف نسخة (اختير بـ pickBackup) يُفتح بكلمته، دون استبدال الخزنة. */
    @PluginMethod
    public void checkBackup(PluginCall call) {
        final String pw = call.getString("password");
        if (pw == null) { call.reject("bad"); return; }
        new Thread(() -> {
            File f = new File(getContext().getCacheDir(), "pending-restore.json");
            int n = f.exists() ? store().checkBackup(f, pw) : -1;
            f.delete();
            JSObject r = new JSObject();
            r.put("ok", n >= 0);
            r.put("count", n);
            call.resolve(r);
        }).start();
    }

    // ---------- المرفقات ----------

    /** محتوى مرفق واحد (base64) للعرض داخل الواجهة، بعد تحقق حديث. */
    @PluginMethod
    public void getAttachment(PluginCall call) {
        if (!needAuth(call)) return;
        try {
            Entry e = store().get(call.getString("id", ""));
            if (e == null) { call.reject("not_found"); return; }
            if ("journal".equals(e.type) && VaultPrefs.journalLock(getContext()) && !store().recentAuth(10000L)) {
                call.reject("reauth", "reauth");
                return;
            }
            org.json.JSONObject a = e.findAtt(call.getString("attId", ""));
            if (a == null) { call.reject("not_found"); return; }
            JSObject r = new JSObject();
            r.put("name", a.optString("name"));
            r.put("mime", a.optString("mime"));
            r.put("data", a.optString("data"));
            call.resolve(r);
        } catch (Exception ex) {
            call.reject("get_failed");
        }
    }

    /** يفتح مرفقاً (PDF مثلاً) في تطبيق خارجي. يُكتب مؤقتاً في الذاكرة المؤقتة ويُمسح لاحقاً. */
    @PluginMethod
    public void openAttachment(PluginCall call) {
        if (!needAuth(call)) return;
        try {
            Entry e = store().get(call.getString("id", ""));
            org.json.JSONObject a = e == null ? null : e.findAtt(call.getString("attId", ""));
            if (a == null) { call.reject("not_found"); return; }
            byte[] bytes = android.util.Base64.decode(a.optString("data"), android.util.Base64.DEFAULT);
            File dir = new File(getContext().getCacheDir(), "att");
            wipeAttCache(getContext());
            if (!dir.exists() && !dir.mkdirs()) { call.reject("open_failed"); return; }
            String safe = a.optString("name", "file").replaceAll("[^\\p{L}\\p{N}._-]", "_");
            if (safe.isEmpty()) safe = "file";
            File f = new File(dir, safe);
            try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(bytes); }
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, a.optString("mime", "application/octet-stream"));
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(view, "فتح المرفق"));
            call.resolve();
        } catch (Exception ex) {
            call.reject("open_failed");
        }
    }

    static void wipeAttCache(android.content.Context c) {
        try {
            File dir = new File(c.getCacheDir(), "att");
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
        } catch (Throwable ignored) { }
    }

    // ---------- تذكير اليوميات وتصديرها ----------

    @PluginMethod
    public void setReminder(PluginCall call) {
        Integer h = call.getInt("hour", -1);
        Integer m = call.getInt("minute", 0);
        VaultPrefs.setRemind(getContext(), h == null ? -1 : h, m == null ? 0 : m);
        ReminderReceiver.schedule(getContext());
        call.resolve();
    }

    /** يصدّر اليوميات كملف نصي واضح (غير مشفّر) ويفتح نافذة المشاركة. */
    @PluginMethod
    public void exportJournal(PluginCall call) {
        if (!needAuth(call)) return;
        if (VaultPrefs.journalLock(getContext()) && !store().recentAuth(10000L)) {
            call.reject("reauth", "reauth");
            return;
        }
        try {
            java.util.List<Entry> js = new java.util.ArrayList<>();
            for (Entry e : store().list()) if ("journal".equals(e.type) && e.deleted == 0) js.add(e);
            if (js.isEmpty()) { call.reject("empty", "empty"); return; }
            java.util.Collections.sort(js, (a, b) -> a.day.compareTo(b.day));
            StringBuilder sb = new StringBuilder();
            String[] moods = {"", "حزين", "متعب", "عادي", "جيد", "سعيد"};
            for (Entry e : js) {
                sb.append("=== ").append(e.day);
                if (e.mood > 0) sb.append("  (").append(moods[e.mood]).append(")");
                sb.append(" ===\n");
                if (!e.title.isEmpty()) sb.append(e.title).append("\n\n");
                sb.append(e.notes).append("\n\n");
            }
            File dir = new File(getContext().getCacheDir(), "att");
            wipeAttCache(getContext());
            if (!dir.exists() && !dir.mkdirs()) { call.reject("export_failed"); return; }
            File f = new File(dir, "journal.txt");
            try (FileOutputStream fo = new FileOutputStream(f)) {
                fo.write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(send, "حفظ اليوميات (ملف غير مشفّر)"));
            call.resolve();
        } catch (Exception ex) {
            call.reject("export_failed");
        }
    }
}
