package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Settings, kept in SharedPreferences and cached in memory. */
final class Config {

    static final int OFF = 0;
    static final int WAIT = 1;
    static final int PEOPLE = 2;
    /** Opens freely, even at night (banking, transport, anything you might need at 5 a.m.). */
    static final int ALWAYS = 3;

    private static final String LINKEDIN = "com.linkedin.android";
    private static final String LINKEDIN_SITE = "linkedin.com";

    static final Map<String, Integer> DEFAULT_MODES = new LinkedHashMap<>();

    static {
        DEFAULT_MODES.put("com.whatsapp", PEOPLE);
        DEFAULT_MODES.put("com.whatsapp.w4b", PEOPLE);
        DEFAULT_MODES.put("com.facebook.orca", PEOPLE);
        DEFAULT_MODES.put("com.instagram.android", WAIT);
        DEFAULT_MODES.put("com.google.android.youtube", WAIT);
        DEFAULT_MODES.put("fr.vinted", WAIT);
        DEFAULT_MODES.put("com.einnovation.temu", WAIT);
        DEFAULT_MODES.put("com.zhiliaoapp.musically", WAIT);
        DEFAULT_MODES.put("com.facebook.katana", WAIT);
        DEFAULT_MODES.put(LINKEDIN, WAIT);
    }

    /** Other well-known feeds. Behind the gate unless you choose otherwise. */
    static final Set<String> FEEDS = new HashSet<>(Arrays.asList(
            "com.instagram.barcelona", "com.instagram.lite", "com.facebook.lite",
            "com.zhiliaoapp.musically.go", "com.ss.android.ugc.trill", "com.twitter.android",
            "com.reddit.frontpage", "com.snapchat.android", "tv.twitch.android.app",
            "com.pinterest", "com.ninegag.android.app", "com.shein.sheinside",
            "com.alibaba.aliexpresshd", "xyz.blueskyweb.app"));

    /** Sites on the list from the start, and the ones 0.15 added. */
    private static final String NEW_SITES = "tiktok.com\nfacebook.com\nx.com\nreddit.com\nthreads";
    static final String DEFAULT_SITES = "instagram.com\nyoutube.com\nyoutu.be\nvinted\ntemu\n" + NEW_SITES
            + "\n" + LINKEDIN_SITE;

    /** Half an hour in the afternoon and 25 minutes in the evening, together. */
    static final int DEFAULT_FEED_MIN = 55;

    /** What to do instead. Your own list, one per line, shown when Gate stops you. */
    static final String DEFAULT_INSTEAD = "Walk around the block\nTen push-ups\nSketch what's in front of you\n"
            + "Play one song\nMake something warm to drink";

    /** Apps where "only when someone wrote" makes sense. Call screens in these always pass. */
    static final Set<String> MESSAGING = new HashSet<>(Arrays.asList(
            "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "org.telegram.messenger",
            "org.thoughtcrime.securesms", "com.tencent.mm", "com.google.android.apps.messaging",
            "com.viber.voip", "com.discord"));

