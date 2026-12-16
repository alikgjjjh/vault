package com.personal.vault;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** أدوات صغيرة لبناء شاشات التعبئة والحفظ برمجياً (عربي RTL). */
final class UiKit {
    private UiKit() {}

    static void secure(Activity a) {
        a.getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
    }

    static int dp(Context c, int v) { return (int) (v * c.getResources().getDisplayMetrics().density); }

    static LinearLayout root(Activity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = dp(a, 20);
        l.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#14181f"));
        bg.setCornerRadius(dp(a, 16));
        l.setBackground(bg);
        return l;
    }

    static ImageView logo(Context c) {
        ImageView v = new ImageView(c);
        v.setImageResource(R.drawable.ic_logo);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 56), dp(c, 56));
        lp.bottomMargin = dp(c, 8);
        v.setLayoutParams(lp);
        return v;
    }

    /** عبارة الأمان التي اختارها المستخدم؛ تظهر فقط في الشاشات الحقيقية. */
    static TextView phrase(Context c, String phrase) {
        TextView v = new TextView(c);
        if (phrase == null || phrase.isEmpty()) {
            v.setVisibility(View.GONE);
            return v;
        }
        v.setText("🔐 عبارتك السرية: " + phrase);
        v.setTextColor(Color.parseColor("#7fd6a8"));
        v.setTextSize(14);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#17261f"));
        bg.setCornerRadius(dp(c, 10));
        v.setBackground(bg);
        int p = dp(c, 10);
        v.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    static TextView title(Context c, String t) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setTextSize(19);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.START);
        return v;
    }

    static TextView label(Context c, String t) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextColor(Color.parseColor("#9aa4b2"));
        v.setTextSize(13);
        v.setPadding(0, dp(c, 12), 0, dp(c, 4));
        return v;
    }

    static EditText input(Context c, boolean password) {
        EditText e = new EditText(c);
        e.setTextColor(Color.WHITE);
        e.setTextSize(16);
        e.setSingleLine(true);
        e.setInputType(password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT);
        // منع الخزنة من الاقتراح على نفسها
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1e2430"));
        bg.setCornerRadius(dp(c, 10));
        e.setBackground(bg);
        int p = dp(c, 12);
        e.setPadding(p, p, p, p);
        return e;
    }

    static Button button(Context c, String t, boolean primary) {
        Button b = new Button(c);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(primary ? "#2f7d5b" : "#2a3140"));
        bg.setCornerRadius(dp(c, 10));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(c, 48), 1f);
        lp.setMargins(dp(c, 4), dp(c, 16), dp(c, 4), 0);
        b.setLayoutParams(lp);
        return b;
    }

    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }
}
