package com.gmpapadopoulos.gate;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Notes into Google Keep. Keep has no way for another app to write a note silently, so Gate opens
 * Keep's own "share to Keep" screen with the text in it and saves there, the way you would: it
 * presses Save, or goes back, which saves too.
 *
 * Pressing a button proves nothing. The first time, and again after every update of Keep, Gate
 * opens Keep's list and looks for the note. If it can't find it there, it asks you. A note counts
 * as sent only once one of those has said yes.
 */
final class KeepLink {

    static final String PKG = "com.google.android.keep";

    /** The two ways to save. The second is for when you say that the first didn't work. */
    static final String SAVE = "save";
    static final String BACK = "back";

    private static final String PREF_HOW = "keepHow";
    private static final String PREF_PROVEN = "keepProven";
    private static final String PREF_ASK = "keepAsk";
    private static final String PREF_ASK_UP_TO = "keepAskUpTo";

    private enum Phase { IDLE, SHARE, LEAVING, LOOKING }

    private static Phase phase = Phase.IDLE;
    private static long phaseAt;
    private static long keepSince;
    private static long pressedAt;
    private static long seenAt;
    private static boolean heldSeen;
    private static boolean chose;
    private static int presses;
    private static String how = SAVE;
    private static long upTo;
    private static String title = "";
    /** How the note starts, to recognise it on Keep's screens. */
    private static String sample = "";
    private static Class<?> origin;
    /** Keep takes about 20,000 characters in one note. A long backlog goes in several. */
    private static final int MOST_TEXT = 15_000;
    private static int rounds;

    static boolean installed(Context c) {
        return Ui.installed(c, PKG);
    }

    static boolean auto(Context c) {
        return Config.get(c).keepOn && installed(c);
    }

    static boolean pending() {
        return phase != Phase.IDLE && inPhase() < 30_000; // never waits for good
    }

    /** Sends the notes Keep doesn't have yet, in one new note there. True when Keep is on its way up. */
    static boolean sendNew(Activity a) {
        if (pending()) return true;
        if (unsure(a) != null) { // it may be there already, and would arrive twice
            Toast.makeText(a, "Saved in Gate. First tell Gate whether the last note arrived in Keep.",
                    Toast.LENGTH_LONG).show();
            return false;
        }
        origin = a.getClass();
        rounds = 0;
        return send(a);
    }

