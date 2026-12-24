package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.content.Intent;
import android.content.Context;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Notes into Google Keep. Keep has no way for another app to write a note silently, so Gate hands
 * the text to Keep's own "new note" screen and its accessibility service presses Save there.
 * Notes count as sent only once Keep has them.
 */
final class KeepLink {

    static final String PKG = "com.google.android.keep";
    private static final long WAIT_MS = 8_000;
    private static final Set<String> SAVE = new HashSet<>(Arrays.asList(
            "save", "αποθήκευση", "enregistrer", "guardar"));

    private static long startedAt;
    private static long pendingUpTo;
    private static boolean seen;
    /** How the note starts, to recognise it in Keep's own editor. */
    private static String sample = "";

    static boolean installed(Context c) {
        return Ui.installed(c, PKG);
    }

    static boolean auto(Context c) {
        return Config.get(c).keepOn && installed(c);
    }

    /** Sends every note Keep doesn't have yet. */
    static boolean sendNew(Activity a) {
        List<Notes.Entry> fresh = Notes.unsent(a);
        if (fresh.isEmpty() || !installed(a)) return false;
        String title = (fresh.size() == 1 ? fresh.get(0).source : "Gate notes") + ", "
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH));
        String body = fresh.size() == 1 ? fresh.get(0).text : Notes.format(fresh);
        startedAt = System.currentTimeMillis();
        pendingUpTo = 0;
        for (Notes.Entry e : fresh) pendingUpTo = Math.max(pendingUpTo, e.t); // a re-saved journal isn't the last line
        String first = fresh.get(0).text.trim();
        sample = first.substring(0, Math.min(24, first.length()));
        seen = false;
        try {
            a.startActivity(new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(PKG)
                    .putExtra(Intent.EXTRA_SUBJECT, title)
                    .putExtra(Intent.EXTRA_TITLE, title)
                    .putExtra(Intent.EXTRA_TEXT, body));
            GateService g = GateService.instance;
            if (g != null) g.watchKeep(); // also times out if Keep never comes up
            else pendingUpTo = 0;         // nobody to press Save, so the note stays "to send"
            return true;
        } catch (Throwable t) {
            pendingUpTo = 0;
            Diag.e(a, "open Keep", t);
            Toast.makeText(a, "Keep didn't open. The note is safe in Gate.", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    static boolean pending() {
        return pendingUpTo > 0;
    }

    static boolean isSaveLabel(CharSequence cs) {
        return cs != null && SAVE.contains(cs.toString().trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Called while a note is on its way. Presses Save when it shows. Returns true once finished.
     * Keep's editor has no Save button and keeps what is in it, so seeing the note there counts too.
     */
    static boolean advance(Context c, AccessibilityNodeInfo root) {
        if (pendingUpTo == 0) return true;
        boolean keepUp = root != null && root.getPackageName() != null
                && PKG.contentEquals(root.getPackageName());
        if (keepUp) {
            seen = true;
            if (press(root, 0, new int[]{0})) {
                Diag.log(c, "Keep: pressed Save");
                done(c);
                Toast.makeText(c, "Saved to Keep", Toast.LENGTH_SHORT).show();
                return true;
            }
        }
        if (System.currentTimeMillis() - startedAt < WAIT_MS) return false;
        if (keepUp && !sample.isEmpty() && !root.findAccessibilityNodeInfosByText(sample).isEmpty()) {
            Diag.log(c, "Keep: the note is in its editor, which saves by itself");
            done(c);
        } else {
            Diag.log(c, !seen ? "Keep: never came up" : keepUp ? "Keep: no Save button found"
                    : "Keep: closed before the note was saved");
            pendingUpTo = 0; // stays on the "to send" list, so nothing gets lost
            Toast.makeText(c, "Not in Keep yet. The note is safe in Gate.", Toast.LENGTH_LONG).show();
        }
        return true;
    }

    private static void done(Context c) {
        Rules.st(c).edit().putLong(Notes.PREF_SENT, pendingUpTo).apply();
        pendingUpTo = 0;
    }

    private static boolean press(AccessibilityNodeInfo n, int depth, int[] count) {
        if (n == null || depth > 25 || count[0]++ > 400) return false;
        if (!n.isEditable() && (isSaveLabel(n.getText()) || isSaveLabel(n.getContentDescription()))) {
            AccessibilityNodeInfo t = n;
            for (int i = 0; i < 4 && t != null; i++) {
                if (t.isClickable() && t.isEnabled()) {
                    return t.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }
                t = t.getParent();
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            if (press(n.getChild(i), depth + 1, count)) return true;
        }
        return false;
    }

    private KeepLink() {}
}
