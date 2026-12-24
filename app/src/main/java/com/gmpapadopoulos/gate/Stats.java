package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * A few numbers per day, on the phone only: unlocks, message openings, minutes in feeds, and
 * minutes per site in the browser. They answer two questions: is this working, and which sites
 * should be behind the gate. Kept for five weeks.
 */
final class Stats {

    static final String UNLOCKS = "u";
    static final String MESSAGES = "m";
    static final String FEEDS = "f";
    private static final String HOSTS = "h";
    private static final int KEEP_DAYS = 35;
    private static final int MAX_HOSTS = 60;

    private static String day;
    private static JSONObject today;
    private static boolean dirty;

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("stats", Context.MODE_PRIVATE);
    }

    private static void load(Context c) {
        String d = Clock.today();
        if (d.equals(day) && today != null) return;
        flush(c);
        day = d;
        today = read(c, d);
        prune(c);
    }

    private static JSONObject read(Context c, String d) {
        try {
            return new JSONObject(sp(c).getString(d, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    static synchronized void add(Context c, String what, long n) {
        try {
            load(c);
            today.put(what, today.optLong(what) + n);
            dirty = true;
        } catch (Exception e) {
            Diag.e(c, "count " + what, e);
        }
    }

    static synchronized void addSite(Context c, String host, long ms) {
        if (host == null || host.isEmpty()) return;
        try {
            load(c);
            JSONObject h = today.optJSONObject(HOSTS);
            if (h == null) today.put(HOSTS, h = new JSONObject());
            if (!h.has(host) && h.length() >= MAX_HOSTS) return;
            h.put(host, h.optLong(host) + ms);
            dirty = true;
        } catch (Exception e) {
            Diag.e(c, "count site time", e);
        }
    }

    static synchronized long today(Context c, String what) {
        load(c);
        return today.optLong(what);
    }

    static synchronized void flush(Context c) {
        if (!dirty || today == null) return;
        sp(c).edit().putString(day, today.toString()).apply();
        dirty = false;
    }

    private static void prune(Context c) {
        SharedPreferences p = sp(c);
        String oldest = Clock.day().minusDays(KEEP_DAYS).toString();
        SharedPreferences.Editor e = null;
        for (String k : p.getAll().keySet()) {
            if (k.compareTo(oldest) < 0) {
                if (e == null) e = p.edit();
                e.remove(k);
            }
        }
        if (e != null) e.apply();
    }

    /**
     * Average per day over the seven days ending "back" days ago, counting only days with data, or
     * -1 when there are none. Today is left out because it isn't over.
     */
    static synchronized long average(Context c, String what, int back) {
        load(c);
        SharedPreferences p = sp(c);
        LocalDate d = Clock.day().minusDays(back);
        long sum = 0;
        int days = 0;
        for (int i = 1; i <= 7; i++) {
            String k = d.minusDays(i).toString();
            if (!p.contains(k)) continue;
            sum += read(c, k).optLong(what);
            days++;
        }
        return days == 0 ? -1 : sum / days;
    }

    /** Sites of the last seven days with the most time, longest first. */
    static synchronized List<Map.Entry<String, Long>> topSites(Context c, int max) {
        load(c);
        flush(c);
        Map<String, Long> all = new HashMap<>();
        for (int i = 0; i < 7; i++) {
            JSONObject h = read(c, Clock.day().minusDays(i).toString()).optJSONObject(HOSTS);
            if (h == null) continue;
            for (Iterator<String> it = h.keys(); it.hasNext(); ) {
                String k = it.next();
                all.merge(k, h.optLong(k), Long::sum);
            }
        }
        List<Map.Entry<String, Long>> list = new ArrayList<>(all.entrySet());
        list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        return list.size() <= max ? list : new ArrayList<>(list.subList(0, max));
    }

    static synchronized void forgetSites(Context c) {
        load(c);
        today.remove(HOSTS);
        dirty = true;
        flush(c);
        SharedPreferences.Editor e = sp(c).edit();
        for (String k : sp(c).getAll().keySet()) {
            JSONObject o = read(c, k);
            o.remove(HOSTS);
            e.putString(k, o.toString());
        }
        e.apply();
    }

    private Stats() {}
}
