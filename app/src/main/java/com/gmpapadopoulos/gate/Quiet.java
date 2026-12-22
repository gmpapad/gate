package com.gmpapadopoulos.gate;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * Night and focus quiet. Do Not Disturb, but calls and messages from starred contacts, priority
 * conversations (WhatsApp chats you mark as priority) and anyone calling twice still ring.
 * Gate remembers the Do Not Disturb settings from before and puts them back afterwards.
 */
final class Quiet {

    static boolean allowed(Context c) {
        try {
            return c.getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean wanted(Context c) {
        return !Rules.emergencyActive(c) && (Rules.nightQuietAt(Rules.minuteOfDay()) || Rules.focusLeft(c) > 0);
    }

    static void apply(Context c, boolean want) {
        if (!allowed(c)) return;
        SharedPreferences st = Rules.st(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        boolean ours = st.getBoolean("quietByGate", false);
        try {
            if (want) {
                if (!ours) {
                    NotificationManager.Policy p = nm.getNotificationPolicy();
                    st.edit().putBoolean("quietByGate", true)
                            .putInt("qPrevFilter", nm.getCurrentInterruptionFilter())
                            .putInt("qPrevCat", p.priorityCategories)
                            .putInt("qPrevCall", p.priorityCallSenders)
                            .putInt("qPrevMsg", p.priorityMessageSenders)
                            .putInt("qPrevVis", p.suppressedVisualEffects)
                            .putInt("qPrevConv", p.priorityConversationSenders).apply();
                    nm.setNotificationPolicy(new NotificationManager.Policy(
                            NotificationManager.Policy.PRIORITY_CATEGORY_CALLS
                                    | NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES
                                    | NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS
                                    | NotificationManager.Policy.PRIORITY_CATEGORY_CONVERSATIONS
                                    | NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS,
                            NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
                            NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
                            p.suppressedVisualEffects,
                            NotificationManager.Policy.CONVERSATION_SENDERS_IMPORTANT));
                    Diag.log(c, "Quiet on");
                }
                if (nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                }
            } else if (android.os.Build.VERSION.SDK_INT >= 35) {
                // From Android 15 an app only controls its own Do Not Disturb rule, never yours. So
                // "all" just ends Gate's rule. Restoring an old filter here could keep it on forever.
                if (ours || !st.getBoolean("quietReset14", false)) {
                    nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
                    st.edit().putBoolean("quietByGate", false).putBoolean("quietReset14", true).apply();
                    if (ours) Diag.log(c, "Quiet off");
                }
            } else if (ours) {
                nm.setNotificationPolicy(new NotificationManager.Policy(st.getInt("qPrevCat", 0),
                        st.getInt("qPrevCall", 0), st.getInt("qPrevMsg", 0), st.getInt("qPrevVis", 0),
                        st.getInt("qPrevConv", NotificationManager.Policy.CONVERSATION_SENDERS_NONE)));
                nm.setInterruptionFilter(st.getInt("qPrevFilter", NotificationManager.INTERRUPTION_FILTER_ALL));
                st.edit().putBoolean("quietByGate", false).apply();
                Diag.log(c, "Quiet off, previous settings restored");
            }
        } catch (Throwable t) {
            Diag.e(c, "quiet", t);
        }
    }

    private Quiet() {}
}
