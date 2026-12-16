package com.gmpapadopoulos.gate;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/**
 * In the protected hours, if Gate's accessibility service or notification access gets switched
 * off, Gate switches it back on. This needs the one-time adb permission for secure settings.
 */
final class Keeper {

    private static final String A11Y = "enabled_accessibility_services";
    private static final String LISTENERS = "enabled_notification_listeners";

    /** Does a colon-separated setting value already hold this component? Handles both spellings. */
    static boolean has(String value, String full, String shortForm) {
        if (value == null) return false;
        for (String part : value.split(":")) {
            if (part.equals(full) || part.equals(shortForm)) return true;
        }
        return false;
    }

    static String add(String value, String full, String shortForm) {
        if (has(value, full, shortForm)) return value;
        return (value == null || value.isEmpty()) ? full : value + ":" + full;
    }

    private static boolean has(String value, ComponentName cn) {
        return has(value, cn.flattenToString(), cn.flattenToShortString());
    }

    private static String add(String value, ComponentName cn) {
        return add(value, cn.flattenToString(), cn.flattenToShortString());
    }

    static void repair(Context c) {
        try {
            if (!Gray.canWrite(c) || !Rules.protectedNow(c) || Rules.emergencyActive(c)) return;
            ContentResolver cr = c.getContentResolver();
            ComponentName gate = new ComponentName(c, GateService.class);
            ComponentName notif = new ComponentName(c, NotifWatcher.class);
            String a = Settings.Secure.getString(cr, A11Y);
            if (!has(a, gate)) {
                Settings.Secure.putString(cr, A11Y, add(a, gate));
                Settings.Secure.putInt(cr, "accessibility_enabled", 1);
                Diag.log(c, "Gate switched itself back on (accessibility)");
            }
            String n = Settings.Secure.getString(cr, LISTENERS);
            if (!has(n, notif)) {
                Settings.Secure.putString(cr, LISTENERS, add(n, notif));
                Diag.log(c, "Gate switched itself back on (notification access)");
            }
        } catch (Throwable t) {
            Diag.e(c, "switch Gate back on", t);
        }
    }

    private static ContentObserver observer;

    /** Watches those settings, and the grey-screen settings, from whichever Gate service is alive. */
    static synchronized void watch(Context app) {
        try {
            if (observer != null) return;
            final Context c = app.getApplicationContext();
            observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    repair(c);
                    GateService g = GateService.instance;
                    if (g != null) g.enforceGrayNow();
                }
            };
            ContentResolver cr = c.getContentResolver();
            for (String k : new String[]{A11Y, LISTENERS,
                    "accessibility_display_daltonizer_enabled", "accessibility_display_daltonizer"}) {
                cr.registerContentObserver(Settings.Secure.getUriFor(k), false, observer);
            }
        } catch (Throwable t) {
            Diag.e(app, "watch settings", t);
        }
    }

    private Keeper() {}
}
