package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.res.Resources;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Recognises the pages of Android's Settings where Gate itself could be switched off or removed. */
final class GuardedPages {

    static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            "com.android.settings", "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.google.android.permissioncontroller"));

    private static String forceStop;

    /** The words on App info's own button, in the phone's language. */
    private static String forceStop(Context c) {
        if (forceStop != null) return forceStop;
        String s = "Force stop";
        try {
            Resources r = c.getPackageManager().getResourcesForApplication("com.android.settings");
            int id = r.getIdentifier("force_stop", "string", "com.android.settings");
            if (id != 0) s = r.getString(id);
        } catch (Throwable t) {
            Diag.e(c, "read a word from Settings", t);
        }
        return forceStop = s;
    }

    /**
     * True on Gate's own page (App info, its accessibility or notification switch, uninstall), false
     * in a list where Gate is one row among others.
     */
    static boolean showing(Context c, AccessibilityNodeInfo root) {
        if (root == null || root.getPackageName() == null || !HOSTS.contains(root.getPackageName().toString())) {
            return false;
        }
        boolean[] named = {false};
        AccessibilityNodeInfo heading = Nodes.find(root, 400, n -> {
            if (Nodes.says(n, "Gate")) named[0] = true;
            return isHeading(n.getViewIdResourceName(), n.getText(), n.getContentDescription());
        });
        if (heading != null) return true;
        // App info is built with Compose: no names, but a page with "Gate" and "Force stop" is its page.
        return named[0] && Nodes.find(root, 400, n -> Nodes.says(n, forceStop(c))) != null;
    }

    static boolean isHeading(String id, CharSequence text, CharSequence desc) {
        String t = text == null ? "" : text.toString().trim();
        String d = desc == null ? "" : desc.toString().trim();
        if (t.equals("Use Gate") || d.equals("Use Gate")) return true;
        if (!t.equals("Gate") && !d.equals("Gate")) return false;
        // Rows of a list use Android's own "title" or no name at all. A heading has a name of its own.
        return id != null && !id.equals("android:id/title");
    }

    private GuardedPages() {}
}
