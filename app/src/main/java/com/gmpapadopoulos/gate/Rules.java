package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** The numbers and time windows behind the rules, and what is in force right now. */
final class Rules {

    static final int NIGHT_START = 3 * 60;
    static final int NIGHT_END = 7 * 60;
    static final int EVENING = 23 * 60;
    static final int MORNING_OPEN = 8 * 60 + 30;
    static final int NIGHT_WORDS = 150;
    static final int MORNING_WORDS = 120;
    static final int MEDITATION_MS = 5 * 60_000;

    /** The morning begins with this long without the phone. */
    static final int WAKE_MIN = 30;
    static final int WAKE_SKIPS = 3;

    static final int BREAK_MIN = 3;
    /** The third break within an hour is a long one. */
    static final int BREAKS = 3;
    static final long BREAKS_WINDOW_MS = 60 * 60_000L;
    static final int LONG_BREAK_MIN = 20;

    /** Feeds, apps and sites together: three openings are fine, the fourth starts a break. */
    static final int FEED_OPENS = 3;
    static final long FEED_WINDOW_MS = 10 * 60_000L;
    /** Every other app but messages and the basics: the sixth opening within three minutes. */
    static final int LOOP_LAUNCHES = 6;
    static final long LOOP_WINDOW_MS = 3 * 60_000L;

    static final int MSG_OPENS = 3;
    static final long MSG_WINDOW_MS = 10 * 60_000L;
    static final int MSG_LOCK_MIN = 10;

    /** The weekly step down for feeds, and where it ends. */
    static final int TAPER_MIN = 5;
    static final int TAPER_FLOOR = 20;
    static final int RAISE_MIN = 10;

    static final int EMERGENCY_MIN = 30;
    /** After Gate stops you, its settings close for a while, so the urge can't switch it off. */
    static final int STOPPED_MIN = 10;
    static final long SETTINGS_WAIT_MS = 10 * 60_000L;
    static final long SETTINGS_OPEN_MS = 5 * 60_000L;

    static final int TRAVEL_PER_MONTH = 4;
    static final int TRAVEL_PER_14_DAYS = 2;

    static SharedPreferences st(Context c) {
        return c.getApplicationContext().getSharedPreferences("state", Context.MODE_PRIVATE);
    }

