package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.res.Resources;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Recognises the pages of Android where Gate itself could be switched off or removed. It compares
 * with Android's own words, read from its Settings app, so it works in any language. A page only
 * counts when it is Gate's: lists with Gate in them and other apps' pages stay open.
 */
final class GuardedPages {

    enum Page { APP, ACCESSIBILITY, ADMIN, NOTIFICATIONS, MODES, UNINSTALL }

    private static final String SETTINGS = "com.android.settings";
    private static final Set<String> INSTALLERS = new HashSet<>(Arrays.asList(
            "com.google.android.packageinstaller", "com.android.packageinstaller"));

    static final Set<String> HOSTS = new HashSet<>(Arrays.asList(SETTINGS,
            "com.google.android.packageinstaller", "com.android.packageinstaller"));

    /** Android 17 words its question differently from 15 and 16. */
    private static final String[] UNINSTALL_TEXTS = {"uninstall_application_text", "uninstall_application_title",
            "title_uninstall", "button_uninstall"};

    private static final Map<String, String> words = new HashMap<>();

    /** One of Android's own texts with Gate's name filled in, or null when this version hasn't got it. */
    private static String word(Context c, String pkg, String name) {
        String key = pkg + "/" + name + "/" + Locale.getDefault();
        if (words.containsKey(key)) return words.get(key);
        String s = null;
        try {
            Resources r = c.getPackageManager().getResourcesForApplication(pkg);
            int id = r.getIdentifier(name, "string", pkg);
            if (id != 0) s = r.getString(id, "Gate");
        } catch (Throwable t) {
            Diag.log(c, "No text " + name + " in " + pkg);
        }
        words.put(key, s);
        return s;
    }

    /** What the window says, gathered in one walk. */
    private static final class Seen {
        final Set<String> texts = new HashSet<>();
        /** Gate's name with a view name that only a page's own heading has. */
        boolean heading;
        boolean admin;

        boolean says(String s) {
            return s != null && texts.contains(norm(s));
        }
    }

    private static String norm(CharSequence cs) {
        return cs.toString().trim().toLowerCase(Locale.ROOT);
    }

    /** Which of Gate's pages is showing, or null. cls is the activity Android last reported there. */
    static Page showing(Context c, AccessibilityNodeInfo root, String cls) {
        if (root == null || root.getPackageName() == null) return null;
        String pkg = root.getPackageName().toString();
        if (!HOSTS.contains(pkg)) return null;
        Seen seen = new Seen();
        Nodes.find(root, 500, n -> {
            if (n.getText() != null) seen.texts.add(norm(n.getText()));
            if (n.getContentDescription() != null) seen.texts.add(norm(n.getContentDescription()));
            String id = n.getViewIdResourceName();
            if (isHeading(id, n.getText(), n.getContentDescription())) {
                seen.heading = true;
                if (id.endsWith("/admin_name")) seen.admin = true;
            }
            return false;
        });
        boolean named = seen.says("Gate");
        if (INSTALLERS.contains(pkg)) {
            // Installing an update of Gate shows its name here too, and must always work.
            boolean uninstall = cls.toLowerCase(Locale.ROOT).contains("uninstall");
            for (String t : UNINSTALL_TEXTS) uninstall |= seen.says(word(c, pkg, t));
            return named && uninstall ? Page.UNINSTALL : null;
        }
        if (seen.admin || seen.heading && cls.endsWith("DeviceAdminAdd") || seen.says(AdminReceiver.WARNING)) {
            return Page.ADMIN;
        }
        if (seen.says(word(c, SETTINGS, "accessibility_service_primary_switch_title"))
                || seen.says(word(c, SETTINGS, "accessibility_shortcut_title"))
                || seen.says(word(c, SETTINGS, "disable_service_title"))
                || seen.says("Use Gate")) return Page.ACCESSIBILITY;
        // The questions Android asks before it switches one of them off say Gate's name too.
        if (named && seen.says(word(c, SETTINGS, "notification_access_detail_switch"))
                || seen.says(word(c, SETTINGS, "notification_listener_disable_modes_warning_summary"))
                || seen.says(word(c, SETTINGS, "notification_listener_disable_warning_summary"))) {
            return Page.NOTIFICATIONS;
        }
        if (seen.says(word(c, SETTINGS, "zen_modes_access_revoke_warning_dialog_title"))
                || seen.says(word(c, SETTINGS, "zen_access_revoke_warning_dialog_title"))) return Page.MODES;
        if (named && (seen.says(word(c, SETTINGS, "zen_modes_access_detail_switch"))
                || seen.says(word(c, SETTINGS, "zen_access_detail_switch")))) return Page.MODES;
        // App info is built with Compose and has no view names, but only it has "Force stop".
        if (named && seen.says(word(c, SETTINGS, "force_stop")) || seen.heading) return Page.APP;
        return null;
    }

    static boolean isHeading(String id, CharSequence text, CharSequence desc) {
        String t = text == null ? "" : text.toString().trim();
        String d = desc == null ? "" : desc.toString().trim();
        if (!t.equals("Gate") && !d.equals("Gate")) return false;
        // Rows of a list use Android's own "title" or no name at all. A heading has a name of its own.
        return id != null && !id.equals("android:id/title");
    }

    /** Pages that must stay open because the thing they switch on is off. */
    static boolean needed(Context c, Page p) {
        switch (p) {
            case ADMIN: return !Setup.admin(c) || Setup.adminJustOn();
            case NOTIFICATIONS: return !Setup.notifications(c);
            case MODES: return !Modes.allowed(c);
            case ACCESSIBILITY: return !Setup.service(c);
            // With the admin on, Android itself refuses to stop or uninstall Gate from there.
            case APP: return Setup.admin(c) && (appInfoAsked() || !Setup.missing(c).isEmpty());
            default: return false;
        }
    }

    private static long appInfoAt;

    /** Gate itself is sending you to its App info, for a permission. */
    static void askAppInfo() {
        appInfoAt = SystemClock.elapsedRealtime();
    }

    private static boolean appInfoAsked() {
        return appInfoAt > 0 && SystemClock.elapsedRealtime() - appInfoAt < 60_000;
    }

    private static final String[] SHORTCUT_TITLES = {"accessibility_select_shortcut_menu_title",
            "accessibility_edit_shortcut_menu_button_title", "accessibility_edit_shortcut_menu_volume_title"};

    static boolean isShortcutList(String cls) {
        return cls.startsWith("com.android.internal.accessibility.");
    }

    /**
     * The list that holding both volume keys can bring up, with Gate in it, where a tap switches it
     * off. Other lists of Android's with Gate in them, like the choice of a home screen, stay open.
     */
    static boolean onShortcutList(Context c, AccessibilityNodeInfo root, boolean sure) {
        Set<String> texts = new HashSet<>();
        Nodes.find(root, 400, n -> {
            if (n.getText() != null) texts.add(norm(n.getText()));
            return false;
        });
        if (!texts.contains("gate")) return false;
        for (String t : SHORTCUT_TITLES) {
            String s = word(c, "android", t);
            sure |= s != null && texts.contains(norm(s));
        }
        return sure;
    }

    private GuardedPages() {}
}
