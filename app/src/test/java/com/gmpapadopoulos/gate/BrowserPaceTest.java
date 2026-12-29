package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;

/** Reading Firefox's toolbar, pages per minute, popups, travel days and Keep's Save button. */
public class BrowserPaceTest {

    @Test
    public void readsTheAddressFromFirefoxsNewToolbar() {
        assertEquals("instagram.com",
                Browsers.addressInDescription("Instagram instagram.com. Search or enter address"));
        assertEquals("youtube.com",
                Browsers.addressInDescription(" youtube.com. \u0391\u03bd\u03b1\u03b6\u03b7\u03c4\u03ae\u03c3\u03c4\u03b5"));
        assertEquals("https://www.instagram.com/reels/",
                Browsers.addressInDescription("Reels https://www.instagram.com/reels/. Search or enter address"));
    }

    @Test
    public void aSiteNamedInsideATitleIsNotTheAddress() {
        assertEquals("bbc.com",
                Browsers.addressInDescription("Why youtube.com is down. News bbc.com. Search or enter address"));
        assertNull(Browsers.addressInDescription("Search or enter address"));
        assertNull(Browsers.addressInDescription("Instagram www.instagram.com"));
        assertNull(Browsers.addressInDescription(null));
    }

    @Test
    public void readsTheTabCount() {
        assertEquals(3, Browsers.tabsInDescription("Non-private Tabs Open: 3. Tap to switch tabs."));
        assertEquals(12, Browsers.tabsInDescription("Private Tabs Open: 12. Tap to switch tabs."));
        assertEquals(7, Browsers.tabsInDescription("\u0391\u03bd\u03bf\u03b9\u03ba\u03c4\u03ad\u03c2 \u03ba\u03b1\u03c1\u03c4\u03ad\u03bb\u03b5\u03c2: 7. \u03a0\u03b1\u03c4\u03ae\u03c3\u03c4\u03b5"));
        assertEquals(4, Browsers.tabsInDescription("4\u00a0onglets ouverts. Appuyez pour changer d\u2019onglet."));
        assertEquals(-1, Browsers.tabsInDescription("New tab"));
        assertEquals(-1, Browsers.tabsInDescription(null));
    }

    @Test
    public void aNewTabAndThePageInItCountOnce() {
        TabPace p = new TabPace();
        assertEquals(0, p.see("a.com", 1, 0));
        assertEquals(1, p.see("a.com", 2, 5_000));
        assertEquals(0, p.see("b.com", 2, 9_000));
        assertEquals(2, p.see("c.com", 2, 20_000));
    }

    @Test
    public void redirectsAndRepeatedLooksCountAsNothing() {
        TabPace p = new TabPace();
        p.see("a.com", 1, 0);
        assertEquals(1, p.see("t.co", 1, 10_000));
        assertEquals(0, p.see("news.com", 1, 11_000));
        assertEquals(0, p.see("news.com", 1, 30_000));
        assertEquals(0, p.see(null, -1, 31_000));
    }

    @Test
    public void tenInARollingMinuteReachTheLimitEvenAcrossTheMinuteMark() {
        TabPace p = new TabPace();
        p.see("a.com", 1, 0);
        int n = 0;
        for (int i = 1; i <= 10; i++) n = p.see("a.com", 1 + i, 32_000 + i * 5_500L); // spans 0:37 to 1:27
        assertEquals(TabPace.LIMIT, n);
    }

    @Test
    public void slowReadingNeverGetsThere() {
        TabPace p = new TabPace();
        p.see("a.com", 1, 0);
        for (int i = 1; i <= 40; i++) assertTrue(p.see("a.com", 1 + i, i * 15_000L) < TabPace.WARN);
    }

    @Test
    public void closingTabsCountsAsNothing() {
        TabPace p = new TabPace();
        p.see("a.com", 9, 0);
        assertEquals(0, p.see("a.com", 3, 5_000));
        assertEquals(1, p.see("a.com", 4, 9_000));
    }

    @Test
    public void switchingToPrivateTabsIsNotOpeningThem() {
        TabPace p = new TabPace();
        p.see("a.com", 0, 0);
        p.otherTabs();
        assertEquals(0, p.see(null, 12, 1_000));
        assertEquals(1, p.see(null, 13, 5_000));
    }

    @Test
    public void onlyTheRealAddressBarIsRead() {
        assertTrue(Browsers.isAddressId("org.mozilla.firefox:id/mozac_browser_toolbar_url_view"));
        assertTrue(Browsers.isAddressId("com.android.chrome:id/url_bar"));
        assertFalse(Browsers.isAddressId("recent.tab.url")); // "Jump back in" on Firefox's start page
        assertFalse(Browsers.isAddressId("tab.url")); // a tab in the overview
        assertFalse(Browsers.isAddressId(null));
    }

    @Test
    public void goingBackToTheSearchResultsIsNotOpeningThem() {
        TabPace p = new TabPace();
        p.see("google.com", 1, 0);
        assertEquals(1, p.see("a.com", 1, 5_000));
        assertEquals(0, p.see("google.com", 1, 10_000));
        assertEquals(2, p.see("b.com", 1, 15_000));
        assertEquals(0, p.see("google.com", 1, 20_000));
        assertEquals(3, p.see("c.com", 1, 25_000));
    }

    @Test
    public void popupsAreDueAtLongStretchesOnly() {
        assertTrue(Nudge.due(true, 10));
        assertTrue(Nudge.due(true, 25));
        assertFalse(Nudge.due(true, 11));
        assertTrue(Nudge.due(false, 20));
        assertFalse(Nudge.due(false, 0));
    }

    @Test
    public void travelTwiceInFourteenDaysAndFourTimesAMonth() {
        LocalDate d = LocalDate.of(2026, 12, 22);
        assertNull(Rules.travelBlocked("", d));
        assertNull(Rules.travelBlocked("2026-12-21", d)); // back to back
        assertNotNull(Rules.travelBlocked("2026-12-21,2026-12-22", d.plusDays(1)));
        assertNotNull(Rules.travelBlocked("2026-12-21,2026-12-22", LocalDate.of(2027, 1, 3)));
        assertNull(Rules.travelBlocked("2026-12-21,2026-12-22", LocalDate.of(2027, 1, 4)));
        assertNotNull(Rules.travelBlocked("2026-10-01,2026-10-02,2026-10-15,2026-10-16", LocalDate.of(2026, 10, 30)));
    }

    @Test
    public void onlyARealSaveButtonIsPressedInKeep() {
        assertTrue(KeepLink.isSaveLabel("Save"));
        assertTrue(KeepLink.isSaveLabel(" SAVE "));
        assertTrue(KeepLink.isSaveLabel("\u0391\u03c0\u03bf\u03b8\u03ae\u03ba\u03b5\u03c5\u03c3\u03b7"));
        assertFalse(KeepLink.isSaveLabel("Save this for later"));
        assertFalse(KeepLink.isSaveLabel(null));
    }
}
