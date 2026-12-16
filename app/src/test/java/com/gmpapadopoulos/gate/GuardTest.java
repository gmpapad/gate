package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The self-repair string handling and the settings unlock window. */
public class GuardTest {

    private static final String FULL = "com.gmpapadopoulos.gate/com.gmpapadopoulos.gate.GateService";
    private static final String SHORT = "com.gmpapadopoulos.gate/.GateService";

    @Test
    public void addsOurselvesToAnEmptyOrMissingList() {
        assertEquals(FULL, Keeper.add(null, FULL, SHORT));
        assertEquals(FULL, Keeper.add("", FULL, SHORT));
    }

    @Test
    public void keepsOtherServicesWhenAdding() {
        String r = Keeper.add("a.b/a.b.C", FULL, SHORT);
        assertTrue(r.startsWith("a.b/a.b.C:"));
        assertTrue(Keeper.has(r, FULL, SHORT));
    }

    @Test
    public void recognisesTheShortSpellingAndDoesNotAddTwice() {
        String list = "x.y/x.y.Z:" + SHORT;
        assertTrue(Keeper.has(list, FULL, SHORT));
        assertEquals(list, Keeper.add(list, FULL, SHORT));
    }

    @Test
    public void doesNotMatchAnotherAppWithASimilarName() {
        assertFalse(Keeper.has("com.gmpapadopoulos.gate2/.GateService", FULL, SHORT));
    }

    @Test
    public void unlockOpensOnlyBetweenWaitAndExpiry() {
        assertFalse(Rules.settingsOpenAt(0, 0, 100));
        assertFalse(Rules.settingsOpenAt(1_000, 2_000, 999));
        assertTrue(Rules.settingsOpenAt(1_000, 2_000, 1_000));
        assertFalse(Rules.settingsOpenAt(1_000, 2_000, 2_000));
    }
}
