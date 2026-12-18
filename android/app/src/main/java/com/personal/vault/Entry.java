package com.personal.vault;

import org.json.JSONArray;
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
    public String type = "login";            // login | note | secret | card | journal | contact | doc
    public boolean fav;
    public String folder = "";               // مجلد اختياري للتنظيم
    public String day = "";                  // تاريخ اليومية YYYY-MM-DD (لنوع journal)
    public int mood;                         // مزاج اليومية 0..5
    public long deleted;                     // 0 = نشط، وإلا وقت النقل إلى السلة
    public JSONArray history = new JSONArray(); // كلمات مرور سابقة [{password, at}]
    public JSONArray fields = new JSONArray(); // [{label, value, hidden}]
    public JSONArray atts = new JSONArray();   // مرفقات مشفّرة داخل الخزنة [{id, name, mime, size, data(base64)}]
    public JSONArray tags = new JSONArray();   // وسوم نصية
    public long updated;

    public static final int MAX_ATTS = 12;
    public static final int MAX_ATT_B64 = 4_200_000; // ≈ 3 MB بعد فك الترميز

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
        o.put("type", type);
        o.put("fav", fav);
        o.put("folder", folder);
        o.put("day", day);
        o.put("mood", mood);
        o.put("deleted", deleted);
        o.put("history", history);
        o.put("fields", fields);
        o.put("tags", tags);
        o.put("atts", atts);
        o.put("updated", updated);
        return o;
    }

    /** نسخة للواجهة: المرفقات بأسمائها وأحجامها فقط، بلا محتواها. */
    public JSONObject toJsonLite() throws JSONException {
        JSONObject o = toJson();
        JSONArray lite = new JSONArray();
        for (int i = 0; i < atts.length(); i++) {
            JSONObject a = atts.optJSONObject(i);
            if (a == null) continue;
            JSONObject c = new JSONObject();
            c.put("id", a.optString("id", ""));
            c.put("name", a.optString("name", ""));
            c.put("mime", a.optString("mime", ""));
            c.put("size", a.optLong("size", 0L));
            lite.put(c);
        }
        o.put("atts", lite);
        return o;
    }

    /** يعيد المرفق (كاملاً) بمعرّفه أو null. */
    public JSONObject findAtt(String attId) {
        for (int i = 0; i < atts.length(); i++) {
            JSONObject a = atts.optJSONObject(i);
            if (a != null && a.optString("id", "").equals(attId)) return a;
        }
        return null;
    }

    /** مرفق بلا محتوى (جاء من الواجهة) يأخذ محتواه من النسخة المخزّنة، وإلا يُحذف. */
    public void mergeAttsFrom(Entry old) {
        JSONArray out = new JSONArray();
        for (int i = 0; i < atts.length(); i++) {
            JSONObject a = atts.optJSONObject(i);
            if (a == null) continue;
            try {
                if (a.optString("data", "").isEmpty()) {
                    JSONObject o = old == null ? null : old.findAtt(a.optString("id", ""));
                    if (o == null) continue;
                    a.put("data", o.optString("data", ""));
                    a.put("size", o.optLong("size", 0L));
                    a.put("mime", o.optString("mime", ""));
                }
                out.put(a);
            } catch (JSONException ignored) { }
        }
        atts = out;
    }

    /** بيانات وصفية فقط (بلا أي سر) للقائمة. */
    public JSONObject toMeta() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("type", type);
        o.put("title", title);
        o.put("username", username);
        o.put("domain", domain);
        o.put("pkg", pkg);
        o.put("fav", fav);
        o.put("folder", folder);
        o.put("day", day);
        o.put("mood", mood);
        o.put("deleted", deleted);
        o.put("tags", tags);
        o.put("attn", atts.length());
        o.put("updated", updated);
        return o;
    }

    private static JSONArray cleanTags(JSONArray in) {
        JSONArray out = new JSONArray();
        if (in == null) return out;
        for (int i = 0; i < in.length() && out.length() < 8; i++) {
            String t = in.optString(i, "").trim();
            if (t.isEmpty()) continue;
            if (t.length() > 20) t = t.substring(0, 20);
            boolean dup = false;
            for (int j = 0; j < out.length(); j++) if (out.optString(j).equalsIgnoreCase(t)) dup = true;
            if (!dup) out.put(t);
        }
        return out;
    }

    private static String cleanMime(String m) {
        if (m == null) return "application/octet-stream";
        m = m.trim().toLowerCase();
        if (m.equals("image/jpeg") || m.equals("image/png") || m.equals("image/webp") || m.equals("image/gif")
                || m.equals("application/pdf") || m.equals("text/plain")) return m;
        return "application/octet-stream";
    }

    private static JSONArray cleanAtts(JSONArray in) {
        JSONArray out = new JSONArray();
        if (in == null) return out;
        for (int i = 0; i < in.length() && out.length() < MAX_ATTS; i++) {
            JSONObject a = in.optJSONObject(i);
            if (a == null) continue;
            try {
                String id = a.optString("id", "").replaceAll("[^A-Za-z0-9_-]", "");
                if (id.isEmpty()) id = UUID.randomUUID().toString();
                String data = a.optString("data", "");
                if (data.length() > MAX_ATT_B64) continue;
                String name = a.optString("name", "ملف").trim();
                if (name.length() > 80) name = name.substring(0, 80);
                if (name.isEmpty()) name = "ملف";
                JSONObject c = new JSONObject();
                c.put("id", id);
                c.put("name", name);
                c.put("mime", cleanMime(a.optString("mime", "")));
                c.put("size", a.optLong("size", 0L));
                c.put("data", data);
                out.put(c);
            } catch (JSONException ignored) { }
        }
        return out;
    }

    private static JSONArray cleanFields(JSONArray in) {
        JSONArray out = new JSONArray();
        if (in == null) return out;
        for (int i = 0; i < in.length() && out.length() < 30; i++) {
            JSONObject f = in.optJSONObject(i);
            if (f == null) continue;
            try {
                JSONObject c = new JSONObject();
                c.put("label", f.optString("label", ""));
                c.put("value", f.optString("value", ""));
                c.put("hidden", f.optBoolean("hidden", false));
                out.put(c);
            } catch (JSONException ignored) { }
        }
        return out;
    }

    private static JSONArray cleanHistory(JSONArray in) {
        JSONArray out = new JSONArray();
        if (in == null) return out;
        for (int i = 0; i < in.length() && out.length() < 10; i++) {
            JSONObject h = in.optJSONObject(i);
            if (h == null) continue;
            try {
                JSONObject c = new JSONObject();
                c.put("password", h.optString("password", ""));
                c.put("at", h.optLong("at", 0L));
                out.put(c);
            } catch (JSONException ignored) { }
        }
        return out;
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
        String t = o.optString("type", "login");
        e.type = (t.equals("note") || t.equals("secret") || t.equals("card") || t.equals("journal")
                || t.equals("contact") || t.equals("doc")) ? t : "login";
        e.fav = o.optBoolean("fav", false);
        String fo = o.optString("folder", "").trim();
        e.folder = fo.length() > 40 ? fo.substring(0, 40) : fo;
        e.deleted = Math.max(0L, o.optLong("deleted", 0L));
        String dy = o.optString("day", "").trim();
        e.day = dy.matches("\\d{4}-\\d{2}-\\d{2}") ? dy : "";
        e.mood = Math.max(0, Math.min(5, o.optInt("mood", 0)));
        e.fields = cleanFields(o.optJSONArray("fields"));
        e.history = cleanHistory(o.optJSONArray("history"));
        e.tags = cleanTags(o.optJSONArray("tags"));
        e.atts = cleanAtts(o.optJSONArray("atts"));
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
        if (deleted > 0) return false;            // ما في السلة لا يُعبّأ
        if (!"login".equals(type)) return false; // التعبئة لحسابات الدخول فقط
        if (pkg != null && !pkg.isEmpty() && pkg.equals(packageName)) return true;
        String w = cleanDomain(webDomain);
        if (!domain.isEmpty() && !w.isEmpty()) {
            return w.equals(domain) || w.endsWith("." + domain);
        }
        return false;
    }
}