    private static boolean send(Context c) {
        List<Notes.Entry> fresh = batch(Notes.unsent(c), MOST_TEXT);
        if (fresh.isEmpty() || !installed(c)) return false;
        rounds++;
        title = (fresh.size() == 1 ? fresh.get(0).source : "Gate notes") + ", "
                + Clock.local().format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH))
                + (rounds > 1 ? " (" + rounds + ")" : "");
        String body = fresh.size() == 1 ? fresh.get(0).text : Notes.format(fresh);
        upTo = Notes.newest(fresh);
        sample = sample(body);
        how = Rules.st(c).getString(PREF_HOW, SAVE);
        presses = 0;
        keepSince = 0;
        heldSeen = false;
        chose = false;
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(PKG)
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .putExtra(Intent.EXTRA_TITLE, title)
                .putExtra(Intent.EXTRA_TEXT, body);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!Ui.start(c, i)) {
            Toast.makeText(c, "Keep didn't open. The note is safe in Gate.", Toast.LENGTH_LONG).show();
            return false;
        }
        GateService g = GateService.instance;
        if (g != null) {
            to(Phase.SHARE);
            g.watchKeep();
        } else {
            Toast.makeText(c, "Press Save in Keep.", Toast.LENGTH_LONG).show(); // nobody else can
            ask(c);
        }
        return true;
    }

    /** The oldest notes that fit into one note of Keep's. A single long one goes alone. */
    static List<Notes.Entry> batch(List<Notes.Entry> all, int most) {
        List<Notes.Entry> l = new ArrayList<>(all);
        l.sort(Comparator.comparingLong(e -> e.t));
        int size = 0;
        for (int i = 0; i < l.size(); i++) {
            size += l.get(i).text.length() + 40;
            if (i > 0 && size > most) return new ArrayList<>(l.subList(0, i));
        }
        return l;
    }

    /** The first words, on one line, as Keep's list shows them. */
    static String sample(String body) {
        String first = body.trim();
        int line = first.indexOf('\n');
        if (line > 0) first = first.substring(0, line).trim();
        return first.substring(0, Math.min(24, first.length()));
    }

    private static void to(Phase p) {
        phase = p;
        phaseAt = SystemClock.elapsedRealtime();
    }

    private static long inPhase() {
        return SystemClock.elapsedRealtime() - phaseAt;
    }

    // ---- The steps, one look at the screen at a time

    /** Called a few times a second while a note is on its way. Returns true once finished. */
    static boolean advance(AccessibilityService g) {
        AccessibilityNodeInfo root = g.getRootInActiveWindow();
        boolean keepUp = root != null && root.getPackageName() != null && PKG.contentEquals(root.getPackageName());
        switch (phase) {
            case SHARE:
                return share(g, root, keepUp);
            case LEAVING:
                return leaving(g, root, keepUp);
            case LOOKING:
                return looking(g, root, keepUp);
            default:
                return true;
        }
    }

    /** Keep's share screen is up, or on its way. */
    private static boolean share(AccessibilityService g, AccessibilityNodeInfo root, boolean keepUp) {
        if (!keepUp) {
            if (heldSeen && SystemClock.elapsedRealtime() - seenAt > 1_500) {
                // You saved it or went back yourself, which Keep saves too.
                pressedAt = 0;
                to(Phase.LEAVING);
                return false;
            }
            if (keepSince > 0 && inPhase() > 6_000) return fail(g, "it closed before the note was saved");
            return inPhase() > 10_000 && fail(g, "it never came up");
        }
        long now = SystemClock.elapsedRealtime();
        if (keepSince == 0) keepSince = now;
        seenAt = now;
        AccessibilityNodeInfo button = SAVE.equals(how) ? saveButton(root) : null;
        if (button != null) {
            return press(g, button);
        }
        boolean ours = holds(root);
        heldSeen |= ours;
        // Newer versions first ask whether this goes into a new note or an old one.
        if (!ours && !chose && g instanceof GateService && ((GateService) g).inShareScreen()) {
            AccessibilityNodeInfo fresh = clickable(root, KeepLink::isNewNoteLabel);
            if (fresh != null) {
                chose = true;
                fresh.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                return false;
            }
        }
        // Give the screen a moment to finish drawing before deciding there is no button.
        if (ours && now - keepSince > (SAVE.equals(how) ? 2_500 : 700)) {
            if (SAVE.equals(how)) {
                Diag.log(g, "Keep: no Save button, going back instead. On screen: " + outline(root));
                how = BACK;
            }
            goBack(g);
            to(Phase.LEAVING);
            return false;
        }
        if (inPhase() < 12_000) return false;
        Diag.log(g, "Keep: can't find the note on its screen. On screen: " + outline(root));
        ask(g); // you may finish it by hand
        return fail(g, "its screen looks different. Press Save there yourself");
    }

    private static boolean press(AccessibilityService g, AccessibilityNodeInfo button) {
        presses++;
        pressedAt = SystemClock.elapsedRealtime();
        if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            how = BACK;
            goBack(g);
        }
        to(Phase.LEAVING);
        return false;
    }

    private static void goBack(AccessibilityService g) {
        presses++;
        pressedAt = SystemClock.elapsedRealtime();
        g.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
    }

    /** Pressed. The share screen has to disappear now. */
    private static boolean leaving(AccessibilityService g, AccessibilityNodeInfo root, boolean keepUp) {
        if (root == null) return inPhase() > 8_000 && fail(g, "the screen couldn't be read");
        if (keepUp && holds(root)) {
            // Saving can take a while when Keep has just started.
            if (SystemClock.elapsedRealtime() - pressedAt < (how.equals(SAVE) ? 2_500 : 1_300)) return false;
            if (presses >= 5) return fail(g, "its screen didn't close");
            how = BACK; // Save did nothing, or the first Back only closed the keyboard
            goBack(g);
            return false;
        }
        if (SystemClock.elapsedRealtime() - pressedAt < 500) return false;
        if (proven(g)) {
            Toast.makeText(g, "Saved to Keep", Toast.LENGTH_SHORT).show();
            return done(g, "saved (" + how + ")");
        }
        Intent list = g.getPackageManager().getLaunchIntentForPackage(PKG);
        if (list == null || !Ui.start(g, list.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            ask(g);
            to(Phase.IDLE);
            return true;
        }
        to(Phase.LOOKING);
        return false;
    }

    /** Keep's own list is open. Is the note there? */
    private static boolean looking(AccessibilityService g, AccessibilityNodeInfo root, boolean keepUp) {
        if (keepUp && inPhase() > 600 && lists(root, title) && lists(root, sample)) {
            Rules.st(g).edit().putString(PREF_PROVEN, version(g)).apply();
            Toast.makeText(g, "Saved to Keep. Gate checked.", Toast.LENGTH_SHORT).show();
            done(g, "saved (" + how + ") and found in its list");
            comeBack(g);
            return true;
        }
        if (inPhase() < 7_000) return false;
        Diag.log(g, "Keep: saved (" + how + "), but the note isn't in sight in its list. Asking you");
        ask(g);
        finished();
        comeBack(g);
        return true;
    }

    private static boolean done(Context c, String what) {
        Diag.log(c, "Keep: " + what);
        Rules.st(c).edit().putLong(Notes.PREF_SENT, upTo).remove(PREF_ASK).remove(Notes.PREF_IN_DOC).apply();
        finished();
        if (rounds < 6 && !Notes.unsent(c).isEmpty()) {
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (!pending() && !Sit.running()) send(c);
            }, 1_200);
        }
        return true;
    }

    /** Whichever of Gate's screens is in front shows how it went. */
    private static void finished() {
        to(Phase.IDLE);
        if (MorningActivity.instance != null) MorningActivity.instance.show();
        if (HomeActivity.instance != null) HomeActivity.instance.refreshNotes();
    }

    /** The note stays on the "to send" list, so nothing gets lost. */
    private static boolean fail(Context c, String why) {
        Diag.log(c, "Keep: not saved, " + why);
        Toast.makeText(c, "Not in Keep yet: " + why + ". The note is safe in Gate.", Toast.LENGTH_LONG).show();
        finished();
        return true;
    }

    private static void comeBack(Context c) {
        if (origin != null) {
            Ui.start(c, new Intent(c, origin).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }
    }

    // ---- Asking you, when Gate can't see it itself

    private static void ask(Context c) {
        Rules.st(c).edit().putString(PREF_ASK, title).putLong(PREF_ASK_UP_TO, upTo).apply();
    }

    /** The title of a note that should be in Keep, but nobody has seen it there yet. Or null. */
    static String unsure(Context c) {
        return pending() ? null : Rules.st(c).getString(PREF_ASK, null);
    }

    /** The question, with its two buttons. done runs after an answer. */
    static View question(Activity a, Runnable done) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.text(a, "Did \"" + unsure(a) + "\" arrive in Keep? Gate can't see it there.", 15, true, false),
                Ui.lp(a, 12));
        LinearLayout row = new LinearLayout(a);
        for (boolean yes : new boolean[]{true, false}) {
            Button b = Ui.secondary(a, yes ? "Yes" : "No");
            b.setOnClickListener(v -> {
                answer(a, yes);
                if (!Notes.unsent(a).isEmpty()) sendNew(a); // again, or what was written since
                done.run();
            });
            row.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        box.addView(row);
        return box;
    }

    private static void answer(Context c, boolean there) {
        SharedPreferences st = Rules.st(c);
        SharedPreferences.Editor e = st.edit().remove(PREF_ASK);
        String used = st.getString(PREF_HOW, SAVE);
        if (there) {
            e.putString(PREF_PROVEN, version(c)).putLong(Notes.PREF_SENT, st.getLong(PREF_ASK_UP_TO, 0))
                    .remove(Notes.PREF_IN_DOC);
        } else {
            e.remove(PREF_PROVEN).putString(PREF_HOW, SAVE.equals(used) ? BACK : SAVE); // try the other way
        }
        e.apply();
        Diag.log(c, "Keep: you said the note " + (there ? "arrived" : "didn't arrive") + " (" + used + ")");
    }

    private static boolean proven(Context c) {
        return version(c).equals(Rules.st(c).getString(PREF_PROVEN, ""));
    }

    private static String version(Context c) {
        try {
            return String.valueOf(c.getPackageManager().getPackageInfo(PKG, 0).getLongVersionCode());
        } catch (Throwable t) {
            return "?";
        }
    }

    /** One line for the Health screen. */
    static String state(Context c) {
        if (!installed(c)) return "not installed";
        if (!Config.get(c).keepOn) return "switched off";
        int n = Notes.unsent(c).size();
        return (proven(c) ? "checked, works" : "not checked yet") + (n > 0 ? ", " + n + " to send" : "");
    }

    // ---- Reading Keep's screen

    static boolean isSaveLabel(CharSequence cs) {
        if (cs == null || cs.length() > 24) return false;
        String s = Config.norm(cs);
        return s.equals("save") || s.startsWith("save note") || s.startsWith("save to") || s.startsWith("αποθηκευ")
                || s.equals("enregistrer") || s.equals("guardar") || s.equals("done") || s.startsWith("ολοκληρ");
    }

    private static boolean contains(CharSequence cs, String part) {
        return cs != null && !part.isEmpty() && cs.toString().contains(part);
    }

    /** The share screen or editor with this note in it. */
    private static boolean holds(AccessibilityNodeInfo root) {
        return Nodes.find(root, 600, n -> n.isEditable()
                && (contains(n.getText(), sample) || contains(n.getText(), title))) != null;
    }

    private static boolean lists(AccessibilityNodeInfo root, String part) {
        return Nodes.find(root, 900, n -> !n.isEditable()
                && (contains(n.getText(), part) || contains(n.getContentDescription(), part))) != null;
    }

    private static boolean isNewNoteLabel(CharSequence cs) {
        if (cs == null || cs.length() > 30) return false;
        String s = Config.norm(cs);
        return s.equals("new note") || s.startsWith("create new") || s.startsWith("create a new") || s.startsWith("new note")
                || s.startsWith("νεα σημειωση") || s.startsWith("δημιουργια νεα");
    }

    private static AccessibilityNodeInfo saveButton(AccessibilityNodeInfo root) {
        return clickable(root, KeepLink::isSaveLabel);
    }

    /** The button with a label like this, if it can be pressed now. The label may sit inside the button. */
    private static AccessibilityNodeInfo clickable(AccessibilityNodeInfo root, Predicate<CharSequence> label) {
        AccessibilityNodeInfo t = Nodes.find(root, 600, n -> !n.isEditable()
                && (label.test(n.getText()) || label.test(n.getContentDescription())));
        for (int i = 0; i < 4 && t != null; i++) {
            if (t.isClickable()) return t.isEnabled() ? t : null;
            t = t.getParent();
        }
        return null;
    }

    /** Which buttons and labels are on the share screen, without the note itself. For the report. */
    private static String outline(AccessibilityNodeInfo root) {
        StringBuilder sb = new StringBuilder();
        Nodes.find(root, 300, n -> {
            CharSequence label = n.getText() != null ? n.getText() : n.getContentDescription();
            if (n.isEditable() || label == null || label.length() > 24 || sb.length() > 500
                    || contains(label, sample) || contains(sample, label.toString())) return false;
            String cls = n.getClassName() == null ? "?" : n.getClassName().toString();
            sb.append(cls.substring(cls.lastIndexOf('.') + 1)).append(n.isClickable() ? "*" : "")
                    .append(" \"").append(label).append("\"; ");
            return false;
        });
        return sb.length() == 0 ? "nothing readable" : sb.toString();
    }

    private KeepLink() {}
}
