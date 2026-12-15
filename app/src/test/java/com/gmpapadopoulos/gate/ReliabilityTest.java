package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

/** The parts that decide things: grey-screen save and restore, Calm minutes, rule order, name matching. */
public class ReliabilityTest {

    // Grey screen

    @Test
    public void greyOnRemembersWhatWasThereBefore() {
        Gray.Result r = Gray.step(true, new Gray.State(false, 0, -1), 1, 12);
        assertTrue(r.next.ours);
        assertEquals(1, r.next.prevOn);
        assertEquals(12, r.next.prevMode);
        assertEquals(Integer.valueOf(0), r.setMode);
        assertNull(r.setEnabled);
    }

    @Test
    public void greyOffPutsBackTheOriginalSettings() {
        Gray.State before = new Gray.State(true, 1, 12);
        Gray.Result r = Gray.step(false, before, 1, 0);
        assertEquals(Integer.valueOf(12), r.setMode);
        assertEquals(Integer.valueOf(1), r.setEnabled);
        assertFalse(r.next.ours);
    }

    @Test
    public void greyOffSwitchesTheFilterOffWhenItWasOffBefore() {
        Gray.Result r = Gray.step(false, new Gray.State(true, 0, -1), 1, 0);
        assertNull(r.setMode);
        assertEquals(Integer.valueOf(0), r.setEnabled);
    }

    @Test
    public void greyOffDoesNothingWhenGateDidNotTurnItOn() {
        Gray.Result r = Gray.step(false, new Gray.State(false, 0, -1), 1, 0);
        assertNull(r.setMode);
        assertNull(r.setEnabled);
        assertFalse(r.next.ours);
    }

    @Test
    public void greyOnTwiceKeepsTheFirstMemory() {
        Gray.State first = Gray.step(true, new Gray.State(false, 0, -1), 1, 12).next;
        Gray.Result again = Gray.step(true, first, 1, 0);
        assertEquals(12, again.next.prevMode);
        assertNull(again.setMode);
        assertNull(again.setEnabled);
    }

    // Calm minutes

    @Test
    public void calmCountsElapsedTimeUpToTheCap() {
        assertEquals(10_000, Rules.calmDelta(1_000, 11_000, true, true));
        assertEquals(Rules.CALM_CAP_MS, Rules.calmDelta(0 + 1, 10_000_000, true, true));
    }

    @Test
    public void calmCountsNothingWithScreenOffAndNoAudio() {
        assertEquals(0, Rules.calmDelta(1_000, 11_000, false, true));
    }

    @Test
    public void calmCountsNothingBeforeSeven() {
        assertEquals(0, Rules.calmDelta(1_000, 11_000, true, false));
    }

    @Test
    public void calmIgnoresMissingMarkAndBackwardsClocks() {
        assertEquals(0, Rules.calmDelta(0, 11_000, true, true));
        assertEquals(0, Rules.calmDelta(20_000, 11_000, true, true));
    }

    // Which rule wins

    @Test
    public void nightBeatsEverythingForUnsafeApps() {
        assertEquals(Rules.NIGHT, Rules.pick(true, true, true, false, false));
    }

    @Test
    public void breakBeatsMorningRitual() {
        assertEquals(Rules.COOLDOWN, Rules.pick(false, true, true, false, false));
    }

    @Test
    public void morningAppliesWhenNothingElseDoes() {
        assertEquals(Rules.MORNING, Rules.pick(false, false, true, false, false));
    }

    @Test
    public void safeAppsAreNeverBlocked() {
        assertNull(Rules.pick(true, true, true, true, true));
        assertNull(Rules.pick(false, true, true, false, true));
    }

    @Test
    public void anAppSafeByDayCanStillBeBlockedAtNight() {
        assertEquals(Rules.NIGHT, Rules.pick(true, false, false, false, true));
    }

    // Notifications and names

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
