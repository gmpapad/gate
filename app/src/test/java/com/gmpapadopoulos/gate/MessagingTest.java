package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MessagingTest {
    @Test
    public void countsOnlyOpensInTheLastTenMinutes() {
        long now = 10_000_000;
        String s = Rules.addOpen("", now - 700_000);
        s = Rules.addOpen(s, now - 500_000);
        s = Rules.addOpen(s, now - 60_000);
        assertEquals(2, Rules.recentOpens(s, now));
    }

    @Test
    public void addOpenDropsOldOnesAndSurvivesJunk() {
        long now = 10_000_000;
        assertEquals(1, Rules.recentOpens(Rules.addOpen("x," + (now - 900_000), now), now));
        assertEquals(0, Rules.recentOpens(null, now));
    }

    @Test
    public void thirdOpenIsStillAllowedFourthIsNot() {
        long now = 10_000_000;
        String s = Rules.addOpen(Rules.addOpen(Rules.addOpen("", now - 3), now - 2), now - 1);
        assertEquals(Rules.MSG_OPENS, Rules.recentOpens(s, now));
    }
}
