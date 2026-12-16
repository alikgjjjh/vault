package com.personal.vault;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.assist.AssistStructure;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.CancellationSignal;
import android.service.autofill.AutofillService;
import android.service.autofill.Dataset;
import android.service.autofill.FillCallback;
import android.service.autofill.FillContext;
import android.service.autofill.FillRequest;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveCallback;
import android.service.autofill.SaveInfo;
import android.service.autofill.SaveRequest;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.List;

public class VaultAutofillService extends AutofillService {
    private static final String CHANNEL = "save_prompt";

    @Override
    public void onFillRequest(FillRequest request, CancellationSignal cancel, FillCallback callback) {
        try {
            List<FillContext> ctxs = request.getFillContexts();
            AssistStructure structure = ctxs.get(ctxs.size() - 1).getStructure();
            ParsedStructure p = ParsedStructure.parse(structure);

            // لا نقترح داخل تطبيق الخزنة نفسه
            if (!p.hasFields() || getPackageName().equals(p.pkg)) {
                callback.onSuccess(null);
                return;
            }

            VaultStore store = VaultStore.get(this);
            if (!store.exists()) {
                callback.onSuccess(null);
                return;
            }

            // الوضع الصارم (الافتراضي): كل تعبئة تمرّ بشاشة التحقق، حتى لو كانت الخزنة مفتوحة
            if (VaultPrefs.strictFill(this) || !store.isUnlocked()) {
                callback.onSuccess(lockedResponse(this, p));
                return;
            }
            callback.onSuccess(buildResponse(this, p.usernameId, p.passwordId, p.webDomain, p.pkg));
        } catch (Throwable t) {
            try { callback.onSuccess(null); } catch (Throwable ignored) { }
        }
    }

    /** استجابة الخزنة المقفلة: زر «افتح الخزنة». */
    private static FillResponse lockedResponse(Context c, ParsedStructure p) {
        Intent i = new Intent(c, AuthActivity.class);
        if (p.usernameId != null) i.putExtra(AuthActivity.X_USER, p.usernameId);
        if (p.passwordId != null) i.putExtra(AuthActivity.X_PASS, p.passwordId);
        i.putExtra(AuthActivity.X_DOMAIN, p.webDomain);
        i.putExtra(AuthActivity.X_PKG, p.pkg);
        int req = (int) (System.nanoTime() & 0x7fffffff);
        IntentSender sender = PendingIntent.getActivity(c, req, i,
                PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_MUTABLE).getIntentSender();

        RemoteViews rv = presentation(c, "🔐 الخزنة", "اضغط وتحقق لإظهار الحسابات");
        FillResponse.Builder b = new FillResponse.Builder();
        b.setAuthentication(ids(p.usernameId, p.passwordId), sender, rv);
        SaveInfo si = saveInfo(p.usernameId, p.passwordId);
        if (si != null) b.setSaveInfo(si);
        return b.build();
    }

    /** يبني الاقتراحات للخزنة المفتوحة. قد يرجع null إن لم يوجد ما يُعرض. */
    static FillResponse buildResponse(Context c, AutofillId uid, AutofillId pid, String domain, String pkg) {
        List<Entry> matches;
        try {
            matches = VaultStore.get(c).match(domain, pkg);
        } catch (Exception e) {
            return null;
        }
        FillResponse.Builder b = new FillResponse.Builder();
        boolean any = false;
        for (Entry e : matches) {
            RemoteViews rv = presentation(c, e.title.isEmpty() ? (e.domain.isEmpty() ? e.pkg : e.domain) : e.title,
                    e.username.isEmpty() ? "بدون اسم مستخدم" : e.username);
            Dataset.Builder d = new Dataset.Builder(rv);
            boolean set = false;
            if (uid != null && !e.username.isEmpty()) { d.setValue(uid, AutofillValue.forText(e.username)); set = true; }
            if (pid != null) { d.setValue(pid, AutofillValue.forText(e.password)); set = true; }
            if (set) { b.addDataset(d.build()); any = true; }
        }
        SaveInfo si = saveInfo(uid, pid);
        if (si != null) b.setSaveInfo(si);
        if (!any && si == null) return null;
        return b.build();
    }

    private static SaveInfo saveInfo(AutofillId uid, AutofillId pid) {
        if (pid == null) return null;
        int type = SaveInfo.SAVE_DATA_TYPE_PASSWORD;
        SaveInfo.Builder sb = new SaveInfo.Builder(type, new AutofillId[]{pid});
        if (uid != null) {
            sb = new SaveInfo.Builder(type | SaveInfo.SAVE_DATA_TYPE_USERNAME, new AutofillId[]{pid});
            sb.setOptionalIds(new AutofillId[]{uid});
        }
        return sb.build();
    }

    private static AutofillId[] ids(AutofillId a, AutofillId b) {
        List<AutofillId> l = new ArrayList<>();
        if (a != null) l.add(a);
        if (b != null) l.add(b);
        return l.toArray(new AutofillId[0]);
    }

    private static RemoteViews presentation(Context c, String title, String sub) {
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.autofill_item);
        rv.setTextViewText(R.id.af_title, title);
        rv.setTextViewText(R.id.af_sub, sub);
        return rv;
    }

    // ---------- الحفظ ----------

    @Override
    public void onSaveRequest(SaveRequest request, SaveCallback callback) {
        try {
            List<FillContext> ctxs = request.getFillContexts();
            AssistStructure structure = ctxs.get(ctxs.size() - 1).getStructure();
            ParsedStructure p = ParsedStructure.parse(structure);
            if (p.passwordValue.isEmpty()) { callback.onSuccess(); return; }

            VaultStore store = VaultStore.get(this);
            if (store.isUnlocked()) {
                saveNow(store, p);
            } else {
                PendingSave.set(p.webDomain, p.pkg, p.usernameValue, p.passwordValue);
                notifyPending();
            }
            callback.onSuccess();
        } catch (Throwable t) {
            try { callback.onFailure("save failed"); } catch (Throwable ignored) { }
        }
    }

    private void saveNow(VaultStore store, ParsedStructure p) throws Exception {
        for (Entry e : store.match(p.webDomain, p.pkg)) {
            if (e.username.equals(p.usernameValue)) {
                if (!e.password.equals(p.passwordValue)) { e.password = p.passwordValue; store.put(e); }
                return;
            }
        }
        Entry e = Entry.create();
        e.domain = p.webDomain;
        e.pkg = p.webDomain.isEmpty() ? p.pkg : "";
        e.title = p.webDomain.isEmpty() ? p.pkg : p.webDomain;
        e.username = p.usernameValue;
        e.password = p.passwordValue;
        store.put(e);
    }

    /** الخزنة مقفلة: ننبّه المستخدم ليفتحها ويحفظ الحساب. */
    private void notifyPending() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "حفظ حساب جديد", NotificationManager.IMPORTANCE_HIGH));
        Intent i = new Intent(this, SaveActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("حفظ الحساب الجديد؟")
                .setContentText("اضغط لفتح الخزنة وحفظه")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60 * 1000L)
                .build();
        nm.notify(7, n);
    }
}
