package me.champdev.weblock;

/**
 * How big the black bars of a film are, from one reading after another (a share of the picture, about 4 readings a second). The smallest
 * is right, since a dark scene shows more black than there is, but one odd frame is not believed: it has to hold for 4 readings.
 */
class BarEdge {
    static final int HOLD = 4, LONG = 40;
    static final float SAME = 0.005f, OFF = 0.0015f;   // OFF: a line and a half of 1080
    final float[] last = new float[LONG];
    int n;
    float bar = -1;   // -1: not measured

    float see(float v) {
        last[n++ % LONG] = v;
        if (n < HOLD) return bar = n == 1 ? v : Math.min(bar, v);
        float held = 0;
        for (int i = 1; i <= HOLD; i++) held = Math.max(held, last[(n - i) % LONG]);
        bar = n == HOLD ? held : Math.min(bar, held);
        if (n < LONG) return bar;
        float lo = 1, hi = 0;
        for (float l : last) { lo = Math.min(lo, l); hi = Math.max(hi, l); }
        if (hi - lo < SAME && lo - bar > OFF && lo - bar < 0.03f) bar = lo;   // 10 seconds of the same, a little bigger: the kept one was wrong
        return bar;
    }

    /** The bars at the ends of one axis as a share of it, when they match (real bars do; a dark scene rarely does); -1 when they do not or there is no picture. `lit` = lit pixels per line, `len` = a line's pixels. */
    static float of(int[] lit, int len) { return of(lit, len, 0.004f); }   // a hair more, so no sliver of the bar is left

    /** From one look at every line: only bars of the same size at both ends, close to what the readings say; else -1 (a dark scene). */
    static float exact(int[] lit, int len, float about) {
        int n = lit.length, min = Math.max(2, len * 3 / 100), a = 0, z = 0;
        while (a < n && lit[a] < min) a++;
        while (z < n && lit[n - 1 - z] < min) z++;
        float bar = (Math.min(a, z) + 0.5f) / n;
        return Math.abs(a - z) <= 3 && Math.abs(bar - about) < 0.012f ? bar : -1;
    }

    static float of(int[] lit, int len, float more) {
        int n = lit.length, min = Math.max(2, len * 3 / 100), a = 0, z = 0;
        while (a < n && lit[a] < min) a++;
        while (z < n && lit[n - 1 - z] < min) z++;
        if (a >= n || Math.abs(a - z) > n * 3 / 100) return -1;
        return Math.min(0.3f, Math.min(a, z) == 0 ? 0 : Math.min(a, z) / (float) n + more);
    }
}
