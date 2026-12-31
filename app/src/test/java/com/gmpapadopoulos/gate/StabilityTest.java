package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Counting openings, break timing, journal counting and one-entry-per-day saving. */
public class StabilityTest {

    private static final long W = Rules.LOOP_WINDOW_MS;

    private static int launches(long... times) {
        String s = "";
        int n = 0;
        for (long t : times) {
            s = Rules.append(s, t, W);
            n = Rules.countIn(s, t, W);
        }
        return n;
    }

    @Test
    public void sixLaunchesInThreeMinutesReachTheLimit() {
        assertEquals(Rules.LOOP_LAUNCHES, launches(0, 10_000, 20_000, 30_000, 40_000, 50_000));
    }

    @Test
    public void fiveLaunchesDoNot() {
        assertTrue(launches(0, 10_000, 20_000, 30_000, 40_000) < Rules.LOOP_LAUNCHES);
    }

    @Test
    public void launchesSpreadOverMoreThanThreeMinutesDoNot() {
        assertEquals(3, launches(0, 60_000, 120_000, 179_999 + 60_000, 179_999 + 120_000));
    }

    @Test
    public void savedHistoryKeepsCountingAfterARestart() {
        String saved = Rules.append(Rules.append(Rules.append("", 0, W), 10_000, W), 20_000, W);
        // the service restarts here; the saved string is read back unchanged
        String after = Rules.append(Rules.append(saved, 30_000, W), 40_000, W);
        assertEquals(5, Rules.countIn(after, 40_000, W));
    }

    @Test
    public void historyFromAnEarlierBootOrJunkIsIgnored() {
        assertEquals(1, Rules.countIn(Rules.append("abc,999999999", 5_000, W), 5_000, W));
    }

    @Test
    public void threeMessageOpeningsInTenMinutesAreFineTheFourthIsNot() {
        long w = Rules.MSG_WINDOW_MS;
        String s = Rules.append(Rules.append(Rules.append("", 0, w), 60_000, w), 200_000, w);
        assertEquals(Rules.MSG_OPENS, Rules.countIn(s, 200_000, w));
        assertEquals(Rules.MSG_OPENS + 1, Rules.countIn(Rules.append(s, 500_000, w), 500_000, w));
        assertEquals(2, Rules.countIn(Rules.append(s, 700_000, w), 700_000, w)); // the first two are old by now
    }

    @Test
    public void aBreakSurvivesARestartAndEnds() {
        long d = Rules.BREAK_MIN * 60_000L;
        assertEquals(d - 60_000, Timed.remaining(true, 1_000, d, 61_000, 0, 0));
        assertEquals(0, Timed.remaining(true, 1_000, d, 1_000 + d, 0, 0));
    }

    @Test
    public void journalCountsEveryWord() {
        assertEquals(7, Rules.journalWords("I am ok, so I go on"));
        assertEquals(4, Rules.journalWords("the the the the"));
        assertEquals(0, Rules.journalWords("  ... --  "));
        assertEquals(0, Rules.journalWords(null));
    }

    @Test
    public void journalCountsGreek() {
        assertEquals(5, Rules.journalWords("\u03a3\u03ae\u03bc\u03b5\u03c1\u03b1 \u03b8\u03b1 \u03b3\u03c1\u03ac\u03c8\u03c9 \u03bb\u03af\u03b3\u03b1 \u03bb\u03cc\u03b3\u03b9\u03b1"));
    }

    @Test
    public void journalThresholdIsAMinimum() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 119; i++) b.append("w ");
        assertEquals(119, Rules.journalWords(b));
        b.append("w");
        assertEquals(120, Rules.journalWords(b));
        assertTrue(Rules.journalWords(b + " w") >= Rules.MORNING_WORDS);
    }

    @Test
    public void journalSaveAddsOnceThenReplacesThatDay() {
        List<String> notes = new ArrayList<>(Arrays.asList("{\"s\":\"Capture\",\"x\":\"a\"}"));
        List<String> once = Notes.upsertDay(notes, "2026-12-21", "{\"d\":\"2026-12-21\",\"x\":\"v1\"}");
        assertEquals(2, once.size());
        List<String> twice = Notes.upsertDay(once, "2026-12-21", "{\"d\":\"2026-12-21\",\"x\":\"v2\"}");
        assertEquals(2, twice.size());
        assertTrue(twice.get(1).contains("v2"));
        assertEquals("{\"s\":\"Capture\",\"x\":\"a\"}", twice.get(0));
        List<String> nextDay = Notes.upsertDay(twice, "2026-12-22", "{\"d\":\"2026-12-22\",\"x\":\"n\"}");
        assertEquals(3, nextDay.size());
    }
}
