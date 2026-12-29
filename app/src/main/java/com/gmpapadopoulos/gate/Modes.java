package com.gmpapadopoulos.gate;

import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.net.Uri;
import android.service.notification.Condition;
import android.service.notification.ZenDeviceEffects;
import android.service.notification.ZenPolicy;

/**
 * The two Android Modes that belong to Gate. "Gate grey" takes the colour away and silences
 * nothing. "Gate quiet" silences notifications but lets every call ring. They need Do Not Disturb
 * access and nothing else. Your own modes and Do Not Disturb settings are never touched.
 */
enum Modes {
    GREY("Gate grey", "greyModeId", "23:00 to 08:30"),
    QUIET("Gate quiet", "quietModeId", "23:00 to 07:00 and during study focus");

    final String title;
    private final String pref;
    private final String when;

    Modes(String title, String pref, String when) {
        this.title = title;
        this.pref = pref;
        this.when = when;
    }

    static boolean allowed(Context c) {
        try {
            return c.getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Puts both modes in the state the rules ask for. Safe to call as often as you like. */
    static void apply(Context c) {
        if (!allowed(c)) return;
        GREY.set(c, Rules.greyWanted(c));
        QUIET.set(c, Rules.quietWanted(c));
    }

    /** Removes modes of Gate's that it lost track of. Otherwise one could keep the screen grey for good. */
    static void tidy(Context c) {
        if (!allowed(c)) return;
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            for (String id : nm.getAutomaticZenRules().keySet()) { // only Gate's own are listed
                boolean known = false;
                for (Modes m : values()) known |= id.equals(Rules.st(c).getString(m.pref, null));
                if (known) continue;
                nm.removeAutomaticZenRule(id);
                Diag.log(c, "Removed a leftover mode");
            }
        } catch (Throwable t) {
            Diag.e(c, "tidy modes", t);
        }
    }

    /** Another mode of the phone, like Bedtime, can be stricter than Gate's, and the strictest wins. */
    static boolean allCallsRing(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        int filter = nm.getCurrentInterruptionFilter();
        if (filter == NotificationManager.INTERRUPTION_FILTER_ALL) return true;
        if (filter != NotificationManager.INTERRUPTION_FILTER_PRIORITY) return false;
        NotificationManager.Policy p = nm.getConsolidatedNotificationPolicy();
        return (p.priorityCategories & NotificationManager.Policy.PRIORITY_CATEGORY_CALLS) != 0
                && p.priorityCallSenders == NotificationManager.Policy.PRIORITY_SENDERS_ANY;
    }

    boolean on(Context c) {
        String id = Rules.st(c).getString(pref, null);
        try {
            return id != null && c.getSystemService(NotificationManager.class)
                    .getAutomaticZenRuleState(id) == Condition.STATE_TRUE;
        } catch (Throwable t) {
            return false;
        }
    }

    void set(Context c, boolean want) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            String id = Rules.st(c).getString(pref, null);
            AutomaticZenRule rule = id == null ? null : nm.getAutomaticZenRule(id);
            if (rule != null && want && !intact(rule)) {
                // Switched off or emptied in Settings. An app can't undo that, so make a new one.
                nm.removeAutomaticZenRule(id);
                Diag.log(c, title + " was changed in Settings, making a new one");
                rule = null;
            }
            if (rule == null) {
                if (!want) return;
                id = create(c, nm);
                rule = nm.getAutomaticZenRule(id);
            }
            if (on(c) == want) return;
            nm.setAutomaticZenRuleState(id, new Condition(rule.getConditionId(), want ? when : "Off",
                    want ? Condition.STATE_TRUE : Condition.STATE_FALSE,
                    // "The user asked" also overrides a mode that was just switched off by hand.
                    Condition.SOURCE_USER_ACTION));
            Diag.log(c, title + (want ? " on" : " off") + (on(c) == want ? "" : ", but Android didn't follow"));
        } catch (Throwable t) {
            Diag.e(c, title, t);
        }
    }

    private boolean intact(AutomaticZenRule r) {
        if (!r.isEnabled()) return false;
        if (this == GREY) {
            return r.getDeviceEffects() != null && r.getDeviceEffects().shouldDisplayGrayscale();
        }
        return true;
    }

    private String create(Context c, NotificationManager nm) {
        // A new address each time, otherwise Android brings back the version that was switched off.
        Uri condition = Uri.parse("condition://" + c.getPackageName() + "/" + name() + "/" + System.currentTimeMillis());
        AutomaticZenRule.Builder b = new AutomaticZenRule.Builder(title, condition)
                .setConfigurationActivity(new ComponentName(c, MainActivity.class))
                .setTriggerDescription(when);
        if (this == GREY) {
            b.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    .setDeviceEffects(new ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build());
        } else {
            b.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    .setZenPolicy(new ZenPolicy.Builder()
                            .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
                            .allowRepeatCallers(true)
                            .allowMessages(ZenPolicy.PEOPLE_TYPE_STARRED)
                            .allowConversations(ZenPolicy.CONVERSATION_SENDERS_IMPORTANT)
                            .allowAlarms(true)
                            .allowMedia(true)
                            .allowReminders(true)
                            .allowEvents(true)
                            .allowSystem(false)
                            .build());
        }
        String id = nm.addAutomaticZenRule(b.build());
        Rules.st(c).edit().putString(pref, id).apply();
        Diag.log(c, title + " created");
        return id;
    }
}
