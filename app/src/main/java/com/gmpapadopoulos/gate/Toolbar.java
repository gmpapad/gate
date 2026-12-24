package com.gmpapadopoulos.gate;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Reads the address and the number of open tabs from a browser's toolbar. It finds the two spots
 * once and then only looks at those again, because going through the whole window every time a page
 * scrolls would make the browser stutter. Runs on its own thread: a busy page can take seconds to
 * answer. The web page itself is never read.
 */
final class Toolbar {

    /** What one look showed. */
    static final class Reading {
        final String pkg;
        /** The address, or null when it isn't showing or is being typed in. */
        final String address;
        /** Open tabs, or -1 when the counter isn't showing. */
        final int tabs;
        /** Normal and private tabs are counted apart. This tells which count it is. */
        final String tabKind;

        Reading(String pkg, String address, int tabs, String tabKind) {
            this.pkg = pkg;
            this.address = address;
            this.tabs = tabs;
            this.tabKind = tabKind;
        }

        /** The toolbar is there but holds no address: a new tab, the start page, the tab overview. */
        boolean noPage() {
            return address == null && tabs >= 0;
        }
    }

    private String pkg;
    private AccessibilityNodeInfo addressNode;
    private AccessibilityNodeInfo tabsNode;
    private long searchedAt;

    private AccessibilityNodeInfo foundAddress;
    private AccessibilityNodeInfo foundTabs;
    private int tabCounters;
    private int visited;

    Reading read(AccessibilityNodeInfo root, String browser, int screenH, float density) {
        if (!browser.equals(pkg)) {
            pkg = browser;
            addressNode = null;
            tabsNode = null;
            searchedAt = 0;
        }
        String address = alive(addressNode) ? addressOf(addressNode) : null;
        int tabs = alive(tabsNode) ? tabsOf(tabsNode) : -1;
        long now = SystemClock.uptimeMillis();
        if ((address == null || tabs < 0) && now - searchedAt > 900) {
            searchedAt = now;
            foundAddress = null;
            foundTabs = null;
            tabCounters = 0;
            visited = 0;
            search(root, 0, screenH, Math.round(170 * density));
            addressNode = foundAddress;
            // The tab overview shows a private and a normal counter side by side. Neither counts.
            tabsNode = tabCounters == 1 ? foundTabs : null;
            address = addressNode == null ? null : addressOf(addressNode);
            tabs = tabsNode != null ? tabsOf(tabsNode) : tabCounters > 1 ? 0 : -1;
        }
        String kind = tabsNode == null || tabsNode.getContentDescription() == null ? ""
                : tabsNode.getContentDescription().toString().replaceAll("\\d+", "");
        return new Reading(browser, address, tabCounters > 1 ? 0 : tabs, tabCounters > 1 ? "overview" : kind);
    }

    private static boolean alive(AccessibilityNodeInfo n) {
        return n != null && n.refresh() && n.isVisibleToUser();
    }

    private String addressOf(AccessibilityNodeInfo n) {
        if (n.isFocused()) return null; // you're typing
        if (Browsers.isAddressId(n.getViewIdResourceName())) {
            if (Browsers.looksLikeAddress(n.getText())) return n.getText().toString().trim();
            if (Browsers.looksLikeAddress(n.getContentDescription())) return n.getContentDescription().toString().trim();
        }
        String a = Browsers.addressInDescription(n.getContentDescription());
        if (a != null || Browsers.mozilla(pkg)) return a;
        return Browsers.looksLikeAddress(n.getText()) ? n.getText().toString().trim() : null;
    }

    private static int tabsOf(AccessibilityNodeInfo n) {
        String id = n.getViewIdResourceName();
        if (id != null && id.endsWith("counter_text") && n.getText() != null) {
            return Ui.parseInt(n.getText().toString(), -1);
        }
        return Browsers.tabsInDescription(n.getContentDescription());
    }

    private void search(AccessibilityNodeInfo n, int depth, int screenH, int edge) {
        if (n == null || depth > 30 || visited++ > 700 || Browsers.isPage(n)) return;
        String a = addressOf(n);
        if (a != null) {
            Rect b = new Rect();
            n.getBoundsInScreen(b);
            boolean named = Browsers.isAddressId(n.getViewIdResourceName());
            if (named || foundAddress == null && b.height() > 0 && (b.top < edge || b.bottom > screenH - edge)) {
                foundAddress = n;
            }
        } else if (n.isVisibleToUser() && tabsOf(n) >= 0) {
            tabCounters++;
            foundTabs = n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo ch;
            try {
                ch = n.getChild(i);
            } catch (Throwable t) {
                continue; // that part of the window just changed
            }
            search(ch, depth + 1, screenH, edge);
        }
    }
}
