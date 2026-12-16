package com.personal.vault;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Bundle;
import android.service.autofill.Dataset;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveInfo;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillManager;
import android.view.autofill.AutofillValue;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.RemoteViews;

import java.util.List;

/** شاشة فتح الخزنة التي تظهر عند طلب التعبئة وهي مقفلة. */
public class AuthActivity extends Activity {
    static final String X_USER = "uid";
    static final String X_PASS = "pid";
    static final String X_DOMAIN = "domain";
    static final String X_PKG = "pkg";

    private EditText pw;
    private TextView msg;
    private Button ok;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.secure(this);

        LinearLayout root = UiKit.root(this);
        root.addView(UiKit.title(this, "افتح الخزنة"));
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
        row.addView(cancel);
        root.addView(row);
        setContentView(root);

        ok.setOnClickListener(v -> tryUnlock());
        cancel.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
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
                    msg.setText("الكلمة غير صحيحة");
                    return;
                }
                pw.setText("");
                deliver();
            });
        }).start();
    }

    private void deliver() {
        Intent in = getIntent();
        @SuppressWarnings("deprecation") AutofillId uid = in.getParcelableExtra(X_USER);
        @SuppressWarnings("deprecation") AutofillId pid = in.getParcelableExtra(X_PASS);
        String domain = in.getStringExtra(X_DOMAIN);
        String pkg = in.getStringExtra(X_PKG);

        FillResponse resp = VaultAutofillService.buildResponse(this, uid, pid, domain, pkg);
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
