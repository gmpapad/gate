package com.gmpapadopoulos.gate;

import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sees which chats have unread messages, so the gate can tell whether someone who matters wrote.
 * It reads chat names and message counts. It doesn't store message text anywhere.
 */
public class NotifWatcher extends NotificationListenerService {

    static volatile NotifWatcher instance;

    /** Package -> time a counting notification (your person, a piled-up chat, a call) was tapped. */
    private static final Map<String, Long> tappedCounting = new ConcurrentHashMap<>();

    private static final Pattern COUNT = Pattern.compile(
            "(\\d+)\\s+(?:new\\s+|νέα\\s+)?(?:messages|μηνύματα)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    static final class Decision {
        final boolean allow;
        final String headline;
        final String detail;

        private Decision(boolean allow, String headline, String detail) {
            this.allow = allow;
            this.headline = headline;
            this.detail = detail;
        }

        static Decision allow(String why) { return new Decision(true, why, ""); }

        static Decision deny(String headline, String detail) { return new Decision(false, headline, detail); }

        static Decision unknown() {
            return new Decision(false, "Gate can't see your notifications.",
                    "Notification access is off, so it can't tell who wrote. Turn it on in the Gate app.");
        }
    }

    static final class Conv {
        String title = "";
        boolean group;
        boolean call;
        int count = 1;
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

    /** A message earns a visit only if its chat now holds more messages than last time we looked. */
    static boolean earns(int count, int seenBefore) {
        return count > seenBefore;
    }

