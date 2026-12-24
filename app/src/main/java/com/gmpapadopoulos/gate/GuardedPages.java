package com.gmpapadopoulos.gate;

import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Recognises the pages of Android's Settings where Gate itself could be switched off or removed. */
final class GuardedPages {

    static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            "com.android.settings", "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.google.android.permissioncontroller"));

    /**
     * True on Gate's own page (App info, its accessibility or notification switch, uninstall), false
     * in a list where Gate is one row among others.
     */
    static boolean showing(AccessibilityNodeInfo root) {
        if (root == null || root.getPackageName() == null || !HOSTS.contains(root.getPackageName().toString())) {
            return false;
        }
        List<AccessibilityNodeInfo> hits = root.findAccessibilityNodeInfosByText("Gate");
        if (hits == null) return false;
        for (AccessibilityNodeInfo n : hits) {
            if (isHeading(n.getViewIdResourceName(), n.getText(), n.getContentDescription())) return true;
        }
        return false;
    }

    static boolean isHeading(String id, CharSequence text, CharSequence desc) {
        String t = text == null ? "" : text.toString().trim();
        String d = desc == null ? "" : desc.toString().trim();
        if (t.equals("Use Gate") || d.equals("Use Gate")) return true;
        if (!t.equals("Gate") && !d.equals("Gate")) return false;
        // Rows of a list use Android's own "title". A page's heading has a name of its own.
        return id == null || !id.equals("android:id/title");
    }

    private GuardedPages() {}
}
