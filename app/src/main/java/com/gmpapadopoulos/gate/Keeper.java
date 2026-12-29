package com.gmpapadopoulos.gate;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Keeps Gate on. Once everything is set up, its pages in Android's Settings stay closed at every
 * hour, and only a request made a day earlier opens them. With the one-time computer step Gate also
 * switches itself back on, whatever switched it off. Without it, Gate tells you that it is off.
 */
final class Keeper {

    /** Asking to remove Gate takes a day. An urge doesn't last that long, a decision does. */
    static final long REMOVAL_WAIT_MS = 24 * 3600_000L;
    static final long REMOVAL_OPEN_MS = 30 * 60_000L;

    private static final String A11Y = "enabled_accessibility_services";
    private static final String PREF_ARMED = "armed";
    private static final int NOTE_ID = 15;

    /** Where Android keeps shortcuts that switch a service off without showing a page. */
    private static final String[] SHORTCUTS = {"accessibility_shortcut_target_service",
            "accessibility_button_targets", "accessibility_gesture_targets", "accessibility_qs_targets"};

    // ---- Removing Gate on purpose

    /** One timer covers the wait and the open time after it. */
    static boolean removalOpenAt(long left) {
        return left > 0 && left <= REMOVAL_OPEN_MS;
    }

    static boolean removalOpen(Context c) {
        return removalOpenAt(Locks.left(c, Locks.REMOVAL));
    }

    static long removalOpensIn(Context c) {
        return Math.max(0, Locks.left(c, Locks.REMOVAL) - REMOVAL_OPEN_MS);
    }

    static void askRemoval(Context c) {
        if (Locks.on(c, Locks.REMOVAL)) return;
        Locks.start(c, Locks.REMOVAL, REMOVAL_WAIT_MS + REMOVAL_OPEN_MS);
        Diag.log(c, "Asked to remove Gate");
    }

    /** Takes the protection off and opens Android's own question whether to uninstall. */
    static void remove(Context c) {
        if (!removalOpen(c)) return;
        Rules.st(c).edit().remove(PREF_ARMED).apply();
        c.getSystemService(DevicePolicyManager.class).removeActiveAdmin(new ComponentName(c, AdminReceiver.class));
        Diag.log(c, "Uninstall protection taken off, on request");
        // Android needs a moment to take it off.
        new Handler(Looper.getMainLooper()).postDelayed(() -> Ui.start(c, new Intent(Intent.ACTION_DELETE,
                Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)), 800);
    }

    // ---- Armed: everything was on once, so from then on it should stay on

    static boolean armed(Context c) {
        SharedPreferences st = Rules.st(c);
        if (st.getBoolean(PREF_ARMED, false)) return true;
        if (!Setup.missing(c).isEmpty()) return false;
        st.edit().putBoolean(PREF_ARMED, true).apply();
        grace();
        Diag.log(c, "Everything is on. From now on Gate's pages in Settings are closed");
        return true;
    }

    private static volatile long graceUntil;

    /** You have just switched something on. Its page closes by itself, Gate needn't help. */
    static void grace() {
        graceUntil = SystemClock.elapsedRealtime() + 4_000;
    }

    static boolean protecting(Context c) {
        return SystemClock.elapsedRealtime() > graceUntil && !removalOpen(c) && (armed(c) || Rules.settingsClosed(c));
    }

    // ---- Switching Gate back on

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

    static String without(String value, String full, String shortForm) {
        StringBuilder sb = new StringBuilder();
        for (String part : value.split(":")) {
            if (part.isEmpty() || part.equals(full) || part.equals(shortForm)) continue;
            sb.append(sb.length() > 0 ? ":" : "").append(part);
        }
        return sb.toString();
    }

    static boolean able(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    /** A floating button or the volume keys can switch Gate off. Only the computer step cures that. */
    static boolean onShortcut(Context c) {
        ComponentName gate = new ComponentName(c, GateService.class);
        for (String k : SHORTCUTS) {
            try {
                if (has(Settings.Secure.getString(c.getContentResolver(), k), gate.flattenToString(),
                        gate.flattenToShortString())) return true;
            } catch (Throwable t) {
                // This version of Android doesn't let apps see that one.
            }
        }
        return false;
    }

    static void repair(Context c) {
        try {
            if (removalOpen(c) && !Setup.service(c) && Rules.st(c).getBoolean(PREF_ARMED, false)) {
                // Switched off on purpose, in the time that is meant for it. Then it stays off.
                Rules.st(c).edit().remove(PREF_ARMED).apply();
                Diag.log(c, "Gate was switched off, as asked for a day ahead");
            }
            if (removalOpen(c) || !armed(c)) return;
            if (!able(c)) {
                tell(c);
                return;
            }
            ContentResolver cr = c.getContentResolver();
            ComponentName gate = new ComponentName(c, GateService.class);
            String full = gate.flattenToString();
            String brief = gate.flattenToShortString();
            for (String k : SHORTCUTS) {
                try {
                    String v = Settings.Secure.getString(cr, k);
                    if (!has(v, full, brief)) continue;
                    Settings.Secure.putString(cr, k, without(v, full, brief));
                    Diag.log(c, "Took Gate off a shortcut (" + k + ")");
                } catch (Throwable t) {
                    // This version of Android doesn't let apps see that one.
                }
            }
            String a = Settings.Secure.getString(cr, A11Y);
            if (!has(a, full, brief)) {
                Settings.Secure.putString(cr, A11Y, add(a, full, brief));
                Settings.Secure.putInt(cr, "accessibility_enabled", 1);
                Diag.log(c, "Gate switched itself back on");
            }
        } catch (Throwable t) {
            Diag.e(c, "switch Gate back on", t);
        }
    }

    /** Gate is off and can't help itself. A notification says so, and goes when it is back on. */
    private static void tell(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (Setup.service(c)) {
            nm.cancel(NOTE_ID);
            return;
        }
        nm.createNotificationChannel(new NotificationChannel("off", "Gate is off", NotificationManager.IMPORTANCE_HIGH));
        nm.notify(NOTE_ID, new Notification.Builder(c, "off")
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("Gate is off")
                .setContentText("Nothing is blocked right now. Tap to switch it on again.")
                .setContentIntent(PendingIntent.getActivity(c, 9, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build());
        Diag.log(c, "Gate is off, sent a notification");
    }

    private static ContentObserver observer;

    /** Watches Android's list of running services from whichever part of Gate is alive. */
    static synchronized void watch(Context app) {
        try {
            if (observer != null) return;
            final Context c = app.getApplicationContext();
            observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    repair(c);
                }
            };
            for (String k : new String[]{A11Y, SHORTCUTS[0], SHORTCUTS[1], SHORTCUTS[2], SHORTCUTS[3]}) {
                c.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(k), false, observer);
            }
        } catch (Throwable t) {
            Diag.e(app, "watch settings", t);
        }
    }

    private Keeper() {}
}
