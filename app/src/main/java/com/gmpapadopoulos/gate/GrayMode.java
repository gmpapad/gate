package com.gmpapadopoulos.gate;

import android.annotation.TargetApi;
import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.service.notification.Condition;
import android.service.notification.ZenDeviceEffects;

/**
 * Grey through Android's own Modes (Android 15 and later). It only needs Do Not Disturb access, so
 * it works without the adb command. The mode silences nothing, it only takes the colour away.
 */
final class GrayMode {

    private static final Uri CONDITION = Uri.parse("condition://com.gmpapadopoulos.gate/grey");
    private static final String PREF_ID = "greyModeId";

    static boolean usable(Context c) {
        return Build.VERSION.SDK_INT >= 35 && Quiet.allowed(c);
    }

    /** ON, off, or why not. For the Health screen. */
    static String state(Context c) {
        if (Build.VERSION.SDK_INT < 35) return "needs Android 15";
        if (!Quiet.allowed(c)) return "needs Do Not Disturb access";
        String id = Rules.st(c).getString(PREF_ID, null);
        return id != null && active(c, id) ? "ON" : "off";
    }

    static void apply(Context c, boolean want) {
        if (!usable(c)) return;
        try {
            set(c, want);
        } catch (Throwable t) {
            Diag.e(c, "grey mode", t);
        }
    }

    @TargetApi(35)
    private static boolean active(Context c, String id) {
        return c.getSystemService(NotificationManager.class).getAutomaticZenRuleState(id)
                == Condition.STATE_TRUE;
    }

    @TargetApi(35)
    private static void set(Context c, boolean want) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        String id = Rules.st(c).getString(PREF_ID, null);
        if (id != null && nm.getAutomaticZenRule(id) == null) id = null; // deleted by hand
        if (id == null) {
            if (!want) return;
            id = nm.addAutomaticZenRule(new AutomaticZenRule.Builder("Gate grey", CONDITION)
                    .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    .setConfigurationActivity(new ComponentName(c, MainActivity.class))
                    .setTriggerDescription("23:00 to 08:30")
                    .setDeviceEffects(new ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build())
                    .build());
            Rules.st(c).edit().putString(PREF_ID, id).apply();
            Diag.log(c, "Grey mode created");
        }
        if (active(c, id) == want) return;
        // "User action" also overrides the mode having been switched off by hand in Quick Settings.
        nm.setAutomaticZenRuleState(id, new Condition(CONDITION, want ? "On until 08:30" : "Off",
                want ? Condition.STATE_TRUE : Condition.STATE_FALSE, Condition.SOURCE_USER_ACTION));
        Diag.log(c, "Grey mode " + (want ? "on" : "off")
                + (active(c, id) == want ? "" : ", but Android didn't follow"));
    }

    private GrayMode() {}
}
