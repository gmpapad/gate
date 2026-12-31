package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Notes into Google Keep. Keep has no door for other apps but its own "share to Keep" screen. Gate
 * opens that with the text in it, and you press Save. Gate doesn't touch or read Keep's screens:
 * versions 0.14 to 0.16 did, and every way of guessing what Keep shows went wrong somewhere.
 *
 * So Gate only ever says what it knows: that it handed the notes over, and when. One tap sends the
 * same ones again. Nothing is sent by itself, and everything stays in Gate too.
 */
final class KeepLink {

    static final String PKG = "com.google.android.keep";
    /** Keep takes about 20,000 characters in one note. More than this goes in several. */
    private static final int MOST_TEXT = 15_000;
    private static final long SAME_TIME_MS = 10 * 60_000L;

    /** The last hand-over: when, and what counted as sent before it. */
    private static final String AT = "keepAt";
    private static final String BEFORE = "keepBefore";
    /** Notes from before 0.17 that may or may not have reached Keep. Only sent if you ask. */
    private static final String OLD_FROM = "keepOldFrom";
    private static final String OLD_TO = "keepOldTo";

    private static long sharedAt = -2_000;

    static boolean installed(Context c) {
        return Ui.installed(c, PKG);
    }

    static boolean on(Context c) {
        return Config.get(c).keepOn && installed(c);
    }

    // ---- Handing over

    /** Opens Keep with everything it hasn't been given yet, as one new note. */
    static void give(Activity a) {
        share(a, batch(Notes.unsent(a), MOST_TEXT), false);
    }

    /** The same notes as last time, because they didn't arrive. */
    static void again(Activity a) {
        if (justShared()) return;
        SharedPreferences st = Rules.st(a);
        st.edit().putLong(Notes.PREF_SENT, st.getLong(BEFORE, 0)).remove(AT).apply();
        give(a);
    }

    static void giveOld(Activity a) {
        share(a, batch(old(a), MOST_TEXT), true);
    }

    static List<Notes.Entry> old(Context c) {
        SharedPreferences st = Rules.st(c);
        long from = st.getLong(OLD_FROM, 0);
        long to = st.getLong(OLD_TO, 0);
        List<Notes.Entry> l = new ArrayList<>();
        if (to > 0) for (Notes.Entry e : Notes.all(c)) if (e.t > from && e.t <= to) l.add(e);
        return l;
    }

    /** A double tap would send it twice. */
    private static boolean justShared() {
        return SystemClock.uptimeMillis() - sharedAt < 2_000;
    }

    private static void share(Activity a, List<Notes.Entry> l, boolean old) {
        if (l.isEmpty() || justShared()) return;
        sharedAt = SystemClock.uptimeMillis();
        String day = Clock.local().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH));
        String title = (l.size() == 1 ? l.get(0).source : old ? "Older Gate notes" : "Gate notes") + ", " + day;
        String body = l.size() == 1 ? l.get(0).text : Notes.format(l);
        // Not in a task of its own, so leaving Keep leads back here.
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(PKG)
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .putExtra(Intent.EXTRA_TITLE, title)
                .putExtra(Intent.EXTRA_TEXT, body);
        if (!Ui.start(a, i)) {
            Toast.makeText(a, "Keep didn't open. Everything is still safe in Gate.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(a, "Now press Save in Keep.", Toast.LENGTH_LONG).show();
        // Handed over. Whether you saved it there only you can see, so it can be sent again.
        SharedPreferences st = Rules.st(a);
        SharedPreferences.Editor e = st.edit();
        long now = System.currentTimeMillis();
        if (old) {
            // The last part stays on offer until you say "Leave them".
            if (l.size() < old(a).size()) e.putLong(OLD_FROM, Notes.newest(l));
        } else {
            // Several in a row, like a long backlog, are sent again together.
            long ago = now - st.getLong(AT, 0);
            if (ago < 0 || ago > SAME_TIME_MS) e.putLong(BEFORE, st.getLong(Notes.PREF_SENT, 0));
            e.putLong(Notes.PREF_SENT, Notes.newest(l)).putLong(AT, now);
        }
        e.apply();
        Diag.log(a, "Handed " + l.size() + (old ? " older" : "") + " notes to Keep");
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

    // ---- What you see of it

    /** Fills a part of a screen with what is waiting, or with one quiet line about the last time. */
    static void show(Activity a, LinearLayout box) {
        box.removeAllViews();
        if (!on(a)) return;
        int n = Notes.unsent(a).size();
        String last = last(a);
        if (n > 0) {
            Button send = Ui.secondary(a, n == 1 ? "Send 1 note to Keep" : "Send " + n + " notes to Keep");
            send.setOnClickListener(v -> give(a));
            box.addView(send);
        }
        if (last != null) { // also next to new ones, which "again" then takes along
            box.addView(Ui.text(a, "Handed to Keep " + last + ". Not there?", 13, false, true));
            Button again = Ui.secondary(a, "Send again");
            again.setOnClickListener(v -> again(a));
            box.addView(again);
        }
        int older = old(a).size();
        if (older == 0) return;
        box.addView(Ui.text(a, older + " older notes may never have reached Keep. They are safe in Gate.", 13, false, true));
        LinearLayout row = new LinearLayout(a);
        Button send = Ui.secondary(a, "Send them");
        send.setOnClickListener(v -> giveOld(a));
        Button leave = Ui.secondary(a, "Leave them");
        leave.setOnClickListener(v -> {
            Rules.st(a).edit().remove(OLD_FROM).remove(OLD_TO).apply();
            show(a, box);
        });
        row.addView(send, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(leave, new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(row);
    }

    /** "at 08:41" for half a day after a hand-over, then nothing. */
    private static String last(Context c) {
        long at = Rules.st(c).getLong(AT, 0);
        long ago = System.currentTimeMillis() - at;
        if (at == 0 || ago < 0 || ago > 12 * 3600_000L) return null;
        return "at " + LocalDateTime.ofInstant(Instant.ofEpochMilli(at), Clock.zone())
                .format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    /** For the Health screen, with what Keep itself says it can take. */
    static String state(Context c) {
        if (!installed(c)) return "not installed";
        if (!Config.get(c).keepOn) return "switched off";
        StringBuilder sb = new StringBuilder();
        try {
            sb.append(c.getPackageManager().getPackageInfo(PKG, 0).versionName);
            for (ResolveInfo r : c.getPackageManager().queryIntentActivities(
                    new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(PKG), 0)) {
                String n = r.activityInfo.name;
                sb.append(", ").append(n.substring(n.lastIndexOf('.') + 1));
            }
        } catch (Throwable t) {
            sb.append("couldn't be asked");
        }
        String last = last(c);
        return sb + ", " + Notes.unsent(c).size() + " waiting" + (last == null ? "" : ", handed over " + last);
    }

    /**
     * Up to 0.16 Gate's idea of what is in Keep was wrong in both directions. Everything from then
     * is set aside, so the first hand-over holds only what you write from now on.
     */
    static void startOver(Context c, long sentUpTo) {
        List<Notes.Entry> all = Notes.all(c);
        long newest = Notes.newest(all);
        SharedPreferences.Editor e = Rules.st(c).edit().remove("keepHow").remove("keepProven")
                .remove("keepAsk").remove("keepAskUpTo").remove(Notes.PREF_IN_DOC);
        if (newest > sentUpTo) e.putLong(OLD_FROM, sentUpTo).putLong(OLD_TO, newest).putLong(Notes.PREF_SENT, newest);
        e.apply();
    }

    private KeepLink() {}
}
