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

/** Settings, kept in SharedPreferences and cached in memory. */
final class Config {

    static final int OFF = 0;
    static final int WAIT = 1;
    static final int PEOPLE = 2;
    /** Opens freely, even at night (banking, transport, anything you might need at 5 a.m.). */
    static final int ALWAYS = 3;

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
    }

    static final String DEFAULT_SITES = "instagram.com\nyoutube.com\nyoutu.be\nvinted\ntemu";

    /** Apps where "only when someone wrote" makes sense. Call screens in these always pass. */
    static final Set<String> MESSAGING = new HashSet<>(Arrays.asList(
            "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "org.telegram.messenger",
            "org.thoughtcrime.securesms", "com.tencent.mm", "com.google.android.apps.messaging",
            "com.viber.voip", "com.discord"));

    /** Never put a gate in front of these. */
    static final Set<String> NEVER_GATE = new HashSet<>(Arrays.asList(
            "com.android.settings", "com.google.android.dialer", "com.android.dialer",
            "com.google.android.apps.nexuslauncher", "com.android.launcher3",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.android.emergency", "com.google.android.apps.safetyhub"));

    /** Open during the night lock, the morning ritual and a loop cooldown. */
    static final Set<String> SURVIVAL = new HashSet<>(Arrays.asList(
            "com.google.android.dialer", "com.android.dialer", "com.google.android.contacts",
            "com.google.android.deskclock", "com.android.deskclock",
            "com.google.android.calendar", "com.google.android.apps.maps",
            "com.google.android.GoogleCamera", "com.google.android.apps.walletnfcrel",
            "com.google.android.apps.messaging", "com.google.android.apps.authenticator2",
            "com.google.android.calculator", "com.x8bit.bitwarden", "com.onepassword.android",
            "com.google.android.apps.nexuslauncher", "com.android.launcher3",
            "com.android.emergency", "com.google.android.apps.safetyhub",
            "com.google.android.apps.photos",
            // Writing and filing apps: notes, docs, files. Not social, so they stay open on a break.
            "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs.editors.sheets",
            "com.google.android.apps.docs.editors.slides", "com.google.android.apps.docs",
            "com.google.android.keep", "com.google.android.apps.nbu.files",
            "com.android.camera2", "com.google.android.apps.tasks",
            "com.calm.android", "com.calm.evexia"));

    /** Buttons on the break screen: label, then the first installed package wins. */
    static final String[][] QUICK = {
            {"Phone", "com.google.android.dialer", "com.android.dialer"},
            {"Camera", "com.google.android.GoogleCamera", "com.android.camera2"},
            {"Maps", "com.google.android.apps.maps"},
            {"Docs", "com.google.android.apps.docs.editors.docs"},
            {"Keep", "com.google.android.keep"},
    };

    /** Windows from these don't count as leaving the app you were in (share sheets, pickers, keyboard). */
    static final Set<String> PASS_THROUGH = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.android.intentresolver",
            "com.google.android.gms", "com.google.android.providers.media.module",
            "com.android.providers.media.module", "com.google.android.documentsui",
            "com.android.documentsui", "com.google.android.permissioncontroller",
            "com.android.permissioncontroller", "com.google.android.inputmethod.latin"));

    static final class Snapshot {
        Map<String, Integer> modes;
        List<String> people;
        List<String> sites;
        int threshold;
        int waitSec;
        boolean travel;
        long pauseUntil;
        boolean nightOn;
        boolean morningOn;
        boolean loopOn;
        boolean grayOn;
        /** Home-screen shortcuts: {name, digits}. */
        List<String[]> vips;

        int mode(String pkg) {
            Integer m = modes.get(pkg);
            return m == null ? OFF : m;
        }

        boolean paused() {
            return System.currentTimeMillis() < pauseUntil;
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
        s.travel = p.getBoolean("travel", false);
        s.pauseUntil = p.getLong("pauseUntil", 0);
        s.nightOn = p.getBoolean("nightOn", true);
        s.morningOn = p.getBoolean("morningOn", true);
        s.loopOn = p.getBoolean("loopOn", true);
        s.grayOn = p.getBoolean("grayOn", true);
        s.vips = new ArrayList<>();
        for (String line : p.getString("vips", "").split("\n")) {
            int comma = line.lastIndexOf(',');
            if (comma <= 0) continue;
            String name = line.substring(0, comma).trim();
            String digits = line.substring(comma + 1).replaceAll("[^0-9]", "");
            if (!name.isEmpty() && digits.length() >= 6) s.vips.add(new String[]{name, digits});
        }
        cache = s;
        return s;
    }

    static String peopleRaw(Context c) { return sp(c).getString("people", ""); }

    static String sitesRaw(Context c) { return sp(c).getString("sites", DEFAULT_SITES); }

    static String vipsRaw(Context c) { return sp(c).getString("vips", ""); }

    /**
     * One list for the settings screen. A line is "Name" or "Name, number". People with a number
     * also get a button that opens their chat; every name unlocks WhatsApp and Messenger when
     * that person writes.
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
            String digits = comma > 0 ? t.substring(comma + 1).replaceAll("[^0-9]", "") : "";
            if (name.isEmpty()) continue;
            names.append(name).append('\n');
            if (digits.length() >= 6) vips.append(name).append(", ").append(digits).append('\n');
        }
        sp(c).edit().putString("people", names.toString().trim())
                .putString("vips", vips.toString().trim()).apply();
        cache = null;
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

    static void setVips(Context c, String raw) {
        sp(c).edit().putString("vips", raw.trim()).apply();
        cache = null;
    }

    static void setFlag(Context c, String key, boolean on) {
        sp(c).edit().putBoolean(key, on).apply();
        cache = null;
    }

    static void save(Context c, String people, String sites, int threshold, int waitSec) {
        sp(c).edit()
                .putString("people", people.trim())
                .putString("sites", sites.trim())
                .putInt("threshold", threshold)
                .putInt("wait", waitSec)
                .apply();
        cache = null;
    }

    static void setTravel(Context c, boolean on) {
        sp(c).edit().putBoolean("travel", on).apply();
        cache = null;
    }

    static void setPauseUntil(Context c, long until) {
        sp(c).edit().putLong("pauseUntil", until).apply();
        cache = null;
    }

    static void setMode(Context c, String pkg, int mode) {
        Map<String, Integer> m = new HashMap<>(get(c).modes);
        if (mode == OFF) m.remove(pkg);
        else m.put(pkg, mode);
        sp(c).edit().putString("modes", new JSONObject(m).toString()).apply();
        cache = null;
    }

    private static Map<String, Integer> parseModes(String json) {
        Map<String, Integer> m = new HashMap<>();
        if (json == null) {
            m.putAll(DEFAULT_MODES);
            return m;
        }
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
