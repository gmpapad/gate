package com.gmpapadopoulos.gate;

/**
 * Feeds get heavier the longer you scroll. After each swipe the next one has to wait a moment, and
 * that moment grows. Compared with simply locking the app, this kept people away longer, and they
 * switched it off less often.
 */
final class Drag {

    private static final long FREE_MS = 3 * 60_000L;
    private static final long FIRST_MS = 400;
    private static final long MORE_PER_MIN_MS = 200;
    private static final long MOST_MS = 1_500;
    /** Between two waits touches always work, also in a page that moves by itself. */
    static final long GAP_MS = 700;

    /** How long the next swipe has to wait after this much time in the feed. */
    static long after(long inFeedMs) {
        if (inFeedMs < FREE_MS) return 0;
        return Math.min(MOST_MS, FIRST_MS + (inFeedMs - FREE_MS) * MORE_PER_MIN_MS / 60_000);
    }

    private Drag() {}
}
