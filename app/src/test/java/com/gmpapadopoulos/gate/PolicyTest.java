package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.function.Consumer;

/** The rulebook: what is allowed when, and which rule wins. */
public class PolicyTest {

    private static Policy.Act decide(int mode, Consumer<Policy.In> with) {
        Policy.In i = new Policy.In();
        i.mode = mode;
        with.accept(i);
        return Policy.decide(i);
    }

    private static void everyRule(Policy.In i) {
        i.night = i.onBreak = i.morning = i.focus = i.messagesShut = i.feedShut = true;
    }

    @Test
    public void nothingActiveMeansOnlyFeedsAsk() {
        assertEquals(Policy.Act.ALLOW, decide(Config.OFF, i -> { }));
        assertEquals(Policy.Act.ALLOW, decide(Config.PEOPLE, i -> { }));
        assertEquals(Policy.Act.ASK, decide(Config.WAIT, i -> { }));
        assertEquals(Policy.Act.ALLOW, decide(Config.WAIT, i -> i.openNow = true));
    }

    @Test
    public void aCallIsNeverCovered() {
        for (int mode : new int[]{Config.OFF, Config.PEOPLE, Config.ALWAYS}) {
            assertEquals(Policy.Act.ALLOW, decide(mode, i -> {
                everyRule(i);
                i.inCall = true;
            }));
        }
    }

    @Test
    public void aCallNotificationDoesNotOpenAFeed() {
        assertEquals(Policy.Act.FEED_SHUT, decide(Config.WAIT, i -> {
            i.feedShut = true;
            i.inCall = true;
        }));
    }

    @Test
    public void partsOfAndroidAreNeverCovered() {
        for (int mode = Config.OFF; mode <= Config.ALWAYS; mode++) {
            assertEquals(Policy.Act.ALLOW, decide(mode, i -> {
                everyRule(i);
                i.system = true;
            }));
        }
    }

    @Test
    public void nightThenBreakThenMorning() {
        assertEquals(Policy.Act.NIGHT, decide(Config.OFF, PolicyTest::everyRule));
        assertEquals(Policy.Act.BREAK, decide(Config.OFF, i -> i.onBreak = i.morning = true));
        assertEquals(Policy.Act.MORNING, decide(Config.OFF, i -> i.morning = true));
    }

    @Test
    public void basicsStayOpenAllDayAndAppsSafeByDayCloseAtNight() {
        assertEquals(Policy.Act.ALLOW, decide(Config.OFF, i -> {
            i.night = i.onBreak = i.morning = true;
            i.nightSafe = i.daySafe = true;
        }));
        assertEquals(Policy.Act.NIGHT, decide(Config.OFF, i -> i.night = i.daySafe = true));
        assertEquals(Policy.Act.ALLOW, decide(Config.OFF, i -> i.onBreak = i.daySafe = true));
    }

    @Test
    public void someoneOnTheListGetsThroughFocusAndAShutApp() {
        assertEquals(Policy.Act.MESSAGES_FOCUS, decide(Config.PEOPLE, i -> i.focus = true));
        assertEquals(Policy.Act.MESSAGES_SHUT, decide(Config.PEOPLE, i -> i.messagesShut = true));
        assertEquals(Policy.Act.ALLOW, decide(Config.PEOPLE, i -> i.focus = i.messagesShut = i.personWrote = true));
        assertEquals(Policy.Act.ALLOW, decide(Config.PEOPLE, i -> i.focus = i.messagesShut = i.travel = true));
    }

    @Test
    public void someoneOnTheListAlsoGetsThroughABreakAndTheMorningButNotTheNight() {
        assertEquals(Policy.Act.ALLOW, decide(Config.PEOPLE, i -> i.onBreak = i.morning = i.personWrote = true));
        assertEquals(Policy.Act.NIGHT, decide(Config.PEOPLE, i -> i.night = i.personWrote = true));
        assertEquals(Policy.Act.BREAK, decide(Config.PEOPLE, i -> i.onBreak = true));
    }

    @Test
    public void withoutNotificationAccessFocusDoesNotCutYouOff() {
        assertEquals(Policy.Act.ALLOW, decide(Config.PEOPLE, i -> {
            i.focus = true;
            i.canSeeMessages = false;
        }));
    }

    @Test
    public void theEmergencyExitOpensEverythingButFeeds() {
        assertEquals(Policy.Act.ALLOW, decide(Config.OFF, i -> {
            everyRule(i);
            i.emergency = true;
        }));
        assertEquals(Policy.Act.ALLOW, decide(Config.PEOPLE, i -> {
            everyRule(i);
            i.emergency = true;
        }));
        assertEquals(Policy.Act.FEED_SHUT, decide(Config.WAIT, i -> i.emergency = i.feedShut = true));
        assertEquals(Policy.Act.ASK, decide(Config.WAIT, i -> i.emergency = true));
    }

    @Test
    public void shutBeatsATimeAlreadyOpened() {
        assertEquals(Policy.Act.FEED_SHUT, decide(Config.WAIT, i -> i.openNow = i.feedShut = true));
    }

    @Test
    public void feedsAreShutForTheRightReason() {
        long min = 60_000;
        assertNull(Rules.feedShut(0, false, 30 * min, 60, 0));
        assertTrue(Rules.feedShut(24 * min + 1, false, 30 * min, 60, 0).contains("25 min"));
        assertTrue(Rules.feedShut(0, true, 30 * min, 60, 0).contains("23:00"));
        assertTrue(Rules.feedShut(0, false, 0, 60, 0).contains("60 minutes"));
        assertTrue(Rules.feedShut(0, false, 0, 0, 0).contains("switched off"));
        assertNotNull(Rules.feedShut(0, false, 30 * min, 60, 5 * min));
        assertNotEquals(Rules.feedShut(0, true, 0, 60, 0), Rules.feedShut(0, false, 0, 60, 0));
    }
}
