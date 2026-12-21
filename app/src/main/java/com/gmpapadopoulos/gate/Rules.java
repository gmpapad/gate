package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.IsoFields;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** The daily rules: night lock, morning ritual, loop cooldown, wind-down grayscale. */
final class Rules {

    static final String NIGHT = "night";
    static final String MORNING = "morning";
    static final String COOLDOWN = "cooldown";

    static final int NIGHT_START = 3;
    static final int NIGHT_END = 7;
    static final int GRAY_START = 23;
    /** Grey screen ends at 08:30, minutes after midnight. */
    static final int GRAY_END_MIN = 8 * 60 + 30;
    static final int NIGHT_WORDS = 150;
    static final int MORNING_WORDS = 120;
    static final int MEDITATION_MS = 7 * 60_000;
    static final int COOLDOWN_MIN = 3;
    static final long COOLDOWN_MS = COOLDOWN_MIN * 60_000L;

    // ---- Rapid use: 5 launches of restricted apps within 3 minutes start a 3 minute cooldown.

    static final int LOOP_LAUNCHES = 5;
    static final long LOOP_WINDOW_MS = 3 * 60_000L;

    /** Counts one launch and returns how many fall in the last 3 minutes, this one included. */
    static int recordLaunch(Context c) {
        long now = android.os.SystemClock.elapsedRealtime();
        SharedPreferences p = st(c);
        String saved = p.getInt("launchBoot", -2) == bootCount(c) ? p.getString("launches", "") : "";
        String next = append(saved, now, LOOP_WINDOW_MS);
        int n = countIn(next, now, LOOP_WINDOW_MS);
        p.edit().putInt("launchBoot", bootCount(c))
                .putString("launches", n >= LOOP_LAUNCHES ? "" : next).apply();
        return n;
    }

    /** How many comma-separated times fall within the window before now. Junk is skipped. */
    static int countIn(String saved, long now, long window) {
        int n = 0;
        if (saved == null || saved.isEmpty()) return 0;
        for (String part : saved.split(",")) {
            try {
                long t = Long.parseLong(part);
                if (now - t >= 0 && now - t < window) n++;
            } catch (NumberFormatException ignored) {
            }
        }
        return n;
    }

