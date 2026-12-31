package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDateTime;

/** The rules that came with 0.17. */
public class HarderTest {

    @Test
    public void theMorningGoesStepByStep() {
        assertEquals(MorningActivity.START, MorningActivity.stepAt(true, false, false, false));
        assertEquals(MorningActivity.WAIT, MorningActivity.stepAt(true, false, true, false));
        assertEquals(MorningActivity.WRITE, MorningActivity.stepAt(true, true, true, false));
        assertEquals(MorningActivity.WRITE, MorningActivity.stepAt(true, true, false, false)); // an early start
        assertEquals(MorningActivity.SIT, MorningActivity.stepAt(true, true, true, true));
        assertEquals(MorningActivity.OPEN, MorningActivity.stepAt(false, false, false, false));
    }

    @Test
    public void theThirdBreakInAnHourIsTheLongOne() {
        long w = Rules.BREAKS_WINDOW_MS;
        String s = Rules.append(Rules.append("", 0, w), 20 * 60_000L, w);
        assertTrue(Rules.countIn(s, 20 * 60_000L, w) < Rules.BREAKS);
        assertEquals(Rules.BREAKS, Rules.countIn(Rules.append(s, 50 * 60_000L, w), 50 * 60_000L, w));
        assertEquals(2, Rules.countIn(Rules.append(s, 61 * 60_000L, w), 61 * 60_000L, w)); // the first is over an hour old
    }

    @Test
    public void linkedInIsAFeed() {
        assertEquals(Integer.valueOf(Config.WAIT), Config.DEFAULT_MODES.get("com.linkedin.android"));
        assertTrue(Config.hasSite(Config.DEFAULT_SITES, "linkedin.com"));
        assertTrue(Config.hasSite("vinted\nhttps://www.LinkedIn.com/feed/", "linkedin.com"));
        assertFalse(Config.hasSite("vinted\nlinkedin", "linkedin.com"));
    }

    @Test
    public void errandsGoPastTheFeed() {
        assertNotNull(Config.direct("linkedin.com", "org.mozilla.firefox", Config.DIRECT_POST));
        assertNotNull(Config.direct("instagram.com", "org.mozilla.firefox", Config.DIRECT_MESSAGES));
        assertNotNull(Config.direct(null, "com.linkedin.android", Config.DIRECT_MESSAGES));
        assertNull(Config.direct(null, "com.instagram.android", Config.DIRECT_MESSAGES)); // its app may not know the link
        assertNull(Config.direct(null, "com.linkedin.android", Config.DIRECT_POST)); // a shared picture may wait there
        assertNull(Config.direct("vinted", "org.mozilla.firefox", Config.DIRECT_SEARCH));
        assertTrue(GateActivity.onErrand("Post something"));
        assertFalse(GateActivity.onErrand("Not sure"));
        assertFalse(GateActivity.onErrand(null));
    }

    @Test
    public void feedNotificationsComeThreeTimesADay() {
        assertEquals(0, Batch.waitFrom(LocalDateTime.of(2027, 1, 4, 9, 0, 5)));
        assertEquals(0, Batch.waitFrom(LocalDateTime.of(2027, 1, 4, 13, 9, 59)));
        assertEquals((3 * 3600 + 5) * 1000L, Batch.waitFrom(LocalDateTime.of(2027, 1, 4, 10, 0)));
        assertEquals((10 * 3600 + 5) * 1000L, Batch.waitFrom(LocalDateTime.of(2027, 1, 4, 23, 0)));
        // Whenever one comes in, it is let through at the end of its wait
        for (int m = 0; m < 24 * 60; m++) {
            LocalDateTime t = LocalDateTime.of(2027, 1, 4, m / 60, m % 60, 17);
            assertEquals(0, Batch.waitFrom(t.plusNanos(Batch.waitFrom(t) * 1_000_000)));
        }
    }

    @Test
    public void aFeedGetsHeavierButNeverStops() {
        assertEquals(0, Drag.after(0));
        assertEquals(0, Drag.after(3 * 60_000 - 1));
        assertEquals(400, Drag.after(3 * 60_000));
        assertEquals(800, Drag.after(5 * 60_000));
        assertEquals(1_500, Drag.after(20 * 60_000));
    }

    @Test
    public void stepsCountFromTheBeginningOfTheBreak() {
        assertEquals(700, Steps.since(12_300, 13_000));
        assertEquals(0, Steps.since(12_300, 20)); // the phone was restarted
    }
}
