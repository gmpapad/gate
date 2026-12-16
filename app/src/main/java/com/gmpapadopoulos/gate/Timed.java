package com.gmpapadopoulos.gate;

/**
 * How much of a timed stretch is left. Within one boot the monotonic clock decides, so changing
 * the phone's clock changes nothing. After a reboot the monotonic clock starts over, so the wall
 * clock is used instead, capped at the original length, so a restart never hands out a fresh one.
 */
final class Timed {

    static long remaining(boolean sameBoot, long markElapsed, long durMs,
                          long nowElapsed, long wallEnd, long nowWall) {
        if (durMs <= 0) return 0;
        if (sameBoot) {
            long used = nowElapsed - markElapsed;
            if (used < 0) return 0;
            return Math.max(0, durMs - used);
        }
        return Math.max(0, Math.min(durMs, wallEnd - nowWall));
    }

    private Timed() {}
}
