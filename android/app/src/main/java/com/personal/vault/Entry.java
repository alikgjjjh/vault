package com.personal.vault;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** سجل واحد في الخزنة. */
public class Entry {
    public String id;
    public String title = "";
    public String username = "";
    public String password = "";
    public String domain = "";   // موقع ويب مثل example.com
    public String pkg = "";      // اسم حزمة تطبيق أندرويد
    public String notes = "";
    public long updated;

    public static Entry create() {
        Entry e = new Entry();
        e.id = UUID.randomUUID().toString();
        e.updated = System.currentTimeMillis();
        return e;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("title", title);
        o.put("username", username);
        o.put("password", password);
        o.put("domain", domain);
        o.put("pkg", pkg);
        o.put("notes", notes);
        o.put("updated", updated);
        return o;
    }

    public static Entry fromJson(JSONObject o) {
        Entry e = new Entry();
        e.id = o.optString("id", UUID.randomUUID().toString());
        e.title = o.optString("title", "");
        e.username = o.optString("username", "");
        e.password = o.optString("password", "");
        e.domain = Entry.cleanDomain(o.optString("domain", ""));
        e.pkg = o.optString("pkg", "").trim();
        e.notes = o.optString("notes", "");
        e.updated = o.optLong("updated", System.currentTimeMillis());
        return e;
    }

    /** يحوّل https://www.Example.com/path إلى example.com */
    public static String cleanDomain(String d) {
        if (d == null) return "";
        d = d.trim().toLowerCase();
        int i = d.indexOf("://");
        if (i >= 0) d = d.substring(i + 3);
        int slash = d.indexOf('/');
        if (slash >= 0) d = d.substring(0, slash);
        int colon = d.indexOf(':');
        if (colon >= 0) d = d.substring(0, colon);
        if (d.startsWith("www.")) d = d.substring(4);
        return d;
    }

    /** هل يطابق هذا السجل الموقع/التطبيق المطلوب؟ */
    public boolean matches(String webDomain, String packageName) {
        if (pkg != null && !pkg.isEmpty() && pkg.equals(packageName)) return true;
        String w = cleanDomain(webDomain);
        if (!domain.isEmpty() && !w.isEmpty()) {
            return w.equals(domain) || w.endsWith("." + domain);
        }
        return false;
    }
}
