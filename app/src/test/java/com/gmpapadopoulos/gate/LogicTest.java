package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The decisions that don't need a phone: word counting, time windows, site and name cleanup. */
public class LogicTest {

    @Test
    public void wordsCountOnlyWordsOfThreeLettersOrMore() {
        assertEquals(3, Rules.words("I am here and it is fine"));
        assertEquals(0, Rules.words(""));
        assertEquals(0, Rules.words(null));
    }

    @Test
    public void sameWordCountsAtMostThreeTimes() {
        assertEquals(3, Rules.words("again again again again again again"));
        assertEquals(4, Rules.words("again again again again again today"));
    }

    @Test
    public void greyScreenRunsFrom2300To0830() {
        assertFalse(Rules.grayAt(22 * 60 + 59));
        assertTrue(Rules.grayAt(23 * 60));
        assertTrue(Rules.grayAt(3 * 60));
        assertTrue(Rules.grayAt(8 * 60 + 29));
        assertFalse(Rules.grayAt(8 * 60 + 30));
        assertFalse(Rules.grayAt(12 * 60));
    }

    @Test
    public void nightLockRunsFrom03To07() {
        assertFalse(Rules.nightAt(2));
        assertTrue(Rules.nightAt(3));
        assertTrue(Rules.nightAt(6));
        assertFalse(Rules.nightAt(7));
    }

    @Test
    public void siteNamesAreCleanedUp() {
        assertEquals("instagram.com", Config.cleanSite("https://www.instagram.com/reels/abc?x=1"));
        assertEquals("youtube.com", Config.cleanSite("m.youtube.com/watch"));
        assertEquals("vinted", Config.cleanSite("  Vinted "));
    }

    @Test
    public void namesMatchWithoutAccentsOrCase() {
        assertEquals(Config.norm("María"), Config.norm("maria"));
        assertEquals("maria lopez", Config.norm("  Maria   Lopez!! "));
    }

    @Test
    public void michalisOsEventIsReadFromCalendarText() {
        OsDay d = OsDay.fromEvent("[OS] Finish the thesis outline",
                "1. Email supervisor\n- Book Lyon train\nFirst: open the draft\nThird task\nFourth task");
        assertNotNull(d);
        assertEquals("Finish the thesis outline", d.outcome);
        assertEquals("open the draft", d.first);
        assertEquals(3, d.tasks.size());
        assertEquals("Email supervisor", d.tasks.get(0));
        assertEquals("Book Lyon train", d.tasks.get(1));
    }

    @Test
    public void otherCalendarEventsAreIgnored() {
        assertNull(OsDay.fromEvent("Dentist", "bring card"));
        assertNull(OsDay.fromEvent(null, null));
    }
}
