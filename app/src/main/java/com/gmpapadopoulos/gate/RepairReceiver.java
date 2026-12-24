package com.gmpapadopoulos.gate;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/**
 * Wakes up every few minutes, after a reboot and after an update, even when Gate's service is off.
 * It starts and ends the grey and quiet modes on time and puts Gate's access back if it may.
 * Android can delay these alarms, and a force stop cancels them.
 */
public class RepairReceiver extends BroadcastReceiver {

    static final String ACTION = "com.gmpapadopoulos.gate.REPAIR";
    private static final int[] BOUNDARIES = {Rules.NIGHT_END, Rules.MORNING_OPEN, Rules.EVENING};

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i == null ? null : i.getAction();
        if (!ACTION.equals(a)) Diag.log(c, "Started after " + a);
        Keeper.repair(c);
        Modes.apply(c);
        Keeper.watch(c);
        arm(c);
    }

    /** Minutes until the next moment something changes: 07:00, 08:30 or 23:00. */
    static int minutesToNext(int minuteOfDay) {
        for (int b : BOUNDARIES) if (minuteOfDay < b) return b - minuteOfDay;
        return 24 * 60 - minuteOfDay + BOUNDARIES[0];
    }

    /** Sets the next wake-up. Only a few a day, unless Gate can and should watch its own switches. */
    static void arm(Context c) {
        try {
            AlarmManager am = c.getSystemService(AlarmManager.class);
            PendingIntent pi = PendingIntent.getBroadcast(c, 7,
                    new Intent(c, RepairReceiver.class).setAction(ACTION),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            long in = minutesToNext(Clock.minuteOfDay()) * 60_000L;
            long focus = Locks.left(c, Locks.FOCUS);
            if (focus > 0) in = Math.min(in, focus + 1000);
            if (Keeper.able(c) && Rules.settingsClosed(c)) in = Math.min(in, 10 * 60_000L);
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + in, pi);
        } catch (Throwable t) {
            Diag.e(c, "arm repair alarm", t);
        }
    }
}
