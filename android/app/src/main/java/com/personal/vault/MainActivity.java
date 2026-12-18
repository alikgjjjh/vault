package com.personal.vault;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.WebView;
import androidx.activity.OnBackPressedCallback;
import android.widget.ScrollView;
import android.widget.TextView;

import com.getcapacitor.BridgeActivity;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class MainActivity extends BridgeActivity {
    private long leftAt;

    /** نسجّل لحظة مغادرة التطبيق، وعند العودة نقفل الخزنة لو طالت المغادرة. */
    @Override
    public void onStop() {
        super.onStop();
        leftAt = System.currentTimeMillis();
    }

    @Override
    public void onStart() {
        super.onStart();
        try {
            if (leftAt > 0) {
                long away = System.currentTimeMillis() - leftAt;
                if (away >= VaultPrefs.lockAfterSec(this) * 1000L) { VaultStore.get(this).lock(); VaultPlugin.wipeAttCache(this); }
                leftAt = 0;
            }
        } catch (Throwable ignored) { }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(VaultPlugin.class);
        super.onCreate(savedInstanceState);
        // منع لقطات الشاشة وإخفاء المحتوى في قائمة التطبيقات الأخيرة
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        VaultPlugin.wipeAttCache(this);
        try { ReminderReceiver.schedule(this); } catch (Throwable ignored) { }
        askNotificationsOnce();
        showCrashReportIfAny();
        installBack();
    }

    /** زر الرجوع: نسأل الواجهة أولاً، وإن لم تعالجه (نحن في الشاشة الرئيسية) ننقل التطبيق للخلفية. */
    private void installBack() {
        try {
            getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
                @Override
                public void handleOnBackPressed() {
                    try {
                        WebView wv = getBridge().getWebView();
                        wv.evaluateJavascript("(function(){try{return window.__back?window.__back():false}catch(e){return false}})()",
                                v -> { if (!"true".equals(v)) moveTaskToBack(true); });
                    } catch (Throwable t) {
                        moveTaskToBack(true);
                    }
                }
            });
        } catch (Throwable ignored) { }
    }

    /** إشعار «احفظ الحساب الجديد» يحتاج إذناً في أندرويد 13+، نطلبه مرة واحدة فقط. */
    private void askNotificationsOnce() {
        try {
            if (Build.VERSION.SDK_INT < 33) return;
            SharedPreferences sp = getSharedPreferences("vault_prefs", Context.MODE_PRIVATE);
            if (sp.getBoolean("asked_notif", false)) return;
            sp.edit().putBoolean("asked_notif", true).apply();
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
        } catch (Throwable ignored) { }
    }

    /** لو انهار التطبيق في المرة السابقة نعرض السبب ليُنسخ ويُرسل للمطوّر. */
    private void showCrashReportIfAny() {
        try {
            final File f = new File(getFilesDir(), VaultApp.CRASH_FILE);
            if (!f.exists()) return;
            final String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextSize(11);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            tv.setPadding(32, 24, 32, 24);
            ScrollView sv = new ScrollView(this);
            sv.addView(tv);
            new AlertDialog.Builder(this)
                    .setTitle("تقرير آخر انهيار")
                    .setView(sv)
                    .setPositiveButton("نسخ وإغلاق", (d, w) -> {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("crash", text));
                        f.delete();
                    })
                    .setNegativeButton("إغلاق", (d, w) -> f.delete())
                    .show();
        } catch (Throwable ignored) { }
    }
}
