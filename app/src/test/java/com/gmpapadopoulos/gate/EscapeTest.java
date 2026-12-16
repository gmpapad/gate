package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** When one exit closes, the others close with it. */
public class EscapeTest {

    @Test
    public void sinksFollowTheirUsualGateWhenNothingIsShut() {
        assertNull(Rules.sinkReason(0, false));
    }

    @Test
    public void sinksShutWhileMessagesAreShut() {
        String r = Rules.sinkReason(4 * 60_000 + 1, false);
        assertNotNull(r);
        assertTrue(r.contains("5 more min"));
    }

    @Test
    public void sinksShutInTheProtectedHours() {
        assertNotNull(Rules.sinkReason(0, true));
    }
}
