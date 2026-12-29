package com.gmpapadopoulos.gate;

import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/** What Gate needs from Android, and the button that leads to the right switch. */
final class Setup {

    static final class Item {
        final String what;
        final String button;
        final Intent fix;

        Item(String what, String button, Intent fix) {
            this.what = what;
            this.button = button;
            this.fix = fix;
        }
    }

    static boolean service(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        ComponentName n = new ComponentName(c, GateService.class);
        return Keeper.has(on, n.flattenToString(), n.flattenToShortString());
    }

    static boolean notifications(Context c) {
        return c.getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(new ComponentName(c, NotifWatcher.class));
    }

    private static volatile long adminOffAt = -1;

    static boolean admin(Context c) {
        boolean on = c.getSystemService(DevicePolicyManager.class).isAdminActive(new ComponentName(c, AdminReceiver.class));
        if (!on) adminOffAt = SystemClock.elapsedRealtime();
        return on;
    }

    /**
     * It was still off a moment ago, so you have just pressed "Activate". That page closes by
     * itself, and a Back from Gate on top of that would leave Gate's own screen too.
     */
    static boolean adminJustOn() {
        return adminOffAt >= 0 && SystemClock.elapsedRealtime() - adminOffAt < 12_000;
    }

    /** Must be started without a new task, or Android closes the page again at once. */
    static Intent adminPage(Context c) {
        return new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, new ComponentName(c, AdminReceiver.class))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Android then refuses to uninstall, stop or "
                        + "clear Gate. To remove it on purpose, ask in Gate a day ahead.");
    }

    static List<Item> missing(Context c) {
        List<Item> l = new ArrayList<>();
        if (!service(c)) {
            l.add(new Item("Gate is off. Nothing is blocked until you switch it on.",
                    "Switch Gate on in Accessibility", new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        } else if (GateService.instance == null) {
            l.add(new Item("Gate is switched on, but Android isn't running it. Switch it off and on again.",
                    "Open Accessibility", new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }
        if (!notifications(c)) {
            l.add(new Item("Gate can't see who writes or calls.", "Allow notification access",
                    new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                    new ComponentName(c, NotifWatcher.class).flattenToString())));
        }
        if (!Modes.allowed(c)) {
            l.add(new Item("The grey screen and the quiet hours can't work yet.",
                    "Allow Do Not Disturb access", new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
        }
        if (!admin(c)) {
            l.add(new Item("Gate can still be uninstalled in two taps.", "Turn on uninstall protection", adminPage(c)));
        }
        return l;
    }

    private Setup() {}
}
