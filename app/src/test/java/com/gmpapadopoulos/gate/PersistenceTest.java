package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Timed stretches that survive restarts and clock changes, and what counts as a new message. */
public class PersistenceTest {

    private static final long DUR = 180_000;

    @Test
    public void sameBootCountsDownOnTheMonotonicClock() {
        assertEquals(120_000, Timed.remaining(true, 1_000, DUR, 61_000, 0, 0));
    }

    @Test
    public void changingTheWallClockChangesNothingInTheSameBoot() {
        long wallEndLong = Long.MAX_VALUE / 2; // clock moved a year back
        assertEquals(120_000, Timed.remaining(true, 1_000, DUR, 61_000, wallEndLong, 0));
        assertEquals(120_000, Timed.remaining(true, 1_000, DUR, 61_000, 0, wallEndLong));
    }

    @Test
    public void runsOutAndStaysOut() {
        assertEquals(0, Timed.remaining(true, 0, DUR, DUR, 0, 0));
        assertEquals(0, Timed.remaining(true, 0, DUR, DUR * 10, 0, 0));
    }

    @Test
    public void aMonotonicClockGoingBackwardsEndsTheStretch() {
        assertEquals(0, Timed.remaining(true, 100_000, DUR, 50_000, 0, 0));
    }

    @Test
    public void afterARebootTheWallClockDecidesAndNeverExceedsTheOriginal() {
        assertEquals(60_000, Timed.remaining(false, 0, DUR, 5_000, 1_060_000, 1_000_000));
        assertEquals(DUR, Timed.remaining(false, 0, DUR, 5_000, 99_000_000, 1_000_000));
        assertEquals(0, Timed.remaining(false, 0, DUR, 5_000, 900_000, 1_000_000));
    }

    @Test
    public void noSavedStretchMeansNothingLeft() {
        assertEquals(0, Timed.remaining(false, 0, DUR, 5_000, 0, 1_000_000));
        assertEquals(0, Timed.remaining(true, 0, 0, 5_000, 0, 0));
    }

    @Test
    public void aNotificationIsNewsOnlyWhenTheChatGrew() {
        assertTrue(NotifWatcher.isNews(1, null));
        assertTrue(NotifWatcher.isNews(4, 3));
        assertFalse(NotifWatcher.isNews(3, 3)); // the same notification posted again
        assertFalse(NotifWatcher.isNews(2, 5));
    }
}
