package com.gmpapadopoulos.gate;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/**
 * A wake-up that does not depend on Gate's services running. After a reboot, an update, or every
 * few minutes, it checks that Gate's access is still on and puts it back in the protected hours.
 * Android may delay these alarms and cancels them on a force stop, so this is best effort.
 */
public class RepairReceiver extends BroadcastReceiver {

    static final String ACTION = "com.gmpapadopoulos.gate.REPAIR";
    private static final long EVERY_MS = 5 * 60_000L;

    @Override
    public void onReceive(Context c, Intent i) {
        Diag.log(c, "Repair alarm: " + (i == null ? "?" : i.getAction()));
        Keeper.repair(c);
        Gray.apply(c, Rules.grayWanted(c));   // on in its hours, the original colours back after
        Quiet.apply(c, Quiet.wanted(c));
        Keeper.watch(c);
        arm(c);
    }

    static void arm(Context c) {
        try {
            AlarmManager am = c.getSystemService(AlarmManager.class);
            PendingIntent pi = PendingIntent.getBroadcast(c, 7,
                    new Intent(c, RepairReceiver.class).setAction(ACTION),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + EVERY_MS, pi);
        } catch (Throwable t) {
            Diag.e(c, "arm repair alarm", t);
        }
    }
}
