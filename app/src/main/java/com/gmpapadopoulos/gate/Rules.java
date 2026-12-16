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
    static final int MORNING_WORDS = 200;
    static final int MEDITATION_MS = 7 * 60_000;
    /** Calm and Calm Health. Time spent in either one counts toward the morning ritual. */
    static final String[] CALM_PKGS = {"com.calm.android", "com.calm.evexia"};
    static final int COOLDOWN_MIN = 3;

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

    static String calmPkg(Context c) {
        for (String p : CALM_PKGS) if (Ui.installed(c, p)) return p;
        return null;
    }

    static long calmMs(Context c) {
        return st(c).getLong("calm_" + today(), 0);
    }

    static void addCalm(Context c, long ms) {
        if (ms <= 0) return;
        st(c).edit().putLong("calm_" + today(), calmMs(c) + ms).apply();
    }

    /** Longest stretch one check can add, so a stalled timer can't hand out minutes. */
    static final long CALM_CAP_MS = 120_000;

    /**
     * How much of the time since the mark counts as Calm time. Nothing before 07:00 and nothing
     * while the screen is off with no audio playing.
     */
    static long calmDelta(long markMs, long nowMs, boolean awake, boolean afterSeven) {
        if (markMs <= 0 || !awake || !afterSeven) return 0;
        return Math.max(0, Math.min(nowMs - markMs, CALM_CAP_MS));
    }

    static boolean calmDone(Context c) {
        return calmMs(c) >= MEDITATION_MS;
    }

    static boolean nightActive(Context c) {
        return Config.get(c).nightOn && nightWindow()
                && !today().equals(st(c).getString("nightOverride", ""));
    }

    static boolean morningActive(Context c) {
        return Config.get(c).morningOn && hour() >= NIGHT_END
                && !today().equals(st(c).getString("morningDone", ""));
    }

    static boolean cooldownActive(Context c) {
        return System.currentTimeMillis() < st(c).getLong("cooldownUntil", 0);
    }

    static long cooldownUntil(Context c) {
        return st(c).getLong("cooldownUntil", 0);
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
        if (pkg == null) return null;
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
    static boolean protectedNow(Context c) {
        return grayWindow() || nightWindow() || cooldownActive(c);
    }

    static void markVisitEnd(Context c, String pkg, long now) {
        st(c).edit().putLong("visitEnd_" + pkg, now)
                .putLong("visitLock_" + pkg, now + VISIT_LOCK_MS).apply();
    }

    static long visitEndedAt(Context c, String pkg) {
        return st(c).getLong("visitEnd_" + pkg, 0);
    }

    static long visitLockedUntil(Context c, String pkg) {
        return st(c).getLong("visitLock_" + pkg, 0);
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
        st(c).edit().putLong("cooldownUntil", System.currentTimeMillis() + COOLDOWN_MIN * 60_000L).apply();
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

    private Rules() {}
}
