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

    /** Which time to use. All inputs are given, so this can be tested. */
    static long pick(boolean auto, long system, long elapsed, boolean sameBoot,
                     long savedOffset, long manualForMs) {
        if (auto || !sameBoot || savedOffset == 0 || manualForMs > BELIEVE_AFTER_MS) return system;
        return elapsed + savedOffset;
    }

    static long now() {
        long system = System.currentTimeMillis();
        if (App.ctx == null) return system;
        try {
            long elapsed = SystemClock.elapsedRealtime();
            boolean auto = flag("auto_time");
            SharedPreferences st = Rules.st(App.ctx);
            boolean sameBoot = st.getInt("clkBoot", -2) == Rules.bootCount(App.ctx);
            long offset = st.getLong("clkOffset", 0);
            if (auto) {
                if (!sameBoot || Math.abs(system - elapsed - offset) > 30_000 || st.contains("clkManual")) {
                    st.edit().putInt("clkBoot", Rules.bootCount(App.ctx))
                            .putLong("clkOffset", system - elapsed).remove("clkManual").apply();
                }
                return system;
            }
            long since = st.getLong("clkManual", -1);
            if (since < 0) {
                since = elapsed;
                st.edit().putLong("clkManual", elapsed).apply();
                Diag.log(App.ctx, "The clock is set by hand, so Gate keeps its own time for a day");
            }
            return pick(false, system, elapsed, sameBoot, offset, elapsed - since);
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
            if (now.getId().equals(saved)) return now;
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
