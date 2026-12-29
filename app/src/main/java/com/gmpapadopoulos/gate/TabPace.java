package com.gmpapadopoulos.gate;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * How fast you go through pages in the browser. A new tab counts, and so does a jump to a different
 * site. A tab and the page that loads in it count once, and a redirect counts as nothing. The
 * minute is rolling, so nine tabs at the end of one minute and nine at the start of the next add up.
 */
final class TabPace {

    static final int WARN = 6;
    static final int LIMIT = 10;
    static final long WINDOW_MS = 60_000;
    private static final long NEW_TAB_LOAD_MS = 30_000;
    private static final long REDIRECT_MS = 2_000;

    private final ArrayDeque<Long> times = new ArrayDeque<>();
    private final Map<String, Long> hosts = new HashMap<>();
    private int lastTabs = -1;
    private String lastHost;
    private long lastHostAt = Long.MIN_VALUE / 2;
    private long newTabAt = Long.MIN_VALUE / 2;

    /**
     * Tell it what the toolbar shows. host may be null and tabs may be -1 when they can't be read.
     * Returns the number of openings in the last minute if something new was opened, otherwise 0.
     */
    int see(String host, int tabs, long now) {
        int fresh = 0;
        if (tabs >= 0) {
            if (lastTabs >= 0 && tabs > lastTabs) {
                fresh += Math.min(tabs - lastTabs, 3);
                newTabAt = now;
            }
            lastTabs = tabs;
        }
        if (host != null && !host.isEmpty() && !host.equals(lastHost)) {
            boolean first = lastHost == null;
            boolean loadsNewTab = now - newTabAt < NEW_TAB_LOAD_MS;
            boolean redirect = now - lastHostAt < REDIRECT_MS;
            if (loadsNewTab) newTabAt = Long.MIN_VALUE / 2;
            else if (!first && !redirect && !recent(host, now)) fresh++;
            hosts.put(host, now);
            lastHost = host;
            lastHostAt = now;
        }
        for (int i = 0; i < fresh; i++) times.addLast(now);
        while (!times.isEmpty() && now - times.peekFirst() >= WINDOW_MS) times.removeFirst();
        return fresh > 0 ? times.size() : 0;
    }

    /** Going back to the search results isn't opening something new. */
    private boolean recent(String host, long now) {
        hosts.values().removeIf(t -> now - t >= WINDOW_MS);
        return hosts.containsKey(host);
    }

    /** Switched between normal and private tabs: the next number is a different count. */
    void otherTabs() {
        lastTabs = -1;
    }

    void clear() {
        times.clear();
    }
}
