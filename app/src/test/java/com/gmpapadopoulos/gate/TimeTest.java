package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Hours of the day, and a clock that can't be talked into another time. */
public class TimeTest {

    private static int at(int h, int m) {
        return h * 60 + m;
    }

    @Test
    public void nightLockRunsFrom0300To0700() {
        assertFalse(Rules.nightAt(at(2, 59)));
        assertTrue(Rules.nightAt(at(3, 0)));
        assertTrue(Rules.nightAt(at(6, 59)));
        assertFalse(Rules.nightAt(at(7, 0)));
    }

    @Test
    public void greyAndShutFeedsRunFrom2300To0830() {
        assertFalse(Rules.lateAt(at(22, 59)));
        assertTrue(Rules.lateAt(at(23, 0)));
        assertTrue(Rules.lateAt(at(0, 0)));
        assertTrue(Rules.lateAt(at(8, 29)));
        assertFalse(Rules.lateAt(at(8, 30)));
    }

    @Test
    public void quietRunsFrom2300To0700() {
        assertFalse(Rules.quietAt(at(22, 59)));
        assertTrue(Rules.quietAt(at(23, 0)));
        assertTrue(Rules.quietAt(at(6, 59)));
        assertFalse(Rules.quietAt(at(7, 0)));
    }

    @Test
    public void theNextWakeUpIsTheNextBoundary() {
        assertEquals(60, RepairReceiver.minutesToNext(at(6, 0)));
        assertEquals(90, RepairReceiver.minutesToNext(at(7, 0)));
        assertEquals(1, RepairReceiver.minutesToNext(at(22, 59)));
        assertEquals(8 * 60, RepairReceiver.minutesToNext(at(23, 0)));
    }

    @Test
    public void anAutomaticClockIsBelieved() {
        assertEquals(5_000, Clock.pick(true, 5_000, 100, true, 1_000_000, 0));
    }

    @Test
    public void aClockSetByHandIsIgnoredForADay() {
        long offset = 1_000_000;
        assertEquals(offset + 700, Clock.pick(false, 99_999_999, 700, true, offset, 600));
        assertEquals(99_999_999, Clock.pick(false, 99_999_999, 700, true, offset, 25 * 3600_000L));
    }

    @Test
    public void withNothingToCompareTheClockIsBelieved() {
        assertEquals(5_000, Clock.pick(false, 5_000, 100, false, 1_000_000, 0)); // after a restart
        assertEquals(5_000, Clock.pick(false, 5_000, 100, true, 0, 0)); // never saw an automatic time
    }

    @Test
    public void minutesRoundUp() {
        assertEquals(0, Rules.minutes(0));
        assertEquals(1, Rules.minutes(1));
        assertEquals(1, Rules.minutes(60_000));
        assertEquals(2, Rules.minutes(60_001));
    }
}
