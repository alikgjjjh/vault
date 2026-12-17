package com.personal.vault;

import android.app.Activity;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;

import androidx.annotation.RequiresApi;

import java.io.File;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * فتح الخزنة بالبصمة.
 * مفتاح الخزنة (32 بايت) يُغلَّف بمفتاح داخل Android Keystore لا يخرج من الشريحة الآمنة،
 * ولا يعمل إلا بعد بصمة صحيحة (BIOMETRIC_STRONG) في كل استعمال.
 * ولو أُضيفت بصمة جديدة للجوال، يُبطَل المفتاح تلقائياً فلا يفتح إلا بالكلمة الرئيسية.
 */
final class BioAuth {
    private BioAuth() {}

    static final String ALIAS = "vault_bio_key";
    static final String FILE = "bio.bin";

    interface Done { void done(boolean ok, byte[] key, String err); }
    private interface PromptCb { void result(boolean ok, Cipher c, String err); }

    /** آخر خطأ تقني عند فحص البصمة (للتشخيص فقط). */
    static volatile String lastError = "";

    static boolean supported(Context c) {
        if (Build.VERSION.SDK_INT < 30) return false;
        try {
            return supported30(c);
        } catch (Throwable t) {
            note(t);
            return false;
        }
    }

    private static void note(Throwable t) {
        String m = t.getMessage();
        if (m != null && m.length() > 90) m = m.substring(0, 90);
        lastError = t.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }

    @RequiresApi(30)
    private static boolean supported30(Context c) {
        BiometricManager m = c.getSystemService(BiometricManager.class);
        return m != null && m.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                == BiometricManager.BIOMETRIC_SUCCESS;
    }

    /** سبب عدم توفر البصمة، ليشرحه التطبيق للمستخدم. */
    static String reason(Context c) {
        if (Build.VERSION.SDK_INT < 30) return "old_android";
        try {
            return reason30(c);
        } catch (Throwable t) {
            note(t);
            return "unavailable";
        }
    }

    @RequiresApi(30)
    private static String reason30(Context c) {
        BiometricManager m = c.getSystemService(BiometricManager.class);
        if (m == null) return "no_hardware";
        switch (m.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
            case BiometricManager.BIOMETRIC_SUCCESS: return "ok";
            case BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE: return "no_hardware";
            case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED: return "none_enrolled";
            default: return "unavailable";
        }
    }

    static boolean enabled(Context c) { return new File(c.getFilesDir(), FILE).exists(); }

    static void disable(Context c) {
        new File(c.getFilesDir(), FILE).delete();
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            ks.deleteEntry(ALIAS);
        } catch (Exception ignored) { }
    }

    /** يربط مفتاح الخزنة الحالي ببصمة المستخدم (يطلب بصمة للتأكيد). */
    @RequiresApi(30)
    static void enable(Activity a, byte[] vaultKey, Done done) {
        try {
            disable(a);
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    .setInvalidatedByBiometricEnrollment(true)
                    .build());
            SecretKey key = kg.generateKey();
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key);
            prompt(a, c, "تفعيل البصمة", (ok, cipher, err) -> {
                if (!ok) { disable(a); done.done(false, null, err); return; }
                try {
                    byte[] ct = cipher.doFinal(vaultKey);
                    byte[] iv = cipher.getIV();
                    byte[] blob = new byte[iv.length + ct.length];
                    System.arraycopy(iv, 0, blob, 0, iv.length);
                    System.arraycopy(ct, 0, blob, iv.length, ct.length);
                    Files.write(new File(a.getFilesDir(), FILE).toPath(), blob);
                    done.done(true, null, null);
                } catch (Exception e) {
                    disable(a);
                    done.done(false, null, "fail");
                }
            });
        } catch (Exception e) {
            disable(a);
            done.done(false, null, "fail");
        }
    }

    /** يطلب البصمة ثم يعيد مفتاح الخزنة. */
    @RequiresApi(30)
    static void unlock(Activity a, Done done) {
        try {
            File f = new File(a.getFilesDir(), FILE);
            if (!f.exists()) { done.done(false, null, "none"); return; }
            byte[] blob = Files.readAllBytes(f.toPath());
            byte[] iv = Arrays.copyOfRange(blob, 0, 12);
            byte[] ct = Arrays.copyOfRange(blob, 12, blob.length);
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            SecretKey key = (SecretKey) ks.getKey(ALIAS, null);
            if (key == null) { disable(a); done.done(false, null, "invalidated"); return; }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            prompt(a, c, "افتح الخزنة", (ok, cipher, err) -> {
                if (!ok) { done.done(false, null, err); return; }
                try {
                    done.done(true, cipher.doFinal(ct), null);
                } catch (Exception e) {
                    done.done(false, null, "fail");
                }
            });
        } catch (KeyPermanentlyInvalidatedException e) {
            disable(a);
            done.done(false, null, "invalidated");
        } catch (Exception e) {
            done.done(false, null, "fail");
        }
    }

    @RequiresApi(30)
    private static void prompt(Activity a, Cipher cipher, String title, PromptCb cb) {
        final AtomicBoolean fired = new AtomicBoolean(false);
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(a)
                .setTitle(title)
                .setSubtitle("تحقق ببصمتك")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButton("الكلمة الرئيسية", a.getMainExecutor(), (d, w) -> {
                    if (fired.compareAndSet(false, true)) cb.result(false, null, "cancel");
                });
        b.build().authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(),
                a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                        if (fired.compareAndSet(false, true)) cb.result(true, r.getCryptoObject().getCipher(), null);
                    }

                    @Override
                    public void onAuthenticationError(int code, CharSequence msg) {
                        if (fired.compareAndSet(false, true)) cb.result(false, null, "error");
                    }
                });
    }
}
