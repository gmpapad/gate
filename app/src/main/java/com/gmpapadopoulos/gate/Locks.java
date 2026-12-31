package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

/**
 * Named timers that survive a restart of Gate, a reboot and a changed clock: breaks, focus, shut
 * messages, the settings wait. Within one boot the phone's internal timer decides. After a reboot
 * that timer starts over, so the clock is used, never for longer than the original time.
 */
final class Locks {

    static final String BREAK = "break";
    static final String FOCUS = "focus";
    static final String FEEDS = "feeds";
    static final String EMERGENCY = "emergency";
    static final String TRAVEL = "travel";
    static final String STOPPED = "stopped";
    static final String SETTINGS = "settings";
    static final String GREY_TEST = "greytest";
    static final String REMOVAL = "removal";
    static final String WAKE = "wake";
    static final String MESSAGES = "msg_"; // + package

    static void start(Context c, String name, long ms) {
        Rules.st(c).edit().putLong("lk_dur_" + name, ms)
                .putLong("lk_mark_" + name, SystemClock.elapsedRealtime())
                .putInt("lk_boot_" + name, Rules.bootCount(c))
                .putLong("lk_end_" + name, Clock.now() + ms).apply();
    }

    /** Like start, but never shortens a lock that already runs longer. */
    static void extend(Context c, String name, long ms) {
        if (left(c, name) < ms) start(c, name, ms);
    }

    static long left(Context c, String name) {
        SharedPreferences p = Rules.st(c);
        long dur = p.getLong("lk_dur_" + name, 0);
        if (dur == 0) return 0;
        return Timed.remaining(p.getInt("lk_boot_" + name, -2) == Rules.bootCount(c),
                p.getLong("lk_mark_" + name, 0), dur, SystemClock.elapsedRealtime(),
                p.getLong("lk_end_" + name, 0), Clock.now());
    }

    static boolean on(Context c, String name) {
        return left(c, name) > 0;
    }

    static void clear(Context c, String name) {
        Rules.st(c).edit().putLong("lk_dur_" + name, 0).apply();
    }

    private Locks() {}
}
