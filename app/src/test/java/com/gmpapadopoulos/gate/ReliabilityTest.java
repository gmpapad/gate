package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

/** Reading notifications and matching names. */
public class ReliabilityTest {

    @Test
    public void messageCountsAreReadInEnglishAndGreek() {
        assertEquals(3, NotifWatcher.parse("3 new messages"));
        assertEquals(12, NotifWatcher.parse("12 messages from 2 chats"));
        assertEquals(5, NotifWatcher.parse("5 μηνύματα"));
        assertEquals(0, NotifWatcher.parse("hello there"));
        assertEquals(0, NotifWatcher.parse(null));
    }

    @Test
    public void chatTitleLosesItsCounter() {
        assertEquals("Maria", NotifWatcher.cleanTitle("Maria (3 messages)"));
        assertEquals("Maria Lopez", NotifWatcher.cleanTitle("Maria Lopez"));
        assertEquals("", NotifWatcher.cleanTitle(null));
    }

    private static Config.Snapshot people(String... names) {
        Config.Snapshot s = new Config.Snapshot();
        s.people = Arrays.asList(names);
        return s;
    }

    @Test
    public void peopleMatchWholeFirstNamesWithoutAccents() {
        Config.Snapshot s = people("maria", "mom");
        assertTrue(s.isPerson("María"));
        assertTrue(s.isPerson("Maria Lopez"));
        assertTrue(s.isPerson("MOM"));
    }

    @Test
    public void peopleDoNotMatchLongerNamesOrStrangers() {
        Config.Snapshot s = people("maria", "mom");
        assertFalse(s.isPerson("Mariana"));
        assertFalse(s.isPerson("Tom"));
        assertFalse(s.isPerson(""));
        assertFalse(people().isPerson("Maria"));
    }

    @Test
    public void osEventWithoutTasksStillWorks() {
        OsDay d = OsDay.fromEvent("[os] Write", null);
        assertNotNull(d);
        assertEquals("Write", d.outcome);
        assertTrue(d.tasks.isEmpty());
    }
}
