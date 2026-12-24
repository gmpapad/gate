package com.gmpapadopoulos.gate;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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
            this.fix = fix.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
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
        return l;
    }

    private Setup() {}
}
