package com.personal.vault;

import android.app.Application;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * يسجّل سبب أي انهيار في ملف محلي (أسماء الدوال فقط، بلا بيانات الخزنة)،
 * ليظهر في التطبيق عند فتحه التالي فيسهل إصلاح الخطأ.
 */
public class VaultApp extends Application {
    static final String CRASH_FILE = "crash-report.txt";

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringBuilder sb = new StringBuilder();
                sb.append("الوقت: ").append(new java.util.Date()).append('\n');
                sb.append("أندرويد ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT)
                        .append(") ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
                sb.append("الخيط: ").append(t.getName()).append("\n\n");
                int depth = 0;
                for (Throwable c = e; c != null && depth < 4; c = c.getCause(), depth++) {
                    sb.append(depth == 0 ? "" : "السبب: ").append(c.getClass().getName());
                    String m = c.getMessage();
                    // رسائل JSON والتشفير قد تحمل أجزاء من البيانات، فلا تُسجَّل
                    boolean sensitive = c.getClass().getName().startsWith("org.json")
                            || c.getClass().getName().startsWith("javax.crypto");
                    if (m != null && !sensitive) sb.append(": ").append(m.length() > 200 ? m.substring(0, 200) : m);
                    sb.append('\n');
                    StackTraceElement[] st = c.getStackTrace();
                    for (int i = 0; i < st.length && i < 12; i++) sb.append("  at ").append(st[i]).append('\n');
                }
                try (FileOutputStream fos = new FileOutputStream(new File(getFilesDir(), CRASH_FILE))) {
                    fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }
}
