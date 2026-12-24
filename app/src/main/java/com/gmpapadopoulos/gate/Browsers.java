package com.gmpapadopoulos.gate;

import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Recognises an address and a tab count in what a browser's toolbar says about itself. */
final class Browsers {

    static final Set<String> PKGS = new HashSet<>(Arrays.asList(
            "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix",
            "org.mozilla.focus", "org.mozilla.klar",
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "org.chromium.chrome",
            "com.brave.browser", "com.microsoft.emmx", "com.sec.android.app.sbrowser",
            "com.duckduckgo.mobile.android", "com.opera.browser", "com.vivaldi.browser",
            "com.kiwibrowser.browser"));

    private static final Pattern ADDR = Pattern.compile(
            "^(https?://)?([a-z0-9-]+\\.)+[a-z]{2,}(:\\d+)?([/?#].*)?$");

    static boolean looksLikeAddress(CharSequence cs) {
        if (cs == null) return false;
        if (cs.length() == 0 || cs.length() > 2048) return false;
        String s = cs.toString().trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.indexOf(' ') >= 0) return false;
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

    /** The web page itself. Its text is never read. */
    static boolean isPage(AccessibilityNodeInfo n) {
        CharSequence cls = n.getClassName();
        if (cls == null) return false;
        String c = cls.toString();
        return c.contains("WebView") || c.contains("GeckoView");
    }

    /**
     * The names browsers give their address bar. Exact, because Firefox also has a "recent.tab.url"
     * on its start page and a "tab.url" on every tab in the overview.
     */
    private static final Set<String> ADDRESS_IDS = new HashSet<>(Arrays.asList(
            "mozac_browser_toolbar_url_view", "url_bar", "location_bar_edit_text", "omnibartextinput",
            "url_field", "address_bar_edit_text"));

    static boolean isAddressId(String id) {
        if (id == null) return false;
        return ADDRESS_IDS.contains(id.substring(id.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT));
    }

    static boolean mozilla(String pkg) {
        return pkg.startsWith("org.mozilla.");
    }

    private Browsers() {}
}
