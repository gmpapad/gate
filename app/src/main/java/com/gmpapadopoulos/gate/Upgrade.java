package com.gmpapadopoulos.gate;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;

/** One-time clean-up after an update, and removal of day-by-day leftovers. */
final class Upgrade {

    private static final int LEVEL = 16;
    /** 22 December 2026, the day Gate began to hand notes to Keep. */
    private static final long KEEP_SINCE = 1_797_897_600_000L;
    private static final String[] DAILY = {"journal_", "journalSaved_", "medStart_", "medDone_",
            "medMs_", "nightDraft_"};

    static void run(Context c) {
        try {
            SharedPreferences st = Rules.st(c);
            int had = st.getInt("upgraded", 0);
            if (had == 15) {
                // 0.14 and 0.15 counted notes as sent once a button was pressed. Send those again.
                // What went to a Google Doc before that stays sent.
                long sent = Config.docUrl(c).isEmpty() ? 0 : Math.min(st.getLong(Notes.PREF_SENT, 0), KEEP_SINCE);
                st.edit().putLong(Notes.PREF_SENT, sent).putInt("upgraded", LEVEL).apply();
                Diag.log(c, "Updated to rules version " + LEVEL + ", notes go to Keep again");
            } else if (had < 15) {
                fromOldGrey(c, st);
                fromOldQuiet(c, st);
                Config.upgrade(c);
                SharedPreferences.Editor e = st.edit().putInt("upgraded", LEVEL);
                for (String k : st.getAll().keySet()) {
                    // Chat names and timers of earlier versions.
                    if (k.startsWith("seen_") || k.startsWith("visit") || k.startsWith("lock")
                            || k.startsWith("ml") || k.startsWith("esc") || k.startsWith("foc")
                            || k.startsWith("cd") || k.startsWith("wf") || k.startsWith("setOpen")
                            || k.startsWith("qPrev") || k.startsWith("pause") || k.startsWith("calm")
                            || k.equals("emergencyUntil") || k.equals("cooldownUntil") || k.equals("travelUntil")) {
                        e.remove(k);
                    }
                }
                e.apply();
                Diag.log(c, "Updated to rules version " + LEVEL);
            }
            Notes.rescueDrafts(c);
            prune(st);
        } catch (Throwable t) {
            Diag.e(c, "update clean-up", t);
        }
    }

    /** Earlier versions also switched colour correction. Put that back and leave it alone from now on. */
    private static void fromOldGrey(Context c, SharedPreferences st) {
        if (!st.getBoolean("grayByGate", false)) return;
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED) {
            int mode = st.getInt("grayPrevMode", -1);
            if (mode != -1) {
                Settings.Secure.putInt(c.getContentResolver(), "accessibility_display_daltonizer", mode);
            }
            Settings.Secure.putInt(c.getContentResolver(), "accessibility_display_daltonizer_enabled",
                    st.getInt("grayPrevOn", 0));
        }
        st.edit().remove("grayByGate").remove("grayPrevOn").remove("grayPrevMode").apply();
    }

    /** Earlier versions used one shared Do Not Disturb rule. End it, the new mode takes over. */
    private static void fromOldQuiet(Context c, SharedPreferences st) {
        if (!st.contains("quietByGate") || !Modes.allowed(c)) return;
        c.getSystemService(NotificationManager.class)
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
        st.edit().remove("quietByGate").remove("quietReset14").apply();
    }

    /** Drafts and timers carry the day in their name. After two weeks they go. */
    private static void prune(SharedPreferences st) {
        String oldest = Clock.day().minusDays(14).toString();
        SharedPreferences.Editor e = null;
        for (String k : st.getAll().keySet()) {
            for (String p : DAILY) {
                if (k.startsWith(p) && k.substring(p.length()).compareTo(oldest) < 0) {
                    if (e == null) e = st.edit();
                    e.remove(k);
                }
            }
        }
        if (e != null) e.apply();
    }

    private Upgrade() {}
}
