package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Protection of Gate itself: self-repair, the settings lock, the emergency exit. */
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
    public void settingsOpenOnlyInTheLastFiveMinutesOfTheRequest() {
        long whole = Rules.SETTINGS_WAIT_MS + Rules.SETTINGS_OPEN_MS;
        assertTrue(Rules.settingsClosedAt(0)); // never asked, or over
        assertTrue(Rules.settingsClosedAt(whole)); // just asked
        assertTrue(Rules.settingsClosedAt(Rules.SETTINGS_OPEN_MS + 1));
        assertFalse(Rules.settingsClosedAt(Rules.SETTINGS_OPEN_MS));
        assertFalse(Rules.settingsClosedAt(1));
    }

    @Test
    public void gatesOwnPageIsToldApartFromAListWithGateInIt() {
        assertTrue(GuardedPages.isHeading("com.android.settings:id/entity_header_title", "Gate", null));
        assertTrue(GuardedPages.isHeading("com.android.settings:id/collapsing_toolbar", null, "Gate"));
        assertFalse(GuardedPages.isHeading(null, "Gate", null)); // a row in the list of all apps
        assertTrue(GuardedPages.isHeading("com.android.settings:id/admin_name", "Gate", null));
        assertFalse(GuardedPages.isHeading("android:id/title", "Gate", null));
        assertFalse(GuardedPages.isHeading(null, "Gateway", null));
        assertFalse(GuardedPages.isHeading(null, null, null));
    }

    @Test
    public void removingGateOpensOnlyInTheLastHalfHourOfTheRequest() {
        assertFalse(Keeper.removalOpenAt(0)); // never asked, or over
        assertFalse(Keeper.removalOpenAt(Keeper.REMOVAL_WAIT_MS + Keeper.REMOVAL_OPEN_MS)); // just asked
        assertFalse(Keeper.removalOpenAt(Keeper.REMOVAL_OPEN_MS + 1));
        assertTrue(Keeper.removalOpenAt(Keeper.REMOVAL_OPEN_MS));
        assertTrue(Keeper.removalOpenAt(1));
    }

    @Test
    public void takingGateOffAShortcutLeavesTheOthers() {
        assertEquals("a/.B:c/.D", Keeper.without("a/.B:g/g.S:c/.D", "g/g.S", "g/.S"));
        assertEquals("a/.B", Keeper.without("g/.S:a/.B", "g/g.S", "g/.S"));
        assertEquals("", Keeper.without("g/.S", "g/g.S", "g/.S"));
    }

    @Test
    public void theEmergencyExitTakesLongerEachTimeButAlwaysOpens() {
        assertEquals(60, Rules.exitWait(0));
        assertEquals(300, Rules.exitWait(1));
        assertEquals(600, Rules.exitWait(2));
        assertEquals(600, Rules.exitWait(20));
    }
}
