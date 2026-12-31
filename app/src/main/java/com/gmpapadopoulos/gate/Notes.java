package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Every note you write in Gate, in one place, each with a timestamp and the situation it came from.
 * Gate keeps its own copy and hands new ones to Google Keep (see KeepLink). A Google Doc works too,
 * by copy and paste, because Gate has no internet access.
 */
final class Notes {

    static final String PREF_SENT = "notesSentUpTo";
    /** From versions up to 0.16. */
    static final String PREF_IN_DOC = "notesInDoc";
    private static final String DOCS_PKG = "com.google.android.apps.docs.editors.docs";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    static final class Entry {
        long t;
        String source;
        String text;
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "notes.jsonl");
    }

    static synchronized boolean add(Context c, String source, String text) {
        if (text == null || text.trim().isEmpty()) return false;
        migrate(c);
        return append(c, now(c), source, text.trim());
    }

    /** Never earlier than what has been sent, or a note written after a clock change would never go. */
    private static long now(Context c) {
        return Math.max(System.currentTimeMillis(), Rules.st(c).getLong(PREF_SENT, 0) + 1);
    }

    private static boolean append(Context c, long t, String source, String text) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", t);
            o.put("s", source);
            o.put("x", text);
            try (FileWriter w = new FileWriter(file(c), true)) {
                w.write(o.toString());
                w.write('\n');
            }
            return true;
        } catch (Exception e) {
            Diag.e(c, "save a note", e);
            return false;
        }
    }

    /**
     * Saves the morning journal as one entry per day: the first save adds it, later saves replace
     * that day's entry. The file is rewritten through a temporary copy, so a failure leaves the old
     * notes intact. Returns false if anything went wrong.
     */
    static synchronized boolean saveJournal(Context c, String day, String source, String text) {
        migrate(c);
        try {
            JSONObject o = new JSONObject();
            o.put("t", now(c));
            o.put("s", source);
            o.put("x", text.trim());
            o.put("d", day);
            List<String> lines = new ArrayList<>();
            File f = file(c);
            if (f.exists()) {
                try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                    String line;
                    while ((line = r.readLine()) != null) lines.add(line);
                }
            }
            List<String> out = upsertDay(lines, day, o.toString());
            File tmp = new File(c.getFilesDir(), "notes.jsonl.tmp");
            try (FileWriter w = new FileWriter(tmp, false)) {
                for (String l : out) {
                    w.write(l);
                    w.write('\n');
                }
            }
            if (!tmp.renameTo(f)) throw new java.io.IOException("could not replace notes file");
            Diag.log(c, "Journal saved to Notes for " + day);
            return true;
        } catch (Exception e) {
            Diag.e(c, "save the journal", e);
            return false;
        }
    }

    /** Journal text from earlier days that was typed but never saved goes into the notes. */
    static void rescueDrafts(Context c) {
        android.content.SharedPreferences st = Rules.st(c);
        String today = Clock.today();
        for (java.util.Map.Entry<String, ?> e : st.getAll().entrySet()) {
            if (!e.getKey().startsWith("journal_") || !(e.getValue() instanceof String)) continue;
            String day = e.getKey().substring("journal_".length());
            String text = ((String) e.getValue()).trim();
            if (day.compareTo(today) >= 0 || text.isEmpty()
                    || text.equals(st.getString("journalSaved_" + day, null))) continue;
            if (saveJournal(c, day, "Morning journal (draft)", text)) {
                st.edit().putString("journalSaved_" + day, text).apply();
            }
        }
    }

    /** Replaces the line that holds this day's journal, or adds one at the end. */
    static List<String> upsertDay(List<String> lines, String day, String newLine) {
        String marker = "\"d\":\"" + day + "\"";
        List<String> out = new ArrayList<>();
        boolean done = false;
        for (String l : lines) {
            if (!done && l.contains(marker)) {
                out.add(newLine);
                done = true;
            } else {
                out.add(l);
            }
        }
        if (!done) out.add(newLine);
        return out;
    }

    /** Brings in the inbox lines that version 0.1 kept in captures.txt. Runs once. */
    private static void migrate(Context c) {
        if (Rules.st(c).getBoolean("notesMigrated", false)) return;
        Rules.st(c).edit().putBoolean("notesMigrated", true).apply();
        File old = new File(c.getFilesDir(), "captures.txt");
        if (!old.exists()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(old))) {
            String line;
            long base = System.currentTimeMillis() - 1000;
            int i = 0;
            while ((line = r.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                String text = line.length() > 18 ? line.substring(18).trim() : line.trim();
                append(c, base + i++, "Capture", text);
            }
        } catch (Exception ignored) {
        }
        //noinspection ResultOfMethodCallIgnored
        old.delete();
    }

    static synchronized List<Entry> all(Context c) {
        migrate(c);
        List<Entry> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = r.readLine()) != null) {
                try {
                    JSONObject o = new JSONObject(line);
                    Entry e = new Entry();
                    e.t = o.optLong("t");
                    e.source = o.optString("s", "");
                    e.text = o.optString("x", "");
                    out.add(e);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static List<Entry> unsent(Context c) {
        long from = Rules.st(c).getLong(PREF_SENT, 0);
        List<Entry> out = new ArrayList<>();
        for (Entry e : all(c)) if (e.t > from) out.add(e);
        return out;
    }

    /** A journal saved a second time keeps its place in the list, so the last line isn't always newest. */
    static long newest(List<Entry> list) {
        long t = 0;
        for (Entry e : list) t = Math.max(t, e.t);
        return t;
    }

    static String format(List<Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : list) {
            sb.append(Instant.ofEpochMilli(e.t).atZone(ZoneId.systemDefault()).format(STAMP))
                    .append("  ·  ").append(e.source).append('\n')
                    .append(e.text).append("\n\n");
        }
        return sb.toString().trim();
    }

    private static void copy(Context c, String text) {
        try {
            ClipboardManager cm = c.getSystemService(ClipboardManager.class);
            cm.setPrimaryClip(ClipData.newPlainText("Gate notes", text));
        } catch (Throwable ignored) {
        }
    }

    /** Opens the saved doc, in the Docs app if it is installed. */
    static boolean openDoc(Context c) {
        String url = Config.docUrl(c);
        if (url.isEmpty()) return false;
        if (!url.startsWith("http")) url = "https://" + url;
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Ui.installed(c, DOCS_PKG)) view.setPackage(DOCS_PKG);
        try {
            c.startActivity(view);
            return true;
        } catch (Throwable t) {
            try {
                c.startActivity(view.setPackage(null));
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    /** The one screen for notes: what is waiting, send it to the doc, or copy everything. */
    static void showDialog(Activity a, Runnable onChange) {
        List<Entry> fresh = unsent(a);
        List<Entry> every = all(a);
        String body;
        if (every.isEmpty()) {
            body = "No notes yet. Notes from breaks, your inbox and the morning journal land here, "
                    + "each with the time and where it came from.";
        } else if (fresh.isEmpty()) {
            body = "Nothing is waiting. " + every.size() + " notes are kept here. The last one:\n\n"
                    + format(every.subList(every.size() - 1, every.size()));
        } else {
            body = fresh.size() + " waiting:\n\n" + format(fresh);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("Notes").setMessage(body)
                .setNegativeButton("Close", null);
        boolean keep = !fresh.isEmpty() && KeepLink.installed(a);
        boolean doc = !fresh.isEmpty() && !Config.docUrl(a).isEmpty();
        if (keep) {
            b.setPositiveButton("Send to Keep", (d, w) -> KeepLink.give(a));
        } else if (doc) {
            b.setPositiveButton("Copy and open my Google Doc", (d, w) -> send(a, fresh, onChange));
        } else if (fresh.isEmpty() && KeepLink.installed(a) && !KeepLink.old(a).isEmpty()) {
            b.setPositiveButton("Send " + KeepLink.old(a).size() + " older notes to Keep", (d, w) -> KeepLink.giveOld(a));
        }
        if (keep && doc) {
            b.setNeutralButton("Google Doc instead", (d, w) -> send(a, fresh, onChange));
        } else if (!every.isEmpty()) {
            b.setNeutralButton("Copy everything", (d, w) -> {
                copy(a, format(every));
                Toast.makeText(a, "Copied all " + every.size() + " notes", Toast.LENGTH_SHORT).show();
            });
        }
        b.show();
    }

    private static void send(Activity a, List<Entry> fresh, Runnable onChange) {
        copy(a, format(fresh));
        Rules.st(a).edit().putLong(PREF_SENT, newest(fresh)).remove("keepAt").apply();
        if (onChange != null) onChange.run();
        if (Config.docUrl(a).isEmpty()) {
            Toast.makeText(a, "Copied. Add the link to your doc in Gate settings to open it from here.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(a, "Copied. Paste at the end of the doc.", Toast.LENGTH_LONG).show();
        if (!openDoc(a)) {
            Toast.makeText(a, "Couldn't open the doc. The notes are on your clipboard.", Toast.LENGTH_LONG).show();
        }
    }

    private Notes() {}
}
