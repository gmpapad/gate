package com.gmpapadopoulos.gate;

import android.view.accessibility.AccessibilityNodeInfo;

import java.util.function.Predicate;

/**
 * Walks through a window. Android's own search by text finds nothing in screens built with Compose,
 * and Firefox, Keep and parts of Settings are.
 */
final class Nodes {

    /** The first node that fits, or null. Looks at no more than max nodes. */
    static AccessibilityNodeInfo find(AccessibilityNodeInfo root, int max, Predicate<AccessibilityNodeInfo> fits) {
        return find(root, 0, new int[]{max}, fits);
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo n, int depth, int[] left,
                                              Predicate<AccessibilityNodeInfo> fits) {
        if (n == null || depth > 40 || left[0]-- <= 0) return null;
        if (fits.test(n)) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo hit = find(n.getChild(i), depth + 1, left, fits);
            if (hit != null) return hit;
        }
        return null;
    }

    static boolean says(AccessibilityNodeInfo n, String text) {
        return is(n.getText(), text) || is(n.getContentDescription(), text);
    }

    private static boolean is(CharSequence cs, String text) {
        return cs != null && cs.toString().trim().equalsIgnoreCase(text);
    }

    private Nodes() {}
}
