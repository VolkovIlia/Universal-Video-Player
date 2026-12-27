package me.champdev.weblock;

/** Colors of the ambient light: a strip takes the edge of the picture next to it, not its black bars. Run as SnifferTest (android.jar on the classpath, Glow.java and this file). */
public class GlowTest {
    public static void main(String[] a) {
        int w = 192, h = 216;
        int[] px = new int[w * h];   // black bars of 27 rows; the picture is red on the left and blue on the right, green deeper inside
        for (int y = 27; y < 189; y++) for (int x = 0; x < w; x++) px[y * w + x] = y >= 47 && y < 169 ? 0xFF00FF00 : x < 96 ? 0xFFFF0000 : 0xFF0000FF;
        float[][] c = Glow.colors(px, w, h, 0, 27f / h);
        int n = Glow.ACROSS;
        for (int side = 0; side < 2; side++) {
            check(c[side].length == n * 3 && c[side][0] > 250 && c[side][1] < 5 && c[side][2] < 5, "red at the left end: the edge, not the bars or the middle");
            check(c[side][(n - 1) * 3 + 2] > 250 && c[side][(n - 1) * 3] < 5, "blue at the right end");
        }
        check(c[2][1 + Glow.DOWN / 2 * 3] > 250, "the left strip's middle is green");
        int byTop = Glow.corner(c[0], 0, c[2], 0, 0, 3), bySide = Glow.corner(c[0], 0, c[2], 0, 3, 0);
        check(near(byTop, c[0], 0), "the corner starts with the top strip's end color");
        check(near(bySide, c[2], 0), "and with the left strip's end color");
        int[] two = {0xFF112233, 0xFF445566}, mix = new int[4];
        Glow.seam(two, 2, 0, mix);
        check(mix[0] == 0xFF112233 && mix[1] == 0xFF445566 && mix[2] == 0x112233 && mix[3] == 0x445566, "above the picture: solid on top, clear below");
        Glow.seam(two, 2, 3, mix);
        check(mix[0] == 0x112233 && mix[1] == 0xFF112233 && mix[2] == 0x445566 && mix[3] == 0xFF445566, "right of it: clear on the left, solid on the right");
        System.out.println("all passed");
    }

    /** The same color, only dimmer. */
    static boolean near(int color, float[] v, int o) {
        float dim = 1 - 0x73 * 3.5f / Glow.CORNER / 255f;
        return color >>> 24 == 255 && Math.abs((color >> 16 & 255) - v[o] * dim) < 2 && Math.abs((color >> 8 & 255) - v[o + 1] * dim) < 2 && Math.abs((color & 255) - v[o + 2] * dim) < 2;
    }

    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
