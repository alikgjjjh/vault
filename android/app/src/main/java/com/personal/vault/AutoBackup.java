package com.personal.vault;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * نسخ احتياطي تلقائي إلى مجلد يختاره المستخدم في الهاتف.
 * الملف المنسوخ هو ملف الخزنة المشفّر نفسه، فلا يحتوي أي سر مقروء.
 */
final class AutoBackup {
    private AutoBackup() {}

    private static final Object LOCK = new Object();
    private static final int KEEP_DATED = 7;

    /** يُستدعى بعد كل حفظ ناجح للخزنة. لا يرمي أي استثناء ولا يعطّل الحفظ. */
    static void onSaved(final Context ctx, final File vaultFile) {
        try {
            if (VaultPrefs.autoUri(ctx).isEmpty()) return;
            final byte[] data = java.nio.file.Files.readAllBytes(vaultFile.toPath());
            new Thread(() -> run(ctx, data)).start();
        } catch (Throwable ignored) { }
    }

    /** نسخة فورية من ملف الخزنة الحالي. يعيد true عند النجاح. */
    static boolean runNow(Context ctx, File vaultFile) {
        try {
            if (!vaultFile.exists()) return false;
            return run(ctx, java.nio.file.Files.readAllBytes(vaultFile.toPath()));
        } catch (Throwable t) {
            VaultPrefs.setAutoResult(ctx, "read_failed");
            return false;
        }
    }

    private static boolean run(Context ctx, byte[] data) {
        synchronized (LOCK) {
            try {
                String s = VaultPrefs.autoUri(ctx);
                if (s.isEmpty()) return false;
                Uri tree = Uri.parse(s);
                ContentResolver cr = ctx.getContentResolver();
                String rootId = DocumentsContract.getTreeDocumentId(tree);
                Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, rootId);

                String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
                write(cr, tree, rootId, parent, "vault-latest.json", data);
                write(cr, tree, rootId, parent, "vault-" + day + ".json", data);
                prune(cr, tree, rootId);

                VaultPrefs.setAutoResult(ctx, "");
                VaultPrefs.markBackup(ctx);
                return true;
            } catch (Throwable t) {
                VaultPrefs.setAutoResult(ctx, "write_failed");
                return false;
            }
        }
    }

    private static String findId(ContentResolver cr, Uri tree, String rootId, String name) {
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId);
        try (Cursor c = cr.query(kids, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c == null) return null;
            while (c.moveToNext()) {
                if (name.equals(c.getString(1))) return c.getString(0);
            }
        }
        return null;
    }

    private static void write(ContentResolver cr, Uri tree, String rootId, Uri parent, String name, byte[] data) throws Exception {
        String id = findId(cr, tree, rootId, name);
        Uri target = id != null
                ? DocumentsContract.buildDocumentUriUsingTree(tree, id)
                : DocumentsContract.createDocument(cr, parent, "application/json", name);
        if (target == null) throw new java.io.IOException("create failed");
        try (OutputStream out = cr.openOutputStream(target, "wt")) {
            if (out == null) throw new java.io.IOException("open failed");
            out.write(data);
            out.flush();
        }
    }

    /** نبقي آخر 7 نسخ مؤرّخة فقط. */
    private static void prune(ContentResolver cr, Uri tree, String rootId) {
        try {
            Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId);
            List<String> names = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            try (Cursor c = cr.query(kids, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
                if (c == null) return;
                while (c.moveToNext()) {
                    String n = c.getString(1);
                    if (n != null && n.matches("vault-\\d{4}-\\d{2}-\\d{2}\\.json")) {
                        names.add(n);
                        ids.add(c.getString(0));
                    }
                }
            }
            List<String> sorted = new ArrayList<>(names);
            Collections.sort(sorted);
            int drop = sorted.size() - KEEP_DATED;
            for (int i = 0; i < drop; i++) {
                int ix = names.indexOf(sorted.get(i));
                DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, ids.get(ix)));
            }
        } catch (Throwable ignored) { }
    }
}
