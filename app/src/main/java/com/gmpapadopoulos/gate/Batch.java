package com.gmpapadopoulos.gate;

import android.app.Notification;
import android.service.notification.StatusBarNotification;

import java.time.LocalDateTime;

/**
 * Notifications of feed apps come together, three times a day. In a field experiment that made
 * people calmer than one by one, and also calmer than none at all. Messages, calls and everything
 * else come as always.
 */
final class Batch {

    private static final int[] HOURS = {9, 13, 18};
    /** After each of these hours they come straight through for a while. */
    private static final int OPEN_MIN = 10;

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
        return !Notification.CATEGORY_CALL.equals(n.category) && !Notification.CATEGORY_ALARM.equals(n.category)
                && !Notification.CATEGORY_TRANSPORT.equals(n.category)
                && !Notification.CATEGORY_PROGRESS.equals(n.category);
    }

    private Batch() {}
}
