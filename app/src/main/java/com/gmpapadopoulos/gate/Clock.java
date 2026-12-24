package com.gmpapadopoulos.gate;

import android.content.ContentResolver;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * The time Gate goes by. While Android sets the clock itself, that is simply the phone's clock.
 * When the clock or time zone is changed by hand, Gate keeps counting from the last automatic time
 * for a day before it believes the change. So moving the clock to 07:00 doesn't end the night.
 */
final class Clock {

    private static final long BELIEVE_AFTER_MS = 24 * 3600_000L;

    /** Differences up to this are drift, not a changed clock. */
    private static final long DRIFT_MS = 2 * 60_000L;

    /**
     * Which time to use. expected is the last trusted time plus what has passed since on the
     * phone's internal timer. All inputs are given, so this can be tested.
     */
    static long pick(boolean auto, long system, long expected, long changedForMs) {
        if (auto || Math.abs(system - expected) <= DRIFT_MS || changedForMs > BELIEVE_AFTER_MS) return system;
        return expected;
    }

    private static long savedAt = -60_000;

    static long now() {
        long system = System.currentTimeMillis();
        if (App.ctx == null) return system;
        try {
            long elapsed = SystemClock.elapsedRealtime();
            boolean auto = flag("auto_time");
            SharedPreferences st = Rules.st(App.ctx);
            int boot = Rules.bootCount(App.ctx);
            long last = st.getLong("clkLast", 0);
            long offset = st.getLong("clkOffset", 0);
            if (st.getInt("clkBoot", -2) != boot || offset == 0) {
                // After a restart the internal timer starts over. Go on from the last trusted time.
                offset = auto || last == 0 ? system - elapsed : last;
                st.edit().putInt("clkBoot", boot).putLong("clkOffset", offset).remove("clkManual").apply();
            }
            long expected = elapsed + offset;
            long since = st.getLong("clkManual", -1);
            long now = pick(auto, system, expected, since < 0 ? 0 : elapsed - since);
            if (now == system) {
                if (since >= 0 || Math.abs(system - expected) > 30_000) {
                    st.edit().putLong("clkOffset", system - elapsed).remove("clkManual").apply();
                }
            } else if (since < 0) {
                st.edit().putLong("clkManual", elapsed).apply();
                Diag.log(App.ctx, "The clock was changed by hand, so Gate keeps its own time for a day");
            }
            if (elapsed - savedAt >= 60_000) {
                savedAt = elapsed;
                st.edit().putLong("clkLast", now).apply();
            }
            return now;
        } catch (Throwable t) {
            return system;
        }
    }

    static ZoneId zone() {
        ZoneId now = ZoneId.systemDefault();
        if (App.ctx == null) return now;
        try {
            SharedPreferences st = Rules.st(App.ctx);
            String saved = st.getString("clkZone", "");
            if (flag("auto_time_zone") || saved.isEmpty()) {
                if (!now.getId().equals(saved)) st.edit().putString("clkZone", now.getId()).remove("clkZoneManual").apply();
                return now;
            }
            if (now.getId().equals(saved)) {
                if (st.contains("clkZoneManual")) st.edit().remove("clkZoneManual").apply();
                return now;
            }
            long since = st.getLong("clkZoneManual", 0);
            if (since == 0) st.edit().putLong("clkZoneManual", now()).apply();
            else if (now() - since > BELIEVE_AFTER_MS) {
                st.edit().putString("clkZone", now.getId()).remove("clkZoneManual").apply();
                return now;
            }
            return ZoneId.of(saved);
        } catch (Throwable t) {
            return now;
        }
    }

    private static boolean flag(String key) {
        ContentResolver cr = App.ctx.getContentResolver();
        return Settings.Global.getInt(cr, key, 1) == 1;
    }

    static LocalDateTime local() {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(now()), zone());
    }

    static LocalDate day() {
        return local().toLocalDate();
    }

    static String today() {
        return day().toString();
    }

    static int minuteOfDay() {
        LocalDateTime t = local();
        return t.getHour() * 60 + t.getMinute();
    }

    private Clock() {}
}
