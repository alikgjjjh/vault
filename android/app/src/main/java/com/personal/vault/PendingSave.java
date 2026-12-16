package com.personal.vault;

/** بيانات حساب جديد بانتظار الحفظ (في الذاكرة فقط، وتُمسح بعد الاستعمال). */
public final class PendingSave {
    public static String domain = "";
    public static String pkg = "";
    public static String username = "";
    public static String password = "";

    public static boolean has() { return !password.isEmpty(); }

    public static void set(String d, String p, String u, String pw) {
        domain = d; pkg = p; username = u; password = pw;
    }

    public static void clear() { set("", "", "", ""); }
}
