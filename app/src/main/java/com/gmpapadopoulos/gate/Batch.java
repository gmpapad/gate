package com.gmpapadopoulos.gate;

import android.app.Notification;
import android.service.notification.StatusBarNotification;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Notifications of feed apps come together, three times a day. In a field experiment that made
 * people calmer than one by one, and also calmer than none at all. Messages, calls and everything
 * else come as always, also from these apps.
 */
final class Batch {

    private static final int[] HOURS = {9, 13, 18};
    /** After each of these hours they come straight through for a while. */
    private static final int OPEN_MIN = 10;

    private static final Set<String> NOW = new HashSet<>(Arrays.asList(
            Notification.CATEGORY_CALL, Notification.CATEGORY_MISSED_CALL, Notification.CATEGORY_MESSAGE,
            Notification.CATEGORY_ALARM, Notification.CATEGORY_REMINDER, Notification.CATEGORY_EVENT,
            Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS));

    /** Milliseconds until the next time, or 0 when it is now. */
    static long waitFrom(LocalDateTime t) {
        long now = t.toLocalTime().toSecondOfDay();
        for (int h : HOURS) {
            long at = h * 3600L;
            if (now < at) return (at - now + 5) * 1000;
            if (now < at + OPEN_MIN * 60L) return 0;
        }
        return (24 * 3600L - now + HOURS[0] * 3600L + 5) * 1000;
    }

    /** Only plain news: nothing that is still going on, and nothing with a time of its own. */
    static boolean canWait(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null || !sbn.isClearable()) return false;
        if ((n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0) return false;
        return n.category == null || !NOW.contains(n.category);
    }

    private Batch() {}
}
