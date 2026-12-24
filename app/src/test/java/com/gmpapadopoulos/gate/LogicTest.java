package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** The decisions that don't need a phone: word counting, site and name cleanup, calendar events. */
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
    public void siteNamesAreCleanedUp() {
        assertEquals("instagram.com", Config.cleanSite("https://www.instagram.com/reels/abc?x=1"));
        assertEquals("youtube.com", Config.cleanSite("m.youtube.com/watch"));
        assertEquals("vinted", Config.cleanSite("  Vinted "));
    }

    @Test
    public void aSiteOnTheListCoversItsSubdomainsButNotItsLookalikes() {
        Config.Snapshot s = new Config.Snapshot();
        s.sites = java.util.Arrays.asList("instagram.com", "x.com", "vinted");
        assertEquals("instagram.com", s.matchSite("https://www.instagram.com/reels/"));
        assertEquals("instagram.com", s.matchSite("help.instagram.com"));
        assertEquals("vinted", s.matchSite("www.vinted.fr/items"));
        assertNull(s.matchSite("netflix.com"));
        assertNull(s.matchSite("notinstagram.com"));
        assertNull(s.matchSite(""));
    }

    @Test
    public void phoneNumbersKeepTheirCountryCode() {
        assertEquals("+306912345678", Config.phone(" +30 691 234 5678"));
        assertEquals("+32470123456", Config.phone("0032 470 12 34 56"));
        assertEquals("0470123456", Config.phone("0470/12.34.56"));
        assertEquals("", Config.phone("no number"));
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
