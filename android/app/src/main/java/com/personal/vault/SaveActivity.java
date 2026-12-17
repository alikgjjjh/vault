package com.personal.vault;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** حفظ حساب جديد التُقط من تطبيق أو موقع. */
public class SaveActivity extends Activity {
    private LinearLayout root;
    private TextView msg;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.secure(this);

        if (!PendingSave.has()) { finish(); return; }
        if (VaultStore.get(this).isUnlocked()) showSave(); else showUnlock();
    }

    private void showUnlock() {
        root = UiKit.root(this);
        root.addView(UiKit.logo(this));
        root.addView(UiKit.title(this, "افتح الخزنة لحفظ الحساب"));
        root.addView(UiKit.phrase(this, VaultPrefs.phrase(this)));
        root.addView(UiKit.label(this, "الكلمة الرئيسية"));
        EditText pw = UiKit.input(this, true);
        root.addView(pw);
        msg = UiKit.label(this, "");
        msg.setTextColor(0xFFE5707A);
        root.addView(msg);
        LinearLayout row = UiKit.row(this);
        Button ok = UiKit.button(this, "فتح", true);
        Button cancel = UiKit.button(this, "إلغاء", false);
        row.addView(ok);
        row.addView(cancel);
        root.addView(row);
        setContentView(root);

        cancel.setOnClickListener(v -> { PendingSave.clear(); finish(); });
        ok.setOnClickListener(v -> {
            String p = pw.getText().toString();
            if (p.isEmpty()) return;
            ok.setEnabled(false);
            new Thread(() -> {
                boolean good = VaultStore.get(this).unlock(p);
                runOnUiThread(() -> {
                    if (good) showSave();
                    else {
                        ok.setEnabled(true);
                        long w = VaultStore.get(this).throttleWaitMs();
                        msg.setText(w > 0 ? "محاولات كثيرة، انتظر " + (w / 1000 + 1) + " ثانية" : "الكلمة غير صحيحة");
                    }
                });
            }).start();
        });
    }

    private void showSave() {
        root = UiKit.root(this);
        root.addView(UiKit.logo(this));
        root.addView(UiKit.title(this, "حفظ حساب جديد"));

        String where = !PendingSave.domain.isEmpty() ? PendingSave.domain : PendingSave.pkg;
        root.addView(UiKit.label(this, "الموقع / التطبيق"));
        EditText title = UiKit.input(this, false);
        title.setText(where);
        root.addView(title);

        root.addView(UiKit.label(this, "اسم المستخدم"));
        EditText user = UiKit.input(this, false);
        user.setText(PendingSave.username);
        root.addView(user);

        root.addView(UiKit.label(this, "كلمة المرور"));
        EditText pass = UiKit.input(this, true);
        pass.setText(PendingSave.password);
        root.addView(pass);

        LinearLayout row = UiKit.row(this);
        Button save = UiKit.button(this, "حفظ", true);
        Button cancel = UiKit.button(this, "تجاهل", false);
        row.addView(save);
        row.addView(cancel);
        root.addView(row);
        setContentView(root);

        cancel.setOnClickListener(v -> { PendingSave.clear(); finish(); });
        save.setOnClickListener(v -> {
            try {
                VaultStore store = VaultStore.get(this);
                Entry e = Entry.create();
                e.title = title.getText().toString().trim();
                e.username = user.getText().toString().trim();
                e.password = pass.getText().toString();
                e.domain = PendingSave.domain;
                e.pkg = PendingSave.domain.isEmpty() ? PendingSave.pkg : "";
                store.put(e);
                PendingSave.clear();
                finish();
            } catch (Exception ex) {
                finish();
            }
        });
    }

}
