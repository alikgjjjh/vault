package com.personal.vault;

import android.content.Context;
import android.content.SharedPreferences;

/** إعدادات غير سرّية (لا تحتوي أي كلمة مرور). */
final class VaultPrefs {
    private VaultPrefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("vault_prefs", Context.MODE_PRIVATE);
    }

    /** يطلب التحقق عند كل تعبئة ثم يقفل الخزنة مباشرة بعدها. الافتراضي: مفعّل. */
    static boolean strictFill(Context c) { return sp(c).getBoolean("strict", true); }

    static void setStrictFill(Context c, boolean v) { sp(c).edit().putBoolean("strict", v).apply(); }

    /** عبارة الأمان: تظهر على شاشات الفتح الحقيقية فقط، فتكشف أي شاشة مزيفة. */
    static String phrase(Context c) { return sp(c).getString("phrase", ""); }

    static void setPhrase(Context c, String p) {
        if (p == null) p = "";
        if (p.length() > 40) p = p.substring(0, 40);
        sp(c).edit().putString("phrase", p.trim()).apply();
    }

    /** يطلب بصمة/كلمة رئيسية قبل إظهار أي سر أو تعديله، حتى والخزنة مفتوحة. الافتراضي: مفعّل. */
    static boolean revealAuth(Context c) { return sp(c).getBoolean("reveal_auth", true); }

    static void setRevealAuth(Context c, boolean v) { sp(c).edit().putBoolean("reveal_auth", v).apply(); }

    /** مدة مسح الحافظة بعد نسخ سر (بالثواني). */
    static int clipSec(Context c) { return sp(c).getInt("clip_sec", 30); }

    static void setClipSec(Context c, int s) {
        if (s != 15 && s != 30 && s != 60 && s != 120) s = 30;
        sp(c).edit().putInt("clip_sec", s).apply();
    }

    /** وقت آخر نسخة احتياطية صُدّرت أو استُعيدت (0 = لم تُعمل بعد). */
    static long lastBackup(Context c) { return sp(c).getLong("last_backup", 0L); }

    static void markBackup(Context c) { sp(c).edit().putLong("last_backup", System.currentTimeMillis()).apply(); }

    /** بعد كم ثانية من مغادرة التطبيق تُقفل الخزنة (0 = فوراً). */
    static int lockAfterSec(Context c) { return sp(c).getInt("lock_after", 60); }

    static void setLockAfterSec(Context c, int s) {
        if (s != 0 && s != 30 && s != 60 && s != 300) s = 60;
        sp(c).edit().putInt("lock_after", s).apply();
    }

    /** مجلد النسخ التلقائي (Uri نصي من منتقي المجلدات)، فارغ = معطّل. */
    static String autoUri(Context c) { return sp(c).getString("auto_uri", ""); }

    static void setAutoUri(Context c, String u) {
        sp(c).edit().putString("auto_uri", u == null ? "" : u).putString("auto_err", "").putLong("auto_last", 0L).apply();
    }

    static long autoLast(Context c) { return sp(c).getLong("auto_last", 0L); }

    static String autoErr(Context c) { return sp(c).getString("auto_err", ""); }

    static void setAutoResult(Context c, String err) {
        SharedPreferences.Editor e = sp(c).edit().putString("auto_err", err == null ? "" : err);
        if (err == null || err.isEmpty()) e.putLong("auto_last", System.currentTimeMillis());
        e.apply();
    }

    /** قفل اليوميات: تحقق جديد (بصمة أو كلمة) عند كل فتح ليومية. الافتراضي: مفعّل. */
    static boolean journalLock(Context c) { return sp(c).getBoolean("journal_lock", true); }

    static void setJournalLock(Context c, boolean v) { sp(c).edit().putBoolean("journal_lock", v).apply(); }

    /** ساعة تذكير اليوميات (0..23)، -1 = معطّل. */
    static int remindHour(Context c) { return sp(c).getInt("remind_h", -1); }

    static int remindMin(Context c) { return sp(c).getInt("remind_m", 0); }

    static void setRemind(Context c, int h, int m) {
        if (h < 0 || h > 23 || m < 0 || m > 59) { h = -1; m = 0; }
        sp(c).edit().putInt("remind_h", h).putInt("remind_m", m).apply();
    }
}
