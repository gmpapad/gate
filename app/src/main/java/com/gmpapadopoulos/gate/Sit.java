package com.gmpapadopoulos.gate;

import android.app.AlarmManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * The five minutes of sitting, the second step of the morning. The time only runs on Gate's own
 * sitting screen, in a meditation app, or with the screen off, and only once the journal is
 * written and saved. It lives here rather than in a screen, because you may be in Headspace or
 * Calm while it runs.
 */
final class Sit {

    /** Internal time at which the current stretch began, 0 when the time isn't running. */
    private static long from;
    private static AlarmManager.OnAlarmListener alarm;

    private static String key() {
        return "medMs_" + Clock.today();
    }

    static synchronized boolean running() {
        return from > 0;
    }

    static synchronized long ms(Context c) {
        return Rules.st(c).getLong(key(), 0) + (from > 0 ? SystemClock.elapsedRealtime() - from : 0);
    }

    static boolean done(Context c) {
        return ms(c) >= Rules.MEDITATION_MS;
    }

    /** Starts the time, or keeps it going. Does nothing before the journal is saved. */
    static synchronized void run(Context c) {
        if (from > 0 || !Rules.morningActive(c) || !Rules.journalDone(c)) return;
        from = SystemClock.elapsedRealtime();
        // An alarm, because the phone may be asleep on the table when the time is up.
        AlarmManager am = c.getSystemService(AlarmManager.class);
        final Context app = c.getApplicationContext();
        alarm = () -> finish(app);
        am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, from + Math.max(0, Rules.MEDITATION_MS - ms(c)),
                "gate-sit", alarm, new Handler(Looper.getMainLooper()));
    }

    static synchronized void pause(Context c) {
        if (from == 0) return;
        long ms = ms(c);
        from = 0;
        Rules.st(c).edit().putLong(key(), ms).apply();
        if (alarm != null) c.getSystemService(AlarmManager.class).cancel(alarm);
        alarm = null;
    }

    /** Writes down what has passed, so little is lost if Android restarts Gate meanwhile. */
    static synchronized void note(Context c) {
        if (from == 0) return;
        long now = SystemClock.elapsedRealtime();
        Rules.st(c).edit().putLong(key(), ms(c)).apply();
        from = now;
    }

    /** Both steps done: the phone opens by itself, also in the middle of a longer session. */
    static void finish(Context c) {
        if (!done(c) || !Rules.journalDone(c) || !Rules.morningActive(c)) return;
        pause(c);
        Rules.markMorningDone(c);
        GateLog.add(c, GateLog.MORNING_DONE, "Morning", null, 0);
        Diag.log(c, "Morning done, the phone is open");
        Vibrator v = c.getSystemService(Vibrator.class);
        if (v != null) v.vibrate(VibrationEffect.createOneShot(800, VibrationEffect.DEFAULT_AMPLITUDE),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)); // also with touch buzzing off
        MorningActivity m = MorningActivity.instance;
        if (m != null) m.show();
    }

    private Sit() {}
}
