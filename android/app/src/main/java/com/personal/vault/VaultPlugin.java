package com.personal.vault;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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

    @PluginMethod
    public void status(PluginCall call) {
        JSObject r = new JSObject();
        r.put("exists", store().exists());
        r.put("unlocked", store().isUnlocked());
        AutofillManager am = getContext().getSystemService(AutofillManager.class);
        r.put("autofillEnabled", am != null && am.hasEnabledAutofillServices());
        call.resolve(r);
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
            for (Entry e : store().list()) arr.put(e.toJson());
            JSObject r = new JSObject();
            r.put("entries", arr);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("list_failed");
        }
    }

    @PluginMethod
    public void save(PluginCall call) {
        if (!guard(call)) return;
        try {
            JSObject o = call.getObject("entry");
            Entry e = Entry.fromJson(o);
            if (o.optString("id", "").isEmpty()) e.id = Entry.create().id;
            store().put(e);
            call.resolve(new JSObject(e.toJson().toString()));
        } catch (Exception e) {
            call.reject("save_failed");
        }
    }

    @PluginMethod
    public void remove(PluginCall call) {
        if (!guard(call)) return;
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
                JSObject r = new JSObject();
                r.put("ok", ok);
                call.resolve(r);
            } catch (Exception e) {
                call.reject("change_failed");
            }
        }).start();
    }

    /** نسخ سر إلى الحافظة، تُمسح بعد 30 ثانية. */
    @PluginMethod
    public void copySecret(PluginCall call) {
        String text = call.getString("text", "");
        ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("vault", text);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        cm.setPrimaryClip(clip);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                ClipData cur = cm.getPrimaryClip();
                if (cur != null && cur.getItemCount() > 0 && text.contentEquals(cur.getItemAt(0).coerceToText(getContext()))) {
                    cm.clearPrimaryClip();
                }
            } catch (Exception ignored) { }
        }, 30_000);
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
        if (!guard(call)) return;
        try {
            File f = store().exportFile();
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/json");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(send, "حفظ النسخة الاحتياطية المشفّرة"));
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

    @PluginMethod
    public void applyBackup(PluginCall call) {
        String pw = call.getString("password");
        if (pw == null) { call.reject("bad"); return; }
        new Thread(() -> {
            File f = new File(getContext().getCacheDir(), "pending-restore.json");
            boolean ok = f.exists() && store().restore(f, pw);
            f.delete();
            JSObject r = new JSObject();
            r.put("ok", ok);
            call.resolve(r);
        }).start();
    }
}
