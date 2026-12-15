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
        int edge = Math.round(110 * density);
        return walk(root, 0, new int[]{0}, true, screenH, edge);
    }

    private static String walk(AccessibilityNodeInfo n, int depth, int[] seen,
                               boolean edgePass, int screenH, int edge) {
        if (n == null || depth > 25 || seen[0]++ > 600) return null;
        CharSequence cls = n.getClassName();
        if (cls != null) {
            String c = cls.toString();
            if (c.contains("WebView") || c.contains("GeckoView")) return null; // page content, skip
        }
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
            } else if (looksLikeAddress(n.getText())) {
                Rect b = new Rect();
                n.getBoundsInScreen(b);
                if (b.height() > 0 && (b.top < edge || b.bottom > screenH - edge)) {
                    return n.getText().toString().trim();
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
