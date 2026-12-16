package com.personal.vault;

import android.app.assist.AssistStructure;
import android.text.InputType;
import android.view.View;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** يحلّل بنية الشاشة ويستخرج حقلَي اسم المستخدم وكلمة المرور. */
public final class ParsedStructure {
    public AutofillId usernameId;
    public AutofillId passwordId;
    public String usernameValue = "";
    public String passwordValue = "";
    public String webDomain = "";
    public String pkg = "";

    private final List<Field> textFields = new ArrayList<>();
    private boolean usernameExplicit;

    private static final class Field {
        AutofillId id;
        String value;
        boolean looksLikeUsername;
    }

    public boolean hasFields() { return usernameId != null || passwordId != null; }

    public static ParsedStructure parse(AssistStructure structure) {
        ParsedStructure p = new ParsedStructure();
        if (structure.getActivityComponent() != null) {
            p.pkg = structure.getActivityComponent().getPackageName();
        }
        for (int i = 0; i < structure.getWindowNodeCount(); i++) {
            p.walk(structure.getWindowNodeAt(i).getRootViewNode());
        }
        p.resolveUsername();
        return p;
    }

    private void walk(AssistStructure.ViewNode node) {
        if (node == null) return;
        if (webDomain.isEmpty() && node.getWebDomain() != null) {
            webDomain = Entry.cleanDomain(node.getWebDomain());
        }
        if (node.getVisibility() == View.VISIBLE && node.getAutofillId() != null
                && node.getAutofillType() == View.AUTOFILL_TYPE_TEXT && isInput(node)) {
            classify(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) walk(node.getChildAt(i));
    }

    private static boolean isInput(AssistStructure.ViewNode n) {
        String cls = n.getClassName() == null ? "" : n.getClassName();
        if (cls.contains("EditText")) return true;
        if (n.getHtmlInfo() != null && "input".equalsIgnoreCase(n.getHtmlInfo().getTag())) return true;
        String[] hints = n.getAutofillHints();
        return hints != null && hints.length > 0;
    }

    private void classify(AssistStructure.ViewNode n) {
        String value = "";
        AutofillValue av = n.getAutofillValue();
        if (av != null && av.isText() && av.getTextValue() != null) value = av.getTextValue().toString();

        boolean isPassword = false;
        boolean isUser = false;

        String[] hints = n.getAutofillHints();
        if (hints != null) {
            for (String h : hints) {
                if (View.AUTOFILL_HINT_PASSWORD.equals(h)) isPassword = true;
                else if (View.AUTOFILL_HINT_USERNAME.equals(h) || View.AUTOFILL_HINT_EMAIL_ADDRESS.equals(h)
                        || View.AUTOFILL_HINT_PHONE.equals(h)) isUser = true;
            }
        }
        int variation = n.getInputType() & InputType.TYPE_MASK_VARIATION;
        int cls = n.getInputType() & InputType.TYPE_MASK_CLASS;
        if (cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) isPassword = true;
        if (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) isPassword = true;
        if (cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)) isUser = true;

        if (n.getHtmlInfo() != null && n.getHtmlInfo().getAttributes() != null) {
            for (android.util.Pair<String, String> a : n.getHtmlInfo().getAttributes()) {
                if ("type".equalsIgnoreCase(a.first)) {
                    String t = a.second == null ? "" : a.second.toLowerCase(Locale.ROOT);
                    if (t.equals("password")) isPassword = true;
                    else if (t.equals("email") || t.equals("tel")) isUser = true;
                }
                if (("autocomplete".equalsIgnoreCase(a.first) || "name".equalsIgnoreCase(a.first)
                        || "id".equalsIgnoreCase(a.first)) && a.second != null) {
                    String v = a.second.toLowerCase(Locale.ROOT);
                    if (v.contains("current-password") || v.contains("new-password")) isPassword = true;
                    else if (v.contains("username") || v.contains("email") || v.equals("login")) isUser = true;
                }
            }
        }
        if (!isPassword && !isUser) {
            String text = ((n.getIdEntry() == null ? "" : n.getIdEntry()) + " "
                    + (n.getHint() == null ? "" : n.getHint())).toLowerCase(Locale.ROOT);
            if (text.contains("pass") || text.contains("كلمة المرور") || text.contains("كلمة السر") || text.contains("رمز")) {
                isPassword = true;
            } else if (text.contains("user") || text.contains("email") || text.contains("mail") || text.contains("login")
                    || text.contains("phone") || text.contains("mobile") || text.contains("account")
                    || text.contains("اسم المستخدم") || text.contains("البريد") || text.contains("الهاتف") || text.contains("رقم")) {
                isUser = true;
            }
        }

        if (isPassword) {
            if (passwordId == null) { passwordId = n.getAutofillId(); passwordValue = value; }
            return;
        }
        Field f = new Field();
        f.id = n.getAutofillId();
        f.value = value;
        f.looksLikeUsername = isUser;
        if (isUser && !usernameExplicit) {
            usernameId = f.id;
            usernameValue = value;
            usernameExplicit = true;
        }
        textFields.add(f);
    }

    /** لو ما وجدنا حقل مستخدم صريح، نأخذ آخر حقل نصي قبل كلمة المرور. */
    private void resolveUsername() {
        if (usernameExplicit || textFields.isEmpty()) return;
        if (passwordId == null) {
            Field f = textFields.get(0);
            usernameId = f.id;
            usernameValue = f.value;
            return;
        }
        Field f = textFields.get(textFields.size() - 1);
        usernameId = f.id;
        usernameValue = f.value;
    }
}