    static int bootCount(Context c) {
        try {
            return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** First run: don't ask for a morning ritual on the day Gate is installed. */
    static void init(Context c) {
        if (st(c).getBoolean("init", false)) return;
        st(c).edit().putBoolean("init", true).putString("morningDone", Clock.today()).apply();
    }

    static long minutes(long ms) {
        return (ms + 59_999) / 60_000;
    }

    // ---- Time windows

    static boolean nightAt(int minute) {
        return minute >= NIGHT_START && minute < NIGHT_END;
    }

    /** Grey, and feeds shut: 23:00 to 08:30. */
    static boolean lateAt(int minute) {
        return minute >= EVENING || minute < MORNING_OPEN;
    }

    /** Quiet: 23:00 to 07:00. */
    static boolean quietAt(int minute) {
        return minute >= EVENING || minute < NIGHT_END;
    }

    static boolean late() {
        return lateAt(Clock.minuteOfDay());
    }

    static boolean nightActive(Context c) {
        return Config.get(c).nightOn && nightAt(Clock.minuteOfDay())
                && !Clock.today().equals(st(c).getString("nightOverride", ""));
    }

    static boolean morningActive(Context c) {
        return Config.get(c).morningOn && Clock.minuteOfDay() >= NIGHT_END
                && !Clock.today().equals(st(c).getString("morningDone", ""));
    }

    static boolean greyWanted(Context c) {
        return Config.get(c).grayOn && late() || Locks.on(c, Locks.GREY_TEST);
    }

    static boolean quietWanted(Context c) {
        return !Locks.on(c, Locks.EMERGENCY)
                && (Config.get(c).quietOn && quietAt(Clock.minuteOfDay()) || Locks.on(c, Locks.FOCUS));
    }

    // ---- Counting openings

    /** Notes one opening under this name and returns how many fall in the window, this one included. */
    static int count(Context c, String name, long window, int resetAt) {
        long now = SystemClock.elapsedRealtime();
        String next = append(history(c, name), now, window);
        int n = countIn(next, now, window);
        st(c).edit().putInt("openBoot_" + name, bootCount(c))
                .putString("open_" + name, n >= resetAt ? "" : next).apply();
        return n;
    }

    private static String history(Context c, String name) {
        SharedPreferences p = st(c);
        return p.getInt("openBoot_" + name, -2) == bootCount(c) ? p.getString("open_" + name, "") : "";
    }

    static int countIn(String saved, long now, long window) {
        int n = 0;
        if (saved == null || saved.isEmpty()) return 0;
        for (String part : saved.split(",")) {
            try {
                long t = Long.parseLong(part);
                if (now - t >= 0 && now - t < window) n++;
            } catch (NumberFormatException ignored) {
                // skip what isn't a time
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
                    // skip what isn't a time
                }
            }
        }
        return b.append(now).toString();
    }

    // ---- Starting things

    /** why: one line for the break screen. Returns how many minutes it takes. */
    static int startBreak(Context c, String why) {
        boolean third = count(c, "breaks", BREAKS_WINDOW_MS, BREAKS) >= BREAKS;
        int min = third ? LONG_BREAK_MIN : BREAK_MIN;
        Locks.start(c, Locks.BREAK, min * 60_000L);
        st(c).edit().putString("breakWhy", third ? "That was the third break within an hour." : why)
                .putInt("breakMin", min).remove("stepsFrom").remove("stepsDone").apply();
        Steps.watch(c);
        return min;
    }

    static boolean longBreak(Context c) {
        return Locks.on(c, Locks.BREAK) && st(c).getInt("breakMin", BREAK_MIN) == LONG_BREAK_MIN;
    }

    static void startFocus(Context c, int minutes) {
        Locks.start(c, Locks.FOCUS, minutes * 60_000L);
        GateLog.add(c, GateLog.FOCUS, "Study focus", null, minutes);
        Modes.apply(c);
        RepairReceiver.arm(c); // so quiet also ends on time with the screen off
    }

    static void shutMessages(Context c, String pkg) {
        Locks.start(c, Locks.MESSAGES + pkg, MSG_LOCK_MIN * 60_000L);
        Locks.extend(c, Locks.FEEDS, MSG_LOCK_MIN * 60_000L);
    }

    static int exitsToday(Context c) {
        return Clock.today().equals(st(c).getString("exitDay", "")) ? st(c).getInt("exits", 0) : 0;
    }

    /** Seconds to wait for the emergency exit: a minute, then five, then ten. It always opens. */
    static int exitWait(int usedToday) {
        return usedToday == 0 ? 60 : usedToday == 1 ? 300 : 600;
    }

    /** In the morning's half hour it is always the long one, or it would be a free early start. */
    static int exitWait(Context c) {
        return morningActive(c) && !wakeOver(c) ? 600 : exitWait(exitsToday(c));
    }

    static void startEmergency(Context c) {
        Locks.start(c, Locks.EMERGENCY, EMERGENCY_MIN * 60_000L);
        Locks.clear(c, Locks.BREAK);
        Locks.clear(c, Locks.FOCUS);
        for (String m : Config.MESSAGING) Locks.clear(c, Locks.MESSAGES + m);
        st(c).edit().putString("exitDay", Clock.today()).putInt("exits", exitsToday(c) + 1).apply();
        GateLog.add(c, GateLog.EMERGENCY, "Emergency exit", null, EMERGENCY_MIN);
        Modes.apply(c);
    }

    // ---- Feeds: an allowance per day, and moments when they are shut

    static long feedLeft(Context c) {
        long left = Config.get(c).feedMin * 60_000L - Stats.today(c, Stats.FEEDS);
        return left < 30_000 ? 0 : left; // a last few seconds aren't worth asking about
    }

    /** Why feeds are shut right now, or null when the gate can open them. */
    static String feedShut(Context c) {
        return feedShut(Locks.left(c, Locks.FOCUS), late(), feedLeft(c), Config.get(c).feedMin,
                Locks.left(c, Locks.FEEDS));
    }

    static String feedShut(long focus, boolean late, long left, int allowance, long messages) {
        if (focus > 0) return "Study focus, " + minutes(focus) + " min left.";
        if (late) return "Feeds are shut from 23:00 to 08:30.";
        if (left <= 0) {
            return allowance == 0 ? "Feeds are switched off in Gate's settings."
                    : "Today's " + allowance + " minutes of feeds are used. They open again tomorrow at 08:30.";
        }
        if (messages > 0) {
            return "Messages are shut for a while, and feeds with them. " + minutes(messages) + " min left.";
        }
        return null;
    }

    // ---- Gate's own settings

    /** Moments when Gate protects itself: late hours, any lock, and just after it stopped you. */
    static boolean guarded(Context c) {
        if (late() || morningActive(c) || Locks.on(c, Locks.BREAK) || Locks.on(c, Locks.FOCUS)
                || Locks.on(c, Locks.FEEDS) || Locks.on(c, Locks.STOPPED)) return true;
        for (String m : Config.MESSAGING) if (Locks.on(c, Locks.MESSAGES + m)) return true;
        return false;
    }

    static boolean settingsClosed(Context c) {
        return guarded(c) && settingsClosedAt(Locks.left(c, Locks.SETTINGS));
    }

    /** One timer covers the wait and the open time after it: open during its last five minutes. */
    static boolean settingsClosedAt(long left) {
        return left == 0 || left > SETTINGS_OPEN_MS;
    }

    static long settingsOpenIn(Context c) {
        return Math.max(0, Locks.left(c, Locks.SETTINGS) - SETTINGS_OPEN_MS);
    }

    static void askSettings(Context c) {
        if (!Locks.on(c, Locks.SETTINGS)) Locks.start(c, Locks.SETTINGS, SETTINGS_WAIT_MS + SETTINGS_OPEN_MS);
    }

    // ---- Travel mode: 24 hours at a time, 4 times a month, at most 2 in any 14 days

    /** Null when travel mode can start on this day, otherwise why not. days = earlier uses. */
    static String travelBlocked(String days, LocalDate day) {
        int month = 0;
        int recent = 0;
        LocalDate oldestRecent = null;
        for (String d : days.split(",")) {
            if (d.isEmpty()) continue;
            LocalDate u = LocalDate.parse(d);
            if (u.getYear() == day.getYear() && u.getMonth() == day.getMonth()) month++;
            if (u.isAfter(day.minusDays(14)) && !u.isAfter(day)) {
                recent++;
                if (oldestRecent == null || u.isBefore(oldestRecent)) oldestRecent = u;
            }
        }
        if (recent >= TRAVEL_PER_14_DAYS) {
            return "Used twice in the last 14 days. Free again on " + oldestRecent.plusDays(14) + ".";
        }
        if (month >= TRAVEL_PER_MONTH) return "Used 4 times this month. Free again next month.";
        return null;
    }

    static String travelBlocked(Context c) {
        return travelBlocked(st(c).getString("travelDays", ""), Clock.day());
    }

    static void startTravel(Context c) {
        String days = st(c).getString("travelDays", "");
        st(c).edit().putString("travelDays", days.isEmpty() ? Clock.today() : days + "," + Clock.today()).apply();
        Locks.start(c, Locks.TRAVEL, 24 * 3600_000L);
    }

    // ---- Night and morning

    static void markNightOverride(Context c) {
        st(c).edit().putString("nightOverride", Clock.today()).apply();
    }

    // The morning starts with half an hour without the phone. The clock starts when you press Start.

    static boolean wakeStarted(Context c) {
        return Clock.today().equals(st(c).getString("wakeDay", ""));
    }

    /** The half hour has passed, was skipped, or isn't wanted. */
    static boolean wakeOver(Context c) {
        return !Config.get(c).wakeOn || journalDone(c)
                || Clock.today().equals(st(c).getString("wakeSkipDay", ""))
                || wakeStarted(c) && !Locks.on(c, Locks.WAKE);
    }

    static void startWake(Context c) {
        if (wakeStarted(c)) return;
        Locks.start(c, Locks.WAKE, WAKE_MIN * 60_000L);
        st(c).edit().putString("wakeDay", Clock.today()).apply();
    }

    static int wakeSkipsLeft(Context c) {
        return week().equals(st(c).getString("wakeSkipWeek", ""))
                ? Math.max(0, WAKE_SKIPS - st(c).getInt("wakeSkips", 0)) : WAKE_SKIPS;
    }

    /** False when there was nothing to skip, or nothing left to skip with. */
    static boolean skipWake(Context c) {
        int left = wakeSkipsLeft(c);
        if (left == 0 || wakeOver(c)) return false;
        st(c).edit().putString("wakeSkipWeek", week()).putInt("wakeSkips", WAKE_SKIPS - left + 1)
                .putString("wakeSkipDay", Clock.today()).apply();
        return true;
    }

    /** Today's journal is long enough and saved: the first step of the morning. */
    static boolean journalDone(Context c) {
        return journalWords(st(c).getString("journalSaved_" + Clock.today(), "")) >= MORNING_WORDS;
    }

    static void markMorningDone(Context c) {
        st(c).edit().putString("morningDone", Clock.today()).apply();
    }

    // ---- Less feed time, one step a week

    /** What this week could be, or 0 when there is nothing to ask. */
    static int taperTo(Context c) {
        int now = Config.get(c).feedMin;
        if (now <= TAPER_FLOOR || week().equals(st(c).getString("taperWeek", ""))
                || Stats.average(c, Stats.FEEDS, 0) < 0) return 0;
        return Math.max(TAPER_FLOOR, now - TAPER_MIN);
    }

    static void taperAnswered(Context c) {
        st(c).edit().putString("taperWeek", week()).apply();
    }

    /** The limit goes down at any time, and up by ten minutes once a week. */
    static boolean canRaise(Context c) {
        return !week().equals(st(c).getString("raiseWeek", ""));
    }

    static void raised(Context c) {
        st(c).edit().putString("raiseWeek", week()).apply();
    }

    private static String week() {
        LocalDate d = Clock.day();
        return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    static boolean canSkip(Context c) {
        return !week().equals(st(c).getString("skipWeek", ""));
    }

    static void useSkip(Context c) {
        st(c).edit().putString("skipWeek", week()).putString("morningDone", Clock.today()).apply();
    }

    /** Today's one thing: from the Michalis OS brief, or typed today on Gate's home or in the morning. */
    static String oneThing(Context c) {
        OsDay d = OsDay.today(c);
        if (d != null) return d.outcome;
        return Clock.today().equals(st(c).getString("pDay", "")) ? st(c).getString("p1", "").trim() : "";
    }

    // ---- Counting words

    /**
     * For the night lock: words of three letters or more, each distinct word at most three times,
     * so typing "aaa aaa aaa" for two minutes doesn't get you through.
     */
    static int words(CharSequence text) {
        if (text == null) return 0;
        Map<String, Integer> seen = new HashMap<>();
        int n = 0;
        for (String w : text.toString().toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() < 3) continue;
            if (seen.merge(w, 1, Integer::sum) <= 3) n++;
        }
        return n;
    }

    /** For the journal: every word counts, in any language. */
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