    /** Apps for calls and meetings that aren't chat apps. */
    static final Set<String> CALLS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.tachyon", "com.google.android.apps.meetings",
            "us.zoom.videomeetings", "com.microsoft.teams", "com.skype.raider"));

    /** Can't be put behind the gate. */
    static final Set<String> NEVER_GATE = new HashSet<>(Arrays.asList(
            "com.android.settings", "com.google.android.dialer", "com.android.dialer",
            "com.google.android.apps.nexuslauncher", "com.android.launcher3",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.android.emergency", "com.google.android.apps.safetyhub"));

    /** Open during the night lock, the morning ritual and a loop cooldown. */
    static final Set<String> SURVIVAL = new HashSet<>(Arrays.asList(
            "com.google.android.dialer", "com.android.dialer", "com.google.android.contacts",
            "com.android.contacts", "com.google.android.deskclock", "com.android.deskclock",
            "com.google.android.calendar", "com.android.calendar", "com.google.android.apps.maps",
            "com.google.android.GoogleCamera", "com.android.camera2",
            "com.google.android.apps.walletnfcrel", "com.google.android.apps.messaging",
            "com.google.android.apps.authenticator2", "com.azure.authenticator",
            "com.google.android.calculator", "com.x8bit.bitwarden", "com.onepassword.android",
            "com.google.android.apps.safetyhub", "com.google.android.apps.photos",
            "com.google.android.keep"));

    /** To sit with, in the second step of the morning. Open at any other time, like the basics. */
    static final String[][] MEDITATION = {
            {"Headspace", "com.getsomeheadspace.android"},
            {"Calm", "com.calm.android"},
    };

    static boolean meditation(String pkg) {
        for (String[] m : MEDITATION) if (m[1].equals(pkg)) return true;
        return false;
    }

    /** Buttons on the break screen: label, then the first installed package wins. */
    static final String[][] QUICK = {
            {"Phone", "com.google.android.dialer", "com.android.dialer"},
            {"Camera", "com.google.android.GoogleCamera", "com.android.camera2"},
            {"Maps", "com.google.android.apps.maps"},
            {"Keep", "com.google.android.keep"},
    };

    /** Windows from these don't count as leaving the app you were in (share sheets, pickers, keyboard). */
    static final Set<String> PASS_THROUGH = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.android.intentresolver",
            "com.google.android.gms", "com.google.android.providers.media.module",
            "com.android.providers.media.module", "com.google.android.documentsui",
            "com.android.documentsui", "com.google.android.permissioncontroller",
            "com.android.permissioncontroller", "com.google.android.inputmethod.latin",
            "com.android.inputmethod.latin", "com.android.credentialmanager",
            "com.google.android.webview", "com.google.android.as"));

    static final class Snapshot {
        Map<String, Integer> modes;
        List<String> people;
        List<String> sites;
        int threshold;
        int waitSec;
        boolean tabsOn;
        boolean nudgeOn;
        boolean keepOn;
        boolean nightOn;
        boolean morningOn;
        boolean wakeOn;
        boolean dragOn;
        boolean loopOn;
        boolean grayOn;
        boolean quietOn;
        /** People with a number: {name, digits}. */
        List<String[]> vips;

        int feedMin;
        List<String> instead;
        private final Map<String, Integer> known = new ConcurrentHashMap<>();

        /** Your choice, or the default: known feeds, unknown browsers and newly installed games wait. */
        int mode(String pkg) {
            if (pkg == null) return OFF;
            Integer m = modes.get(pkg);
            if (m != null) return m;
            m = DEFAULT_MODES.get(pkg);
            if (m != null) return m;
            if (FEEDS.contains(pkg)) return WAIT;
            return known.computeIfAbsent(pkg, p -> Apps.newDistraction(p) || Apps.unknownBrowser(p) ? WAIT : OFF);
        }

        boolean messaging(String pkg) {
            return MESSAGING.contains(pkg) || mode(pkg) == PEOPLE;
        }

        boolean isPerson(CharSequence title) {
            String t = norm(title);
            if (t.isEmpty()) return false;
            for (String p : people) {
                if (t.equals(p) || t.startsWith(p + " ")) return true;
            }
            return false;
        }

        /** Returns the site entry that this address belongs to, or null. */
        String matchSite(String address) {
            String host = cleanSite(address);
            if (host.isEmpty()) return null;
            if (host.equals("youtu.be")) host = "youtube.com"; // one place, one gate
            String[] labels = host.split("\\.");
            for (String site : sites) {
                if (site.contains(".")) {
                    if (host.equals(site) || host.endsWith("." + site)) return site;
                } else {
                    for (String l : labels) if (l.equals(site)) return site;
                }
            }
            return null;
        }
    }

    private static volatile Snapshot cache;

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    /** Installed apps changed, so what is "new" may have changed too. */
    static void forget() {
        cache = null;
    }

    static Snapshot get(Context c) {
        Snapshot s = cache;
        if (s != null) return s;
        SharedPreferences p = sp(c);
        s = new Snapshot();
        s.modes = parseModes(p.getString("modes", null));
        s.people = new ArrayList<>();
        for (String line : p.getString("people", "").split("\n")) {
            String n = norm(line);
            if (!n.isEmpty()) s.people.add(n);
        }
        s.sites = new ArrayList<>();
        for (String line : p.getString("sites", DEFAULT_SITES).split("\n")) {
            String d = cleanSite(line);
            if (!d.isEmpty()) s.sites.add(d);
        }
        s.threshold = Math.max(2, p.getInt("threshold", 10));
        s.waitSec = Math.max(3, p.getInt("wait", 15));
        s.tabsOn = p.getBoolean("tabsOn", true);
        s.nudgeOn = p.getBoolean("nudgeOn", true);
        s.keepOn = p.getBoolean("keepOn", true);
        s.feedMin = Math.max(0, Math.min(240, p.getInt("feedMin", DEFAULT_FEED_MIN)));
        s.instead = new ArrayList<>();
        for (String line : p.getString("instead", DEFAULT_INSTEAD).split("\n")) {
            if (!line.trim().isEmpty()) s.instead.add(line.trim());
        }
        s.nightOn = p.getBoolean("nightOn", true);
        s.morningOn = p.getBoolean("morningOn", true);
        s.wakeOn = p.getBoolean("wakeOn", true);
        s.dragOn = p.getBoolean("dragOn", true);
        s.loopOn = p.getBoolean("loopOn", true);
        s.grayOn = p.getBoolean("grayOn", true);
        s.quietOn = p.getBoolean("quietOn", true);
        s.vips = new ArrayList<>();
        for (String line : p.getString("vips", "").split("\n")) {
            int comma = line.lastIndexOf(',');
            if (comma <= 0) continue;
            String name = line.substring(0, comma).trim();
            String digits = phone(line.substring(comma + 1));
            if (!name.isEmpty() && digits.length() >= 6) s.vips.add(new String[]{name, digits});
        }
        cache = s;
        return s;
    }

    static String peopleRaw(Context c) { return sp(c).getString("people", ""); }

    static String sitesRaw(Context c) { return sp(c).getString("sites", DEFAULT_SITES); }

    static String vipsRaw(Context c) { return sp(c).getString("vips", ""); }

    /**
     * One list for the settings screen. A line is "Name" or "Name, number". A message from anyone on
     * it always gets you in, and people with a number also get a call button.
     */
    static String peopleCombinedRaw(Context c) {
        StringBuilder sb = new StringBuilder();
        Set<String> seen = new HashSet<>();
        for (String line : vipsRaw(c).split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            int comma = t.lastIndexOf(',');
            seen.add(norm(comma > 0 ? t.substring(0, comma) : t));
            sb.append(t).append('\n');
        }
        for (String line : peopleRaw(c).split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || !seen.add(norm(t))) continue;
            sb.append(t).append('\n');
        }
        return sb.toString().trim();
    }

    /** Splits the combined list back into the two stored lists. */
    static void savePeopleCombined(Context c, String raw) {
        StringBuilder names = new StringBuilder();
        StringBuilder vips = new StringBuilder();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            int comma = t.lastIndexOf(',');
            String name = comma > 0 ? t.substring(0, comma).trim() : t;
            String digits = comma > 0 ? phone(t.substring(comma + 1)) : "";
            if (name.isEmpty()) continue;
            names.append(name).append('\n');
            if (digits.length() >= 6) vips.append(name).append(", ").append(digits).append('\n');
        }
        sp(c).edit().putString("people", names.toString().trim())
                .putString("vips", vips.toString().trim()).apply();
        cache = null;
    }

    /** "+30 69 12" and "0030 69 12" become "+306912". A number without a country code stays as typed. */
    static String phone(String raw) {
        String t = raw.trim();
        String digits = t.replaceAll("[^0-9]", "");
        if (t.startsWith("+")) return "+" + digits;
        return digits.startsWith("00") ? "+" + digits.substring(2) : digits;
    }

    static final String DEFAULT_OS_URL = "https://claude.ai/artifact/WA54aVeezDhpM6NnisH2HN";

    static String osUrl(Context c) { return sp(c).getString("osUrl", DEFAULT_OS_URL); }

    static void setOsUrl(Context c, String url) {
        sp(c).edit().putString("osUrl", url.trim()).apply();
    }

    static String docUrl(Context c) { return sp(c).getString("docUrl", ""); }

    static void setDocUrl(Context c, String url) {
        sp(c).edit().putString("docUrl", url.trim()).apply();
    }

    static boolean flag(Context c, String key) {
        return sp(c).getBoolean(key, true); // every switch starts on
    }

    static void setFlag(Context c, String key, boolean on) {
        sp(c).edit().putBoolean(key, on).apply();
        cache = null;
    }

    static String insteadRaw(Context c) { return sp(c).getString("instead", DEFAULT_INSTEAD); }

    static long since(Context c) { return sp(c).getLong("since", Long.MAX_VALUE); }

    static void addSite(Context c, String site) {
        sp(c).edit().putString("sites", (sitesRaw(c).trim() + "\n" + site).trim()).apply();
        cache = null;
    }

    /** LinkedIn joined the feeds in 0.17, whatever was chosen for it before. */
    static void addLinkedIn(Context c) {
        SharedPreferences p = sp(c);
        SharedPreferences.Editor e = p.edit();
        String json = p.getString("modes", null);
        if (json != null) {
            Map<String, Integer> m = parseModes(json);
            m.put(LINKEDIN, WAIT);
            e.putString("modes", new JSONObject(m).toString());
        }
        String sites = p.getString("sites", null);
        if (sites != null && !hasSite(sites, LINKEDIN_SITE)) {
            e.putString("sites", (sites.trim() + "\n" + LINKEDIN_SITE).trim());
        }
        e.apply();
        cache = null;
    }

    static boolean hasSite(String sites, String site) {
        for (String l : sites.split("\n")) if (cleanSite(l).equals(site)) return true;
        return false;
    }

    /**
     * Ways past the feed, straight to what you came for: site, its app if that understands the same
     * links, messages, a new post, search. A person who needs these places for work can't stay away
     * from them, but can go in for one thing.
     */
    private static final String[][] DIRECT = {
            {"instagram.com", null, "https://www.instagram.com/direct/inbox/", null,
                    "https://www.instagram.com/explore/search/keyword/?q="},
            {LINKEDIN_SITE, LINKEDIN, "https://www.linkedin.com/messaging/",
                    "https://www.linkedin.com/feed/?shareActive=true",
                    "https://www.linkedin.com/search/results/all/?keywords="},
            {"youtube.com", null, null, null, "https://www.youtube.com/results?search_query="},
            {"x.com", null, "https://x.com/messages", "https://x.com/intent/post", "https://x.com/search?q="},
            {"reddit.com", null, null, "https://www.reddit.com/submit", "https://www.reddit.com/search/?q="},
            {"facebook.com", null, null, null, "https://www.facebook.com/search/top/?q="},
    };

    static final int DIRECT_MESSAGES = 2;
    static final int DIRECT_POST = 3;
    static final int DIRECT_SEARCH = 4;

    /**
     * The link for one of the three, or null. site is null for an app. A new post only on sites: an
     * app may have been opened with a picture to share, and that is still behind the gate.
     */
    static String direct(String site, String pkg, int what) {
        if (site == null && what == DIRECT_POST) return null;
        for (String[] d : DIRECT) if (site != null ? d[0].equals(site) : d[1] != null && d[1].equals(pkg)) return d[what];
        return null;
    }

    /** Settings from before version 0.15 keep their meaning. */
    static void upgrade(Context c) {
        SharedPreferences p = sp(c);
        SharedPreferences.Editor e = p.edit().putLong("since", System.currentTimeMillis())
                .remove("pauseUntil").remove("travel");
        String json = p.getString("modes", null);
        if (json != null) {
            // An app you had set to "opens normally" was simply missing from the list.
            Map<String, Integer> m = parseModes(json);
            for (String k : DEFAULT_MODES.keySet()) if (!k.equals(LINKEDIN)) m.putIfAbsent(k, OFF);
            e.putString("modes", new JSONObject(m).toString());
        }
        StringBuilder vips = new StringBuilder();
        for (String l : p.getString("vips", "").split("\n")) {
            int comma = l.lastIndexOf(',');
            if (comma <= 0) continue;
            String n = l.substring(comma + 1).trim();
            // These were typed with a country code but without the plus.
            if (!n.isEmpty() && !n.startsWith("+") && !n.startsWith("0")) n = "+" + n;
            vips.append(l, 0, comma).append(", ").append(n).append('\n');
        }
        e.putString("vips", vips.toString().trim());
        String sites = p.getString("sites", null);
        if (sites != null) {
            Set<String> have = new HashSet<>();
            for (String l : sites.split("\n")) have.add(cleanSite(l));
            StringBuilder sb = new StringBuilder(sites.trim());
            for (String d : NEW_SITES.split("\n")) if (have.add(d)) sb.append('\n').append(d);
            e.putString("sites", sb.toString().trim());
        }
        e.apply();
        cache = null;
    }

    static void setFeedMin(Context c, int min) {
        sp(c).edit().putInt("feedMin", min).apply();
        cache = null;
    }

    static void save(Context c, String sites, String instead, int threshold, int waitSec, int feedMin) {
        sp(c).edit()
                .putString("sites", sites.trim())
                .putString("instead", instead.trim())
                .putInt("feedMin", Math.max(0, Math.min(240, feedMin)))
                .putInt("threshold", threshold)
                .putInt("wait", waitSec)
                .apply();
        cache = null;
    }

    static void setMode(Context c, String pkg, int mode) {
        Map<String, Integer> m = new HashMap<>(get(c).modes);
        m.put(pkg, mode); // "opens normally" is saved too, so a default can't bring the gate back
        sp(c).edit().putString("modes", new JSONObject(m).toString()).apply();
        cache = null;
    }

    private static Map<String, Integer> parseModes(String json) {
        Map<String, Integer> m = new HashMap<>();
        if (json == null) return m;
        try {
            JSONObject o = new JSONObject(json);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                m.put(k, o.getInt(k));
            }
        } catch (Exception e) {
            m.clear();
            m.putAll(DEFAULT_MODES);
        }
        return m;
    }

    /** Lowercase, no accents, no emoji or punctuation. "Μιχάλης ❤️" becomes "μιχαλησ". */
    static String norm(CharSequence cs) {
        if (cs == null) return "";
        String s = Normalizer.normalize(cs.toString(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.toLowerCase(Locale.ROOT).replace('ς', 'σ');
        s = s.replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
        return s;
    }

    /** "https://www.Instagram.com/reels/" becomes "instagram.com". */
    static String cleanSite(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int cut = indexOfAny(s, "/?#: ");
        if (cut >= 0) s = s.substring(0, cut);
        if (s.startsWith("www.")) s = s.substring(4);
        if (s.startsWith("m.") && s.indexOf('.', 2) > 0) s = s.substring(2);
        return s;
    }

    private static int indexOfAny(String s, String chars) {
        for (int i = 0; i < s.length(); i++) {
            if (chars.indexOf(s.charAt(i)) >= 0) return i;
        }
        return -1;
    }

    private Config() {}
}
