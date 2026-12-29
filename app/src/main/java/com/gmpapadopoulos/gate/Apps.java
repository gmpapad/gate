package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Telephony;
import android.telecom.TelecomManager;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/** What kind of app is this? Asked of Android, because a fixed list always misses something. */
final class Apps {

    /** Answers are kept briefly, apps don't change often. Cleared when one is installed or removed. */
    private static final Map<String, Boolean> cache = new ConcurrentHashMap<>();

    /** Not computeIfAbsent, because one question may lead to another. */
    private static boolean ask(String key, BooleanSupplier q) {
        Boolean known = cache.get(key);
        if (known != null) return known;
        boolean a;
        try {
            a = q.getAsBoolean();
        } catch (Throwable t) {
            return false; // Android didn't answer, ask again next time
        }
        cache.put(key, a);
        return a;
    }

    static void forget() {
        cache.clear();
    }

    /**
     * Parts of Android rather than apps you open: call screens, the emergency dialer, permission and
     * payment dialogs. They have no icon. Gate never covers them.
     */
    static boolean system(Context c, String pkg) {
        if (pkg.equals(c.getPackageName())) return true;
        return ask("sys " + pkg, () -> {
            if (Browsers.PKGS.contains(pkg) || Config.DEFAULT_MODES.containsKey(pkg)) return false;
            if (isHome(c, pkg)) return true;
            if (!Ui.installed(c, pkg)) return false; // lives only in a private space, so it is an app
            return c.getPackageManager().getLaunchIntentForPackage(pkg) == null;
        });
    }

    static boolean isHome(Context c, String pkg) {
        return ask("home " + pkg, () -> {
            ResolveInfo r = c.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
            return r != null && r.activityInfo != null && pkg.equals(r.activityInfo.packageName)
                    || pkg.equals("com.google.android.apps.nexuslauncher") || pkg.equals("com.android.launcher3");
        });
    }

    /** Open at night, in the morning and on a break: the basics, and what you marked "always open". */
    static boolean basic(Context c, String pkg) {
        return Config.SURVIVAL.contains(pkg) || Config.get(c).mode(pkg) == Config.ALWAYS
                || ask("phone " + pkg, () -> isPhoneOrSms(c, pkg));
    }

    private static boolean isPhoneOrSms(Context c, String pkg) {
        try {
            TelecomManager t = c.getSystemService(TelecomManager.class);
            return t != null && pkg.equals(t.getDefaultDialerPackage())
                    || pkg.equals(Telephony.Sms.getDefaultSmsPackage(c));
        } catch (Throwable e) {
            return false;
        }
    }

    /** Every app that opens ordinary web pages, also ones Gate has never heard of. */
    static boolean browser(Context c, String pkg) {
        if (pkg == null) return false;
        if (Browsers.PKGS.contains(pkg)) return true;
        return ask("web " + pkg, () -> !c.getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                        .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg),
                PackageManager.MATCH_ALL).isEmpty());
    }

    /** A browser whose toolbar Gate has never been tried with, so its sites can't be told apart. */
    static boolean unknownBrowser(String pkg) {
        Context c = App.ctx;
        return c != null && !Browsers.PKGS.contains(pkg) && browser(c, pkg);
    }

    /**
     * A game, video, news or social app that was installed after Gate 0.15. When one door closes,
     * the next one gets installed, so these start behind the gate. You can change it per app.
     */
    static boolean newDistraction(String pkg) {
        Context c = App.ctx;
        if (c == null || Config.MESSAGING.contains(pkg)) return false;
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(pkg, 0);
            if (i.applicationInfo == null || i.firstInstallTime < Config.since(c)) return false;
            int k = i.applicationInfo.category;
            return k == ApplicationInfo.CATEGORY_GAME || k == ApplicationInfo.CATEGORY_VIDEO
                    || k == ApplicationInfo.CATEGORY_SOCIAL || k == ApplicationInfo.CATEGORY_NEWS;
        } catch (Throwable t) {
            return false;
        }
    }

    private Apps() {}
}
