package com.gmpapadopoulos.gate;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;

/** A plain log of what happened at the gate. Stays on the phone. */
final class GateLog {

    static final String BACK = "back";
    static final String OPENED = "opened";
    static final String THROUGH = "through";
    static final String TIMEUP_DONE = "timeup_done";
    static final String EXTENDED = "extended";
    static final String PAUSED = "paused";
    static final String LOOP = "loop";
    static final String LOOP_NOTE = "loop_note";
    static final String NIGHT_OVERRIDE = "night_override";
    static final String MORNING_DONE = "morning_done";
    static final String MORNING_SKIP = "morning_skip";
    static final String EMERGENCY = "emergency";
    static final String ESCAPE = "escape";
    static final String FOCUS = "focus";
    static final String RECENTS = "recents";
    static final String NUDGE = "nudge";
    static final String NUDGE_CLOSED = "nudge_closed";

    private static File file(Context c) {
        return new File(c.getFilesDir(), "log.jsonl");
    }

    static synchronized void add(Context c, String kind, String target, String reason, int minutes) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("k", kind);
            o.put("target", target == null ? "" : target);
            if (reason != null && !reason.isEmpty()) o.put("r", reason);
            if (minutes > 0) o.put("m", minutes);
            File f = file(c);
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(o.toString());
                w.write('\n');
            }
            if (f.length() > 400_000) trim(f);
        } catch (Exception ignored) {
        }
    }

    static synchronized List<JSONObject> since(Context c, long fromMs) {
        List<JSONObject> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = r.readLine()) != null) {
                try {
                    JSONObject o = new JSONObject(line);
                    if (o.optLong("t") >= fromMs) out.add(o);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void trim(File f) {
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = r.readLine()) != null) lines.add(line);
        } catch (Exception e) {
            return;
        }
        int from = Math.max(0, lines.size() - 2500);
        try (FileWriter w = new FileWriter(f, false)) {
            for (int i = from; i < lines.size(); i++) {
                w.write(lines.get(i));
                w.write('\n');
            }
        } catch (Exception ignored) {
        }
    }

    private GateLog() {}
}
