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

    /** بعد كم ثانية من مغادرة التطبيق تُقفل الخزنة (0 = فوراً). */
    static int lockAfterSec(Context c) { return sp(c).getInt("lock_after", 60); }

    static void setLockAfterSec(Context c, int s) {
        if (s != 0 && s != 30 && s != 60 && s != 300) s = 60;
        sp(c).edit().putInt("lock_after", s).apply();
    }
}
