package com.gmpapadopoulos.gate;

import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sees who has written and whether someone is calling, so a message from your people always gets
 * you in, and calls are never covered. It reads chat names and message counts, never the messages,
 * and stores neither.
 */
public class NotifWatcher extends NotificationListenerService {

    static volatile NotifWatcher instance;

    private static final Pattern COUNT = Pattern.compile(
            "(\\d+)\\s+(?:new\\s+|νέα\\s+)?(?:messages|μηνύματα)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    static final class Conv {
        String title = "";
        boolean group;
        boolean call;
        int count = 1;
        /** When the newest message in it was sent, 0 when the notification doesn't say. */
        long newest;
    }

    static boolean callActive(String pkg) {
        NotifWatcher w = instance;
        if (w == null) return false;
        try {
            for (StatusBarNotification sbn : w.getActiveNotifications()) {
                if (!pkg.equals(sbn.getPackageName())) continue;
                Conv c = read(sbn);
                if (c != null && c.call) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Chat -> how many messages its notification held last time. Only in memory. */
    private static final Map<String, Integer> seen = new ConcurrentHashMap<>();
    /** Chat -> when its newest message was sent. Stays when the notification goes. */
    private static final Map<String, Long> newest = new ConcurrentHashMap<>();

    /** Android often shows the same notification again. Only more messages than before are news. */
    static boolean isNews(int count, Integer before) {
        return before == null || count > before;
    }

    /** An unread chat that WhatsApp shows again isn't a new message. */
    static boolean isNewer(long sent, Long before) {
        return before == null || sent > before;
    }

    private static boolean matters(Conv c, Config.Snapshot s) {
        return !c.call && !c.group && (s.isPerson(c.title) || c.count >= s.threshold); // a busy group isn't someone
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        Diag.log(this, "Notification reader connected");
        Keeper.watch(this);
        RepairReceiver.arm(this);
        try {
            visible.clear();
            for (StatusBarNotification sbn : getActiveNotifications()) visible.add(sbn.getKey());
        } catch (Throwable t) {
            Diag.e(this, "read notifications", t);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null) return;
            if (!Config.get(this).messaging(sbn.getPackageName())) {
                batch(sbn);
                return;
            }
            Conv c = read(sbn);
            if (c == null || c.call) return;
            String chat = sbn.getPackageName() + "|" + c.title;
            boolean news = isNews(c.count, seen.put(chat, c.count));
            if (c.newest > 0) { // a time says it better than a count
                Long before = newest.put(chat, c.newest);
                news = isNewer(c.newest, before);
            }
            if (news && matters(c, Config.get(this))) {
                Rules.st(this).edit().putLong("wrote_" + sbn.getPackageName(), sbn.getPostTime()).apply();
            }
        } catch (Throwable t) {
            Diag.e(this, "read a new notification", t);
        }
    }

    /** Feed notifications you can see already. What changes in them comes straight through. */
    private static final Set<String> visible = ConcurrentHashMap.newKeySet();
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** A feed's notification waits for the next of its three times. Android keeps it until then. */
    private void batch(StatusBarNotification sbn) {
        if (Config.get(this).mode(sbn.getPackageName()) != Config.WAIT || !Config.flag(this, "batchOn")) return;
        long wait = Batch.waitFrom(Clock.local());
        if (wait == 0 || visible.contains(sbn.getKey()) || !Batch.canWait(sbn)) {
            visible.add(sbn.getKey());
        } else if (isSummary(sbn)) {
            // A group's heading can come before what is in it. A moment later it is clear what that is.
            handler.postDelayed(() -> {
                try {
                    if (!hasVisibleChild(sbn)) snoozeNotification(sbn.getKey(), wait);
                } catch (Throwable t) {
                    Diag.e(this, "put off a group of notifications", t);
                }
            }, 600);
        } else {
            snoozeNotification(sbn.getKey(), wait);
        }
    }

    private static boolean isSummary(StatusBarNotification sbn) {
        return (sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }

    /** Putting off a group's heading puts off the whole group, also what you can see already. */
    private boolean hasVisibleChild(StatusBarNotification summary) {
        for (StatusBarNotification o : getActiveNotifications()) {
            if (o.getGroupKey().equals(summary.getGroupKey()) && !isSummary(o) && visible.contains(o.getKey())) return true;
        }
        return false;
    }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
        Diag.log(this, "Notification reader disconnected, asking Android to reconnect");
        try {
            requestRebind(new android.content.ComponentName(this, NotifWatcher.class));
        } catch (Throwable t) {
            Diag.e(this, "reconnect the notification reader", t);
        }
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        try {
            if (sbn != null) visible.remove(sbn.getKey());
            Conv c = sbn == null ? null : read(sbn);
            // The chat was opened or swiped away: its next message is news again.
            if (c != null) seen.remove(sbn.getPackageName() + "|" + c.title);
        } catch (Throwable t) {
            Diag.e(this, "read a removed notification", t);
        }
    }

    static Conv read(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null) return null;
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return null;
        Conv c = new Conv();
        boolean ongoing = (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0;
        c.call = ongoing && Notification.CATEGORY_CALL.equals(n.category);
        // Ongoing without a call is a backup or a web session. A call that isn't ongoing was missed.
        if (!c.call && (ongoing || Notification.CATEGORY_CALL.equals(n.category))) return null;
        Bundle e = n.extras != null ? n.extras : new Bundle();
        CharSequence conv = e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        CharSequence title = e.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence chosen = conv != null ? conv : title;
        c.title = chosen == null ? "" : chosen.toString();
        c.group = e.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);

        Parcelable[] msgs = e.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (msgs != null) {
            for (Parcelable m : msgs) if (m instanceof Bundle) c.newest = Math.max(c.newest, ((Bundle) m).getLong("time"));
        }
        int count = (msgs != null && msgs.length > 0) ? msgs.length : 1;
        count = Math.max(count, parse(conv));
        count = Math.max(count, parse(title));
        count = Math.max(count, parse(e.getCharSequence(Notification.EXTRA_TEXT)));
        count = Math.max(count, parse(e.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)));
        count = Math.max(count, parse(e.getCharSequence(Notification.EXTRA_SUB_TEXT)));
        c.count = count;

        // "Maria (3 messages)" -> "Maria"
        c.title = cleanTitle(c.title);
        return c;
    }