    /** Adds now and drops times that fell out of the window. */
    static String append(String saved, long now, long window) {
        StringBuilder b = new StringBuilder();
        if (saved != null && !saved.isEmpty()) {
            for (String part : saved.split(",")) {
                try {
                    long t = Long.parseLong(part);
                    if (now - t >= 0 && now - t < window) b.append(t).append(',');
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return b.append(now).toString();
    }

    static SharedPreferences st(Context c) {
        return c.getApplicationContext().getSharedPreferences("state", Context.MODE_PRIVATE);
    }

    /** First run: don't ask for a morning ritual on the day Gate is installed. */
    static void init(Context c) {
        SharedPreferences s = st(c);
        if (!s.getBoolean("init", false)) {
            s.edit().putBoolean("init", true).putString("morningDone", today()).apply();
        }
    }

    static String today() {
        return LocalDate.now().toString();
    }

    static String weekKey() {
        LocalDate d = LocalDate.now();
        return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    static int hour() {
        return LocalTime.now().getHour();
    }

    static boolean nightAt(int hour) {
        return hour >= NIGHT_START && hour < NIGHT_END;
    }

    static boolean nightWindow() {
        return nightAt(hour());
    }

    /** Grey from 23:00 until 08:30. */
    static boolean grayAt(int minuteOfDay) {
        return minuteOfDay >= GRAY_START * 60 || minuteOfDay < GRAY_END_MIN;
    }

    static boolean grayWindow() {
        LocalTime t = LocalTime.now();
        return grayAt(t.getHour() * 60 + t.getMinute());
    }

    static boolean nightActive(Context c) {
        return Config.get(c).nightOn && nightWindow()
                && !today().equals(st(c).getString("nightOverride", ""));
    }

    static boolean morningActive(Context c) {
        return Config.get(c).morningOn && hour() >= NIGHT_END
                && !today().equals(st(c).getString("morningDone", ""));
    }

    static long cooldownLeft(Context c) {
        SharedPreferences p = st(c);
        if (p.getLong("cdWall", 0) == 0) return 0;
        return Timed.remaining(p.getInt("cdBoot", -2) == bootCount(c), p.getLong("cdMark", 0),
                COOLDOWN_MS, android.os.SystemClock.elapsedRealtime(),
                p.getLong("cdWall", 0), System.currentTimeMillis());
    }

    static boolean cooldownActive(Context c) {
        return cooldownLeft(c) > 0;
    }

    static long cooldownUntil(Context c) {
        long left = cooldownLeft(c);
        return left > 0 ? System.currentTimeMillis() + left : 0;
    }

    /** Apps that stay open at night: phone, alarms, maps, calendar, camera, wallet, SMS, home screen. */
    static boolean nightSafe(Context c, String pkg) {
        if (pkg.equals(c.getPackageName())) return true;
        Config.Snapshot s = Config.get(c);
        return Config.SURVIVAL.contains(pkg) || s.mode(pkg) == Config.ALWAYS;
    }

    /** During the morning ritual and a loop cooldown, Settings is open too. */
    static boolean daySafe(Context c, String pkg) {
        return nightSafe(c, pkg) || Config.NEVER_GATE.contains(pkg);
    }

    /** Which rule, if any, stands in front of this app right now. */
    static String blockFor(Context c, String pkg) {
        if (pkg == null || emergencyActive(c)) return null;
        return pick(nightActive(c), cooldownActive(c), morningActive(c),
                nightSafe(c, pkg), daySafe(c, pkg));
    }

    /** Which rule wins when several apply: night first, then a break, then the morning ritual. */
    static String pick(boolean night, boolean cooldown, boolean morning,
                       boolean nightSafe, boolean daySafe) {
        if (night && !nightSafe) return NIGHT;
        if (cooldown && !daySafe) return COOLDOWN;
        if (morning && !daySafe) return MORNING;
        return null;
    }

    /** One visit to a messaging app lasts this long, then the app closes. */
    static final long VISIT_MS = 3 * 60_000L;
    /** After a visit the app stays shut for this long. Calls still ring through. */
    static final long VISIT_LOCK_MS = 10 * 60_000L;
    /** Waiting time before settings open inside the protected hours, and how long they stay open. */
    static final long SETTINGS_WAIT_MS = 10 * 60_000L;
    static final long SETTINGS_OPEN_MS = 5 * 60_000L;

    /** Late evening, night, morning ritual hours, or a break: Gate guards itself. */
    // ---- Study focus: feeds and videos shut, messages only when someone writes or calls, quiet on.

    static final long FOCUS_MS = 50 * 60_000L;

    static void startFocus(Context c) {
        long now = System.currentTimeMillis();
        st(c).edit().putLong("focMark", android.os.SystemClock.elapsedRealtime())
                .putInt("focBoot", bootCount(c)).putLong("focWall", now + FOCUS_MS).apply();
        markEscape(c, FOCUS_MS);
        GateLog.add(c, GateLog.FOCUS, "Study focus", null, 50);
    }

    static long focusLeft(Context c) {
        if (emergencyActive(c)) return 0;
        android.content.SharedPreferences p = st(c);
        if (p.getLong("focWall", 0) == 0) return 0;
        return Timed.remaining(p.getInt("focBoot", -2) == bootCount(c), p.getLong("focMark", 0),
                FOCUS_MS, android.os.SystemClock.elapsedRealtime(),
                p.getLong("focWall", 0), System.currentTimeMillis());
    }

    /** Quiet from 23:00 to 07:00. */
    static boolean nightQuietAt(int minuteOfDay) {
        return minuteOfDay >= 23 * 60 || minuteOfDay < 7 * 60;
    }

    static int minuteOfDay() {
        java.time.LocalTime t = java.time.LocalTime.now();
        return t.getHour() * 60 + t.getMinute();
    }

    static boolean protectedNow(Context c) {
        return grayWindow() || nightWindow() || cooldownActive(c);
    }

    static int bootCount(Context c) {
        try {
            return android.provider.Settings.Global.getInt(c.getContentResolver(), "boot_count", -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * A visit ends: that app's messages so far count as seen, and every messaging app shuts for
     * 10 minutes together, so hopping from WhatsApp to Messenger gets no extra time. The attention
     * sinks shut with them, so the craving can't move on to Instagram instead.
     */
    static void markVisitEnd(Context c, String pkg, long now) {
        android.content.SharedPreferences.Editor e = st(c).edit().putLong("visitEnd_" + pkg, now);
        long mark = android.os.SystemClock.elapsedRealtime();
        int boot = bootCount(c);
        for (String m : Config.MESSAGING) {
            e.putLong("lockMark_" + m, mark).putInt("lockBoot_" + m, boot)
                    .putLong("lockWall_" + m, now + VISIT_LOCK_MS);
        }
        e.apply();
        markEscape(c, VISIT_LOCK_MS);
    }

    // ---- Messaging: open freely, but a 4th open within 10 minutes shuts that app for 20.

    static final int MSG_OPENS = 3;
    static final long MSG_WINDOW_MS = 10 * 60_000L;
    static final long MSG_LOCK_MS = 20 * 60_000L;

    /** Opens of this app in the last 10 minutes, kept across restarts. Monotonic clock within a boot. */
    static int recentOpens(String saved, long now) {
        return countIn(saved, now, MSG_WINDOW_MS);
    }

    static String addOpen(String saved, long now) {
        return append(saved, now, MSG_WINDOW_MS);
    }

    /** Counts this open. Returns true if it is allowed, false if it was one too many. */
    static boolean countMessagingOpen(Context c, String pkg) {
        long now = android.os.SystemClock.elapsedRealtime();
        android.content.SharedPreferences p = st(c);
        String saved = p.getInt("opensBoot", -2) == bootCount(c) ? p.getString("opens_" + pkg, "") : "";
        if (recentOpens(saved, now) >= MSG_OPENS) {
            lockMessaging(c, pkg);
            return false;
        }
        p.edit().putInt("opensBoot", bootCount(c)).putString("opens_" + pkg, addOpen(saved, now)).apply();
        return true;
    }

    static void lockMessaging(Context c, String pkg) {
        long now = System.currentTimeMillis();
        st(c).edit().putLong("mlMark_" + pkg, android.os.SystemClock.elapsedRealtime())
                .putInt("mlBoot_" + pkg, bootCount(c)).putLong("mlWall_" + pkg, now + MSG_LOCK_MS)
                .putString("opens_" + pkg, "").apply();
        markEscape(c, MSG_LOCK_MS);
    }

    static long messagingLockLeft(Context c, String pkg) {
        android.content.SharedPreferences p = st(c);
        if (p.getLong("mlWall_" + pkg, 0) == 0) return 0;
        return Timed.remaining(p.getInt("mlBoot_" + pkg, -2) == bootCount(c), p.getLong("mlMark_" + pkg, 0),
                MSG_LOCK_MS, android.os.SystemClock.elapsedRealtime(),
                p.getLong("mlWall_" + pkg, 0), System.currentTimeMillis());
    }

    // ---- Escape lock: when one exit closes, the others close with it.

    static final long ESCAPE_MS = 10 * 60_000L;

    /** Shut the attention sinks for this long, unless they're already shut for longer. */
    static void markEscape(Context c, long ms) {
        if (emergencyActive(c)) return;
        if (escapeLeft(c) >= ms) return;
        long now = System.currentTimeMillis();
        st(c).edit().putLong("escMark", android.os.SystemClock.elapsedRealtime())
                .putInt("escBoot", bootCount(c)).putLong("escDur", ms)
                .putLong("escWall", now + ms).apply();
    }

    static long escapeLeft(Context c) {
        android.content.SharedPreferences p = st(c);
        return Timed.remaining(p.getInt("escBoot", -2) == bootCount(c), p.getLong("escMark", 0),
                p.getLong("escDur", 0), android.os.SystemClock.elapsedRealtime(),
                p.getLong("escWall", 0), System.currentTimeMillis());
    }

    /** Why an attention sink is shut right now, or null when its usual gate applies. */
    static String sinkShut(Context c) {
        if (emergencyActive(c)) return null;
        long left = escapeLeft(c);
        return sinkReason(left, protectedNow(c));
    }

    static String sinkReason(long escapeLeftMs, boolean protectedHours) {
        if (protectedHours) return "Feeds and videos are shut until 08:30.";
        if (escapeLeftMs > 0) {
            long min = (escapeLeftMs + 59_999) / 60_000;
            return "Messages are shut for a while, so the other exits are shut too, for " + min + " more min.";
        }
        return null;
    }

    // ---- Writing first: a few deliberate visits a day without anyone having written.

    static final int WRITE_FIRST_PER_DAY = 3;

    static int writeFirstLeft(Context c) {
        if (protectedNow(c) || focusLeft(c) > 0) return 0;
        int used = today().equals(st(c).getString("wfDay", "")) ? st(c).getInt("wfUsed", 0) : 0;
        return Math.max(0, WRITE_FIRST_PER_DAY - used);
    }

    static void useWriteFirst(Context c) {
        int used = today().equals(st(c).getString("wfDay", "")) ? st(c).getInt("wfUsed", 0) : 0;
        st(c).edit().putString("wfDay", today()).putInt("wfUsed", used + 1).apply();
    }

    /** Milliseconds this messaging app stays shut after a visit. */
    static long visitLockLeft(Context c, String pkg) {
        android.content.SharedPreferences p = st(c);
        return Timed.remaining(p.getInt("lockBoot_" + pkg, -2) == bootCount(c),
                p.getLong("lockMark_" + pkg, 0), VISIT_LOCK_MS,
                android.os.SystemClock.elapsedRealtime(),
                p.getLong("lockWall_" + pkg, 0), System.currentTimeMillis());
    }

    // The visit in progress is saved, so a restart of Gate can't make it vanish.
    static void saveVisit(Context c, String pkg, long leftMs) {
        long now = System.currentTimeMillis();
        st(c).edit().putString("visitPkg", pkg)
                .putLong("visitMark", android.os.SystemClock.elapsedRealtime())
                .putInt("visitBoot", bootCount(c))
                .putLong("visitWall", now + leftMs)
                .putLong("visitDur", leftMs).apply();
    }

    static void clearVisit(Context c) {
        st(c).edit().remove("visitPkg").apply();
    }

    /** {package, millisecondsLeft} of a visit saved before a restart, or null. */
    static Object[] restoreVisit(Context c) {
        android.content.SharedPreferences p = st(c);
        String pkg = p.getString("visitPkg", null);
        if (pkg == null) return null;
        long left = Timed.remaining(p.getInt("visitBoot", -2) == bootCount(c),
                p.getLong("visitMark", 0), p.getLong("visitDur", 0),
                android.os.SystemClock.elapsedRealtime(),
                p.getLong("visitWall", 0), System.currentTimeMillis());
        return new Object[]{pkg, left};
    }

    // Emergency exit: Gate's rules are off until this time. Always logged.
    static boolean emergencyActive(Context c) {
        return System.currentTimeMillis() < st(c).getLong("emergencyUntil", 0);
    }

    static final long EMERGENCY_MS = 30 * 60_000L;

    static void startEmergency(Context c) {
        long now = System.currentTimeMillis();
        android.content.SharedPreferences.Editor e = st(c).edit();
        e.putLong("emergencyUntil", now + EMERGENCY_MS);
        e.putLong("cooldownUntil", 0).putLong("cdWall", 0);
        for (String m : Config.MESSAGING) e.putLong("lockWall_" + m, 0).putLong("lockMark_" + m, 0);
        e.putLong("escWall", 0).putLong("escDur", 0).putLong("focWall", 0);
        for (String m : Config.MESSAGING) e.putLong("mlWall_" + m, 0).putLong("mlMark_" + m, 0);
        e.putString("nightOverride", today());
        e.putString("morningDone", today());
        e.putLong("setOpenAt", now).putLong("setOpenUntil", now + SETTINGS_OPEN_MS);
        e.apply();
        GateLog.add(c, GateLog.EMERGENCY, "Emergency exit", null, 30);
    }

    static long visitEndedAt(Context c, String pkg) {
        return st(c).getLong("visitEnd_" + pkg, 0);
    }

    /** True while Gate's own settings are closed: protected hours, and no unlock in progress. */
    static boolean settingsLocked(Context c, long now) {
        if (!protectedNow(c)) return false;
        return !settingsOpenAt(st(c).getLong("setOpenAt", 0), st(c).getLong("setOpenUntil", 0), now);
    }

    static boolean settingsOpenAt(long openAt, long openUntil, long now) {
        return openAt > 0 && now >= openAt && now < openUntil;
    }

    static long settingsOpensAt(Context c) {
        long at = st(c).getLong("setOpenAt", 0);
        return at > System.currentTimeMillis() ? at : 0;
    }

    static void requestSettingsUnlock(Context c) {
        long now = System.currentTimeMillis();
        if (settingsOpensAt(c) > 0) return; // already waiting
        st(c).edit().putLong("setOpenAt", now + SETTINGS_WAIT_MS)
                .putLong("setOpenUntil", now + SETTINGS_WAIT_MS + SETTINGS_OPEN_MS).apply();
    }

    static void markNightOverride(Context c) {
        st(c).edit().putString("nightOverride", today()).apply();
    }

    static void markMorningDone(Context c) {
        st(c).edit().putString("morningDone", today()).apply();
    }

    static boolean canSkip(Context c) {
        return !weekKey().equals(st(c).getString("skipWeek", ""));
    }

    static void useSkip(Context c) {
        st(c).edit().putString("skipWeek", weekKey()).putString("morningDone", today()).apply();
    }

    static void startCooldown(Context c) {
        st(c).edit().putLong("cdMark", android.os.SystemClock.elapsedRealtime())
                .putInt("cdBoot", bootCount(c))
                .putLong("cdWall", System.currentTimeMillis() + COOLDOWN_MS).apply();
    }

    /**
     * Counts words of three letters or more. Each distinct word counts at most three times,
     * so typing "aaa aaa aaa" for two minutes doesn't get you through.
     */
    static int words(CharSequence text) {
        if (text == null) return 0;
        Map<String, Integer> seen = new HashMap<>();
        int n = 0;
        for (String w : text.toString().toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() < 3) continue;
            int k = seen.merge(w, 1, Integer::sum);
            if (k <= 3) n++;
        }
        return n;
    }

    /** Whether the screen should be grey right now. Used by the service and by the repair alarm. */
    static boolean grayWanted(Context c) {
        return Config.get(c).grayOn && grayWindow() && !emergencyActive(c);
    }

    /** Plain word count for the journal: every word counts, in any language. */
    static int journalWords(CharSequence text) {
        if (text == null) return 0;
        int n = 0;
        for (String w : text.toString().trim().split("\\s+")) {
            if (w.codePoints().anyMatch(Character::isLetterOrDigit)) n++;
        }
        return n;
    }

    private Rules() {}
}
