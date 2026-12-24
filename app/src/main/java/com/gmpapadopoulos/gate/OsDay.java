package com.gmpapadopoulos.gate;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Today's outcome and tasks from Michalis OS. The daily brief task writes one all-day calendar
 * event titled "[OS] the main outcome". Its description holds one task per line, and an optional
 * line starting with "First:". Gate reads it from the calendar already on the phone, so it needs
 * no internet access.
 */
final class OsDay {

    static final String MARK = "[OS]";

    String outcome = "";
    String first = "";
    final List<String> tasks = new ArrayList<>();

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** Null when there is no permission or no event for today. */
    static OsDay today(Context c) {
        if (!allowed(c)) return null;
        long day = Clock.day().toEpochDay() + 2440588L; // Julian day number, as the calendar uses
        Uri.Builder b = CalendarContract.Instances.CONTENT_BY_DAY_URI.buildUpon();
        ContentUris.appendId(b, day);
        ContentUris.appendId(b, day);
        String[] proj = {CalendarContract.Instances.TITLE, CalendarContract.Instances.DESCRIPTION};
        try (Cursor cur = c.getContentResolver().query(b.build(), proj, null, null, null)) {
            while (cur != null && cur.moveToNext()) {
                OsDay d = fromEvent(cur.getString(0), cur.getString(1));
                if (d != null) return d;
            }
        } catch (Throwable t) {
            Diag.e(c, "read the calendar", t);
        }
        return null;
    }

    /** Turns a calendar event into a day, or null if it isn't an [OS] event. */
    static OsDay fromEvent(String title, String description) {
        if (title == null || !title.trim().toUpperCase(Locale.ROOT).startsWith(MARK)) return null;
        OsDay d = new OsDay();
        d.outcome = title.trim().substring(MARK.length()).trim();
        parse(d, description);
        return d;
    }

    private static void parse(OsDay d, String description) {
        if (description == null) return;
        String text = description.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]+>", " ");
        for (String line : text.split("\n")) {
            String t = line.trim().replaceFirst("^([-*\\u2022]|\\d+[.)])\\s*", "").trim();
            if (t.isEmpty()) continue;
            if (t.toLowerCase(Locale.ROOT).startsWith("first:")) {
                d.first = t.substring(6).trim();
            } else if (d.tasks.size() < 3) {
                d.tasks.add(t);
            }
        }
    }

    private OsDay() {}
}