    private static String seenKey(String pkg, String title) {
        return "seen_" + pkg + "|" + title.toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        Diag.log(this, "Notification reader connected");
        Keeper.watch(this);
        RepairReceiver.arm(this);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || !Config.MESSAGING.contains(sbn.getPackageName())) return;
            Conv c = read(sbn);
            if (c == null) return;
            Config.Snapshot s = Config.get(this);
            String why = null;
            if (c.call) why = "Someone is calling";
            else if (!c.group && s.isPerson(c.title)) why = c.title + " wrote to you";
            else if (c.count >= s.threshold) why = (c.title.isEmpty() ? "A chat" : c.title) + " has " + c.count + " new messages";
            android.content.SharedPreferences st = Rules.st(this);
            String key = seenKey(sbn.getPackageName(), c.title);
            int before = st.getInt(key, 0);
            st.edit().putInt(key, Math.max(before, c.count)).apply();
            if (why == null || (!c.call && !earns(c.count, before))) return;
            long t = sbn.getPostTime();
            long old = st.getLong("earnAt_" + sbn.getPackageName(), 0);
            if (t > old) {
                st.edit().putLong("earnAt_" + sbn.getPackageName(), t)
                        .putString("earnWhy_" + sbn.getPackageName(), why).apply();
            }
        } catch (Throwable t) {
            Diag.e(this, "note a new message", t);
        }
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
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        if (sbn == null) return;
        Conv c = read(sbn);
        if (c == null) return;
        // The chat was cleared or opened: its next message counts as new again.
        Rules.st(this).edit().remove(seenKey(sbn.getPackageName(), c.title)).apply();
        if (reason != REASON_CLICK) return;
        Config.Snapshot s = Config.get(this);
        if (c.call || (!c.group && s.isPerson(c.title)) || c.count >= s.threshold) {
            tappedCounting.put(sbn.getPackageName(), System.currentTimeMillis());
        }
    }

    static Conv read(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null) return null;
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return null;
        Conv c = new Conv();
        c.call = Notification.CATEGORY_CALL.equals(n.category);
        if (!c.call && (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0) {
            return null;
        }
        Bundle e = n.extras != null ? n.extras : new Bundle();
        CharSequence conv = e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        CharSequence title = e.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence chosen = conv != null ? conv : title;
        c.title = chosen == null ? "" : chosen.toString();
        c.group = e.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);

        Parcelable[] msgs = e.getParcelableArray(Notification.EXTRA_MESSAGES);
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

    /** Should this messaging app open right now? */
    static Decision evaluate(Context ctx, String pkg) {
        return evaluate(ctx, pkg, true);
    }

    /** consume = false lets the Health screen ask without using up a "you tapped it" pass. */
    static Decision evaluate(Context ctx, String pkg, boolean consume) {
        NotifWatcher w = instance;
        if (w == null) return Decision.unknown();

        Long tapped = consume ? tappedCounting.remove(pkg) : tappedCounting.get(pkg);
        if (tapped != null && System.currentTimeMillis() - tapped < 20_000) {
            return Decision.allow("You tapped a message that counts");
        }

        StatusBarNotification[] all;
        try {
            all = w.getActiveNotifications();
        } catch (Throwable t) {
            Diag.e(ctx, "read notifications", t);
            return Decision.unknown();
        }
        if (all == null) return Decision.unknown();

        Config.Snapshot s = Config.get(ctx);
        long spent = Rules.visitEndedAt(ctx, pkg);
        long earnedAt = Rules.st(ctx).getLong("earnAt_" + pkg, 0);
        if (earnedAt > spent && System.currentTimeMillis() - earnedAt < 12 * 3600_000L) {
            return Decision.allow(Rules.st(ctx).getString("earnWhy_" + pkg, "Someone wrote to you"));
        }
        Map<String, Integer> perChat = new LinkedHashMap<>();
        String person = null;
        for (StatusBarNotification sbn : all) {
            if (!pkg.equals(sbn.getPackageName())) continue;
            if (sbn.getPostTime() <= spent) continue; // already used up by an earlier visit
            Conv c = read(sbn);
            if (c == null) continue;
            if (c.call) return Decision.allow("Someone is calling");
            String key = c.title.isEmpty() ? "a chat" : c.title;
            perChat.merge(key, c.count, Integer::sum);
            if (person == null && !c.group && s.isPerson(c.title)) person = c.title;
        }
        if (person != null) return Decision.allow(person + " wrote to you");

        int total = 0;
        for (Map.Entry<String, Integer> en : perChat.entrySet()) {
            total += en.getValue();
            if (en.getValue() >= s.threshold) {
                return Decision.allow(en.getKey() + " has " + en.getValue() + " new messages");
            }
        }

        int chats = perChat.size();
        String detail;
        if (total == 0) {
            detail = "No new messages at all.";
        } else {
            detail = total + (total == 1 ? " new message in " : " new messages in ") + chats
                    + (chats == 1 ? " chat" : " chats")
                    + ". None from your people, and nothing has piled up.";
        }
        if (s.people.isEmpty()) {
            detail += "\n\nYour list of people is still empty, so for now only calls and piled-up chats open it.";
        }
        return Decision.deny("Nothing from your people.", detail);
    }

    /** For the Health screen: what Gate sees in each messaging app, and what it would do. */
    static String describe(Context ctx) {
        return describe(ctx, false);
    }

    /** redact = true replaces chat names with "chat 1", "chat 2" so the report is safe to share. */
    static String describe(Context ctx, boolean redact) {
        int n = 0;
        NotifWatcher w = instance;
        if (w == null) return "Gate isn't connected to your notifications yet. Check notification access.";
        StatusBarNotification[] all;
        try {
            all = w.getActiveNotifications();
        } catch (Throwable t) {
            Diag.e(ctx, "read notifications", t);
            return "Couldn't read your notifications.";
        }
        Config.Snapshot s = Config.get(ctx);
        StringBuilder sb = new StringBuilder();
        for (String pkg : Config.MESSAGING) {
            if (!Ui.installed(ctx, pkg)) continue;
            StringBuilder part = new StringBuilder();
            if (all != null) {
                for (StatusBarNotification sbn : all) {
                    if (!pkg.equals(sbn.getPackageName())) continue;
                    Conv c = read(sbn);
                    if (c == null) continue;
                    n++;
                    String shown = c.call ? "Call" : c.title.isEmpty() ? "(no name)"
                            : redact ? "chat " + n : c.title;
                    part.append("   ").append(shown)
                            .append(", ").append(c.group ? "group" : "one person")
                            .append(", ").append(c.count).append(c.count == 1 ? " message" : " messages");
                    if (!c.group && !c.call && s.isPerson(c.title)) part.append(", ON YOUR LIST");
                    part.append('\n');
                }
            }
            if (part.length() == 0 && s.mode(pkg) != Config.PEOPLE) continue;
            Decision dec = evaluate(ctx, pkg, false);
            sb.append(Ui.label(ctx, pkg)).append('\n');
            sb.append(part.length() == 0 ? "   No notifications showing\n" : part.toString());
            if (s.mode(pkg) == Config.PEOPLE) {
                sb.append(dec.allow ? "   During study focus: it opens (" + (redact ? "someone wrote" : dec.headline) + ")\n"
                        : "   During study focus: it stays shut\n");
                long left = Rules.messagingLockLeft(ctx, pkg);
                sb.append(left > 0 ? "   Otherwise: shut for " + Rules.minutes(left) + " more min\n"
                        : "   Otherwise: opens, up to 3 times in 10 minutes\n");
            } else {
                sb.append("   Not set as a messaging app, so no limits\n");
            }
            sb.append('\n');
        }
        return sb.length() == 0 ? "No messaging apps found." : sb.toString().trim();
    }
}
