package me.champdev.weblock;

/** Each phase has an inactivity limit; evidence from that phase refreshes it. */
final class ChannelTiming {
    enum Phase { PAGE, ACTION, CATALOG }

    private static final long PAGE_IDLE_MS = 60_000;
    private static final long ACTION_IDLE_MS = 30_000;
    private static final long PROBE_IDLE_MS = 20_000;
    private static final long CATALOG_IDLE_MS = 30_000;

    private long idleMs, deadline;
    private Phase phase;

    Phase phase() { return phase; }

    void opening(long now) { enter(Phase.PAGE, PAGE_IDLE_MS, now); }

    void acting(long now, long declaredMs, boolean probe) {
        enter(Phase.ACTION, probe ? PROBE_IDLE_MS : Math.max(ACTION_IDLE_MS, declaredMs), now);
    }

    void reading(long now) { enter(Phase.CATALOG, CATALOG_IDLE_MS, now); }

    void progress(long now) { deadline = now + idleMs; }

    long remaining(long now) { return deadline - now; }

    private void enter(Phase next, long limit, long now) {
        phase = next;
        idleMs = limit;
        progress(now);
    }
}