    /** "Maria (3 messages)" becomes "Maria". */
    static String cleanTitle(String t) {
        return t == null ? "" : t.replaceAll("\\s*\\(\\d+[^)]*\\)\\s*$", "").trim();
    }

    static int parse(CharSequence cs) {
        if (cs == null) return 0;
        Matcher m = COUNT.matcher(cs);
        int best = 0;
        while (m.find()) {
            try {
                best = Math.max(best, Integer.parseInt(m.group(1)));
            } catch (NumberFormatException ignored) {
            }
        }
        return best;
    }

    /**
     * Has someone on your list written, or a chat piled up, since this app was last closed? Returns
     * what happened, or null. A message counts even after its notification is gone.
     */
    static String personWrote(Context ctx, String pkg) {
        long read = Rules.st(ctx).getLong("read_" + pkg, 0);
        NotifWatcher w = instance;
        if (w != null) {
            try {
                Config.Snapshot s = Config.get(ctx);
                for (StatusBarNotification sbn : w.getActiveNotifications()) {
                    if (!pkg.equals(sbn.getPackageName()) || sbn.getPostTime() <= read) continue;
                    Conv c = read(sbn);
                    // WhatsApp shows old unread chats again whenever a new message comes in anywhere.
                    if (c != null && c.newest > 0 && c.newest <= read) continue;
                    if (c != null && matters(c, s)) {
                        return s.isPerson(c.title) ? c.title + " wrote" : c.count + " messages in one chat";
                    }
                }
            } catch (Throwable t) {
                Diag.e(ctx, "read notifications", t);
            }
        }
        long wrote = Rules.st(ctx).getLong("wrote_" + pkg, 0);
        return wrote > read && System.currentTimeMillis() - wrote < 12 * 3600_000L
                ? "Someone on your list wrote" : null;
    }

    /** For the Health screen: what Gate sees in each messaging app, and what it would do. */
    static String describe(Context ctx, boolean hideNames) {
        NotifWatcher w = instance;
        if (w == null) return "Gate isn't connected to your notifications. Check notification access.";
        StatusBarNotification[] all;
        try {
            all = w.getActiveNotifications();
        } catch (Throwable t) {
            Diag.e(ctx, "read notifications", t);
            return "Couldn't read your notifications.";
        }
        Config.Snapshot s = Config.get(ctx);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String pkg : Config.MESSAGING) {
            if (!Ui.installed(ctx, pkg) || s.mode(pkg) != Config.PEOPLE) continue;
            sb.append(Ui.label(ctx, pkg)).append('\n');
            boolean any = false;
            for (StatusBarNotification sbn : all) {
                Conv c = pkg.equals(sbn.getPackageName()) ? read(sbn) : null;
                if (c == null) continue;
                any = true;
                n++;
                sb.append("   ").append(c.call ? "Call" : hideNames ? "chat " + n : c.title.isEmpty() ? "(no name)" : c.title)
                        .append(c.group ? ", group, " : ", ").append(c.count).append(c.count == 1 ? " message" : " messages");
                if (!c.group && !c.call && s.isPerson(c.title)) sb.append(", ON YOUR LIST");
                sb.append('\n');
            }
            if (!any) sb.append("   No notifications showing\n");
            long left = Locks.left(ctx, Locks.MESSAGES + pkg);
            String wrote = personWrote(ctx, pkg);
            sb.append(wrote != null ? "   Opens any time: " + (hideNames ? "someone wrote" : wrote)
                    : left > 0 ? "   Shut for " + Rules.minutes(left) + " more min"
                    : "   Opens, up to " + Rules.MSG_OPENS + " times in 10 minutes").append("\n\n");
        }
        return sb.length() == 0 ? "No messaging apps found." : sb.toString().trim();
    }
}
