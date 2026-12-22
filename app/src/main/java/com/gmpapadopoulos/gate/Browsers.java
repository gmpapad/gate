package com.gmpapadopoulos.gate;

import android.content.res.Resources;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Finds the address shown in a browser's address bar. */
final class Browsers {

    static final Set<String> PKGS = new HashSet<>(Arrays.asList(
            "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix",
            "org.mozilla.focus", "org.mozilla.klar",
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "org.chromium.chrome",
            "com.brave.browser", "com.microsoft.emmx", "com.sec.android.app.sbrowser",
            "com.duckduckgo.mobile.android", "com.opera.browser", "com.vivaldi.browser",
            "com.kiwibrowser.browser"));

    /** Known address-bar view ids (Firefox first). */
    private static final String[] IDS = {
            "mozac_browser_toolbar_url_view",
            "url_bar",
            "location_bar_edit_text",
            "omnibarTextInput",
            "url_field",
            "address_bar_edit_text",
            "search_box_text"
    };

    private static final Pattern ADDR = Pattern.compile(
            "^(https?://)?([a-z0-9-]+\\.)+[a-z]{2,}(:\\d+)?([/?#].*)?$");

    static boolean isBrowser(String pkg) {
        return pkg != null && PKGS.contains(pkg);
    }

    static boolean looksLikeAddress(CharSequence cs) {
        if (cs == null) return false;
        String s = cs.toString().trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.length() > 2048 || s.indexOf(' ') >= 0) return false;
        return ADDR.matcher(s).matches();
    }

    /**
     * Newer Firefox shows the address only as a description: "Page title example.com. Search or
     * enter address". Takes the last address that ends a sentence and has text after it, so a site
     * name inside a page title doesn't count.
     */
    static String addressInDescription(CharSequence cs) {
        if (cs == null || cs.length() > 2600) return null;
        String[] parts = cs.toString().trim().split("\\s+");
        for (int i = parts.length - 2; i >= 0; i--) {
            String p = parts[i];
            if (!p.endsWith(".")) continue;
            String a = p.substring(0, p.length() - 1);
            if (looksLikeAddress(a)) return a;
        }
        return null;
    }

    private static final Pattern TABS = Pattern.compile(
            "(?:tabs?\\b[^0-9]{0,12}|\u03ba\u03b1\u03c1\u03c4\u03ad\u03bb\u03b5\u03c2[^0-9]{0,4})(\\d{1,4})\\b"
                    + "|\\b(\\d{1,4})[\\s\u00a0]+(?:open tabs?|onglets?)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** "Non-private Tabs Open: 3. Tap to switch tabs." gives 3. English, Greek and French. */
    static int tabsInDescription(CharSequence cs) {
        if (cs == null || cs.length() > 120) return -1;
        java.util.regex.Matcher m = TABS.matcher(cs);
        if (!m.find()) return -1;
        return Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
    }

    /** Open tabs according to the toolbar, or -1 when it isn't showing. */
    static int findTabs(AccessibilityNodeInfo root, String pkg) {
        if (root == null) return -1;
        try {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(pkg + ":id/counter_text")) {
                if (n != null && n.getText() != null) {
                    int v = Ui.parseInt(n.getText().toString(), -1);
                    if (v >= 0) return v;
                }
            }
        } catch (Throwable ignored) {
            // fall through to the description
        }
        return walkTabs(root, 0, new int[]{0});
    }

    private static int walkTabs(AccessibilityNodeInfo n, int depth, int[] seen) {
        if (n == null || depth > 25 || seen[0]++ > 600 || isPage(n)) return -1;
        if (addressInDescription(n.getContentDescription()) == null) {
            int v = tabsInDescription(n.getContentDescription());
            if (v >= 0) return v;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo ch;
            try {
                ch = n.getChild(i);
            } catch (Throwable t) {
                continue;
            }
            int v = walkTabs(ch, depth + 1, seen);
            if (v >= 0) return v;
        }
        return -1;
    }

    /** The web page itself. Its text is never read. */
    private static boolean isPage(AccessibilityNodeInfo n) {
        CharSequence cls = n.getClassName();
        if (cls == null) return false;
        String c = cls.toString();
        return c.contains("WebView") || c.contains("GeckoView");
    }

    static String findAddress(AccessibilityNodeInfo root, String pkg) {
        if (root == null) return null;
        for (String id : IDS) {
            List<AccessibilityNodeInfo> nodes;
            try {
                nodes = root.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id);
            } catch (Throwable t) {
                continue;
            }
            if (nodes == null) continue;
            for (AccessibilityNodeInfo n : nodes) {
                if (n == null || n.isFocused()) continue; // you're typing, wait until you're done
                if (looksLikeAddress(n.getText())) return n.getText().toString().trim();
            }
        }
        // Fallback 1: any non-web view whose id mentions url, address, omnibar, location or toolbar.
        String r = walk(root, 0, new int[]{0}, false, 0, 0);
        if (r != null) return r;
        // Fallback 2: an address-looking text sitting in the top or bottom strip of the screen.
        float density = Resources.getSystem().getDisplayMetrics().density;
        int screenH = Resources.getSystem().getDisplayMetrics().heightPixels;
        int edge = Math.round(170 * density);
        return walk(root, 0, new int[]{0}, true, screenH, edge);
    }

    private static String walk(AccessibilityNodeInfo n, int depth, int[] seen,
                               boolean edgePass, int screenH, int edge) {
        if (n == null || depth > 25 || seen[0]++ > 600) return null;
        if (isPage(n)) return null;
        if (!n.isFocused()) {
            if (!edgePass) {
                String id = n.getViewIdResourceName();
                if (id != null) {
                    String lid = id.toLowerCase(Locale.ROOT);
                    if (lid.contains("url") || lid.contains("address") || lid.contains("omnibar")
                            || lid.contains("location") || lid.contains("toolbar")) {
                        if (looksLikeAddress(n.getText())) return n.getText().toString().trim();
                        if (looksLikeAddress(n.getContentDescription())) {
                            return n.getContentDescription().toString().trim();
                        }
                    }
                }
            } else {
                String a = looksLikeAddress(n.getText()) ? n.getText().toString().trim()
                        : addressInDescription(n.getContentDescription());
                if (a != null) {
                    Rect b = new Rect();
                    n.getBoundsInScreen(b);
                    if (b.height() > 0 && (b.top < edge || b.bottom > screenH - edge)) return a;
                }
            }
        }
        int count = n.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo ch;
            try {
                ch = n.getChild(i);
            } catch (Throwable t) {
                continue;
            }
            String r = walk(ch, depth + 1, seen, edgePass, screenH, edge);
            if (r != null) return r;
        }
        return null;
    }

    private Browsers() {}
}
