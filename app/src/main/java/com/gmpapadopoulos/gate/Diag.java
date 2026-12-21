package com.gmpapadopoulos.gate;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** A small private log of things that went wrong, shown on the Health screen. Stays on the phone. */
final class Diag {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    private static File file(Context c) {
        return new File(c.getFilesDir(), "diag.log");
    }

    static synchronized void log(Context c, String msg) {
        try {
            File f = file(c);
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(LocalDateTime.now().format(STAMP) + "  " + msg.replace('\n', ' ') + "\n");
            }
            if (f.length() > 60_000) {
                List<String> keep = tail(c, 150);
                try (FileWriter w = new FileWriter(f, false)) {
                    for (String l : keep) w.write(l + "\n");
                }
            }
        } catch (Exception ignored) {
        }
    }

    static void e(Context c, String where, Throwable t) {
        log(c, "FAILED " + where + ": " + t);
    }

    static synchronized List<String> tail(Context c, int n) {
        List<String> all = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return all;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = r.readLine()) != null) all.add(line);
        } catch (Exception ignored) {
        }
        return all.size() <= n ? all : new ArrayList<>(all.subList(all.size() - n, all.size()));
    }

    private Diag() {}
}
