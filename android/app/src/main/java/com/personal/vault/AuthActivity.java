package com.personal.vault;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.service.autofill.FillResponse;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;

/**
 * شاشة التحقق التي تسبق كل تعبئة تلقائية.
 * لا يُسلَّم أي سر قبل كلمة رئيسية صحيحة أو بصمة صحيحة، حتى لو كان الجوال مفتوحاً.
 */
public class AuthActivity extends Activity {
    static final String X_USER = "uid";
    static final String X_PASS = "pid";
    static final String X_DOMAIN = "domain";
    static final String X_PKG = "pkg";

    private EditText pw;
    private TextView msg;
    private Button ok;
    private boolean bioBusy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.secure(this);

        LinearLayout root = UiKit.root(this);
        root.addView(UiKit.logo(this));
        root.addView(UiKit.title(this, "الخزنة"));
        root.addView(UiKit.phrase(this, VaultPrefs.phrase(this)));
        root.addView(UiKit.label(this, "الكلمة الرئيسية"));
        pw = UiKit.input(this, true);
        root.addView(pw);
        msg = UiKit.label(this, "");
        msg.setTextColor(0xFFE5707A);
        root.addView(msg);

        LinearLayout row = UiKit.row(this);
        ok = UiKit.button(this, "فتح", true);
        Button cancel = UiKit.button(this, "إلغاء", false);
        row.addView(ok);
        boolean bio = Build.VERSION.SDK_INT >= 30 && BioAuth.enabled(this) && BioAuth.supported(this);
        if (bio) {
            Button fp = UiKit.button(this, "بصمة", false);
            fp.setOnClickListener(v -> startBio());
            row.addView(fp);
        }
        row.addView(cancel);
        root.addView(row);
        setContentView(root);

        ok.setOnClickListener(v -> tryUnlock());
        cancel.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
        if (bio) root.post(this::startBio);
    }

    @SuppressLint("NewApi")
    private void startBio() {
        if (bioBusy || Build.VERSION.SDK_INT < 30) return;
        bioBusy = true;
        BioAuth.unlock(this, (good, key, err) -> {
            bioBusy = false;
            if (!good) {
                if ("invalidated".equals(err)) msg.setText("تغيّرت بصمات الجوال، افتح بالكلمة الرئيسية وأعد تفعيل البصمة");
                return;
            }
            boolean opened = VaultStore.get(this).unlockWithKey(key);
            Arrays.fill(key, (byte) 0);
            if (opened) deliver();
            else {
                BioAuth.disable(this);
                msg.setText("افتح بالكلمة الرئيسية وأعد تفعيل البصمة");
            }
        });
    }

    private void tryUnlock() {
        final String p = pw.getText().toString();
        if (p.isEmpty()) return;
        ok.setEnabled(false);
        msg.setText("");
        new Thread(() -> {
            boolean good = VaultStore.get(this).unlock(p);
            runOnUiThread(() -> {
                if (!good) {
                    ok.setEnabled(true);
                    long w = VaultStore.get(this).throttleWaitMs();
                    msg.setText(w > 0 ? "محاولات كثيرة، انتظر " + (w / 1000 + 1) + " ثانية" : "الكلمة غير صحيحة");
                    return;
                }
                pw.setText("");
                deliver();
            });
        }).start();
    }

    @SuppressWarnings("deprecation")
    private void deliver() {
        Intent in = getIntent();
        AutofillId uid = in.getParcelableExtra(X_USER);
        AutofillId pid = in.getParcelableExtra(X_PASS);
        String domain = in.getStringExtra(X_DOMAIN);
        String pkg = in.getStringExtra(X_PKG);

        FillResponse resp = VaultAutofillService.buildResponse(this, uid, pid, domain, pkg);
        // الوضع الصارم: نقفل الخزنة فور التسليم ليلزم تحقق جديد في كل تعبئة
        if (VaultPrefs.strictFill(this)) VaultStore.get(this).lock();

        if (resp == null) {
            setResult(RESULT_CANCELED);
        } else {
            Intent out = new Intent();
            out.putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, resp);
            setResult(RESULT_OK, out);
        }
        finish();
    }
}
