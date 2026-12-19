package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class QuietTest {
    @Test
    public void quietRunsFromElevenAtNightToSeven() {
        assertTrue(Rules.nightQuietAt(23 * 60));
        assertTrue(Rules.nightQuietAt(3 * 60));
        assertTrue(Rules.nightQuietAt(6 * 60 + 59));
        assertFalse(Rules.nightQuietAt(7 * 60));
        assertFalse(Rules.nightQuietAt(22 * 60 + 59));
    }
}
