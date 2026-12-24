package com.gmpapadopoulos.gate;

/**
 * The one decision: may this app be on screen right now? Everything it depends on is passed in, it
 * changes nothing, and every rule sits here in order of precedence. So the whole rulebook can be
 * read in one place and tested without a phone.
 */
final class Policy {

    enum Act {
        ALLOW, NIGHT, BREAK, MORNING, MESSAGES_FOCUS, MESSAGES_SHUT, FEED_SHUT, ASK
    }

    static final class In {
        /** Gate itself, or an app without an icon: call screens, permission dialogs, payment sheets. */
        boolean system;
        boolean nightSafe;
        boolean daySafe;
        int mode = Config.OFF;
        /** Ringing or talking in this app: WhatsApp, Messenger, Meet, Zoom, Teams. */
        boolean inCall;
        boolean emergency;
        boolean night;
        boolean onBreak;
        boolean morning;
        boolean focus;
        boolean travel;
        /** Someone on the list has written since this app was last closed. */
        boolean personWrote;
        /** Gate can read notifications. Without that, focus can't tell who wrote, so it doesn't block. */
        boolean canSeeMessages = true;
        boolean messagesShut;
        boolean feedShut;
        /** Opened at the gate, and that time isn't over. */
        boolean openNow;
    }

    static Act decide(In i) {
        if (i.system) return Act.ALLOW;
        if (i.inCall && i.mode != Config.WAIT) return Act.ALLOW;
        if (!i.emergency) {
            if (i.night && !i.nightSafe) return Act.NIGHT;
            // Someone on the list wrote: that chat opens, also in a break and before the ritual.
            if (i.mode == Config.PEOPLE && i.personWrote) return Act.ALLOW;
            if (i.onBreak && !i.daySafe) return Act.BREAK;
            if (i.morning && !i.daySafe) return Act.MORNING;
        }
        if (i.mode == Config.PEOPLE) {
            if (i.emergency || i.travel || i.personWrote) return Act.ALLOW;
            if (i.focus && i.canSeeMessages) return Act.MESSAGES_FOCUS;
            return i.messagesShut ? Act.MESSAGES_SHUT : Act.ALLOW;
        }
        if (i.mode == Config.WAIT) {
            // No emergency needs a feed, so the emergency exit leaves these alone.
            if (i.feedShut) return Act.FEED_SHUT;
            return i.openNow ? Act.ALLOW : Act.ASK;
        }
        return Act.ALLOW;
    }

    private Policy() {}
}
