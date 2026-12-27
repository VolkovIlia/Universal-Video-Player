// javac -implicit:none -cp "$SDK/platforms/android-34/android.jar:$(ls libs/*.jar | tr '\n' ':')" -sourcepath src:build -d /tmp/gf src/me/champdev/weblock/GlowFeed.java test/GlowFeedTest.java
package me.champdev.weblock;

import java.nio.ByteBuffer;

public class GlowFeedTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    static boolean near(int p, int r, int g, int b) { return Math.abs((p >> 16 & 255) - r) < 6 && Math.abs((p >> 8 & 255) - g) < 6 && Math.abs((p & 255) - b) < 6; }

    public static void main(String[] a) {
        int w = 640, h = 360, row = 672;   // rows padded, u and v interleaved, as decoders hand them over: left half red, right half white
        ByteBuffer y = ByteBuffer.allocate(row * h), u = ByteBuffer.allocate(row * h / 2), v = ByteBuffer.allocate(row * h / 2);
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) y.put(j * row + i, (byte) (i < w / 2 ? 63 : 235));
        for (int j = 0; j < h / 2; j++) for (int i = 0; i < w / 2; i++) {
            u.put(j * row + i * 2, (byte) (i < w / 4 ? 102 : 128));
            v.put(j * row + i * 2, (byte) (i < w / 4 ? 240 : 128));
        }
        int[] px = new int[GlowFeed.W * GlowFeed.H];
        GlowFeed.rgb(y, u, v, row, 1, row, 2, 0, 0, w, h, px);
        check(near(px[0], 255, 0, 0) && near(px[(GlowFeed.H - 1) * GlowFeed.W], 255, 0, 0), "red on the left: " + Integer.toHexString(px[0]));
        check(near(px[GlowFeed.W - 1], 255, 255, 255), "white on the right");
        check(GlowFeed.speed(0) == 1 && GlowFeed.speed(50) > 1 && GlowFeed.speed(-50) < 1 && GlowFeed.speed(250) == 1.5f && GlowFeed.speed(2900) == 2 && GlowFeed.speed(-2900) == 0.5f, "faster when behind, slower when ahead");
        float slip = 0;
        for (int i = 0; i < 200; i++) slip = GlowFeed.slip(slip, i % 2 == 0 ? 400 : 200);   // 50 s of frames 0.2 to 0.4 s late
        check(Math.abs(slip - 300) < 10 && GlowFeed.extra(slip) > 240 && GlowFeed.extra(slip) < 260, "a late film holds the light back, steadily: " + slip);
        check(GlowFeed.slip(300, 5000) == 300 && GlowFeed.extra(40) == 0 && GlowFeed.extra(-60) == 0, "a jump or a film on time changes nothing");

        ByteBuffer wide = ByteBuffer.allocate(864 * 480);   // a wide film in an 854 x 480 frame: 61 black lines above and below, as measured on a real one
        for (int j = 0; j < 480; j++) for (int i = 0; i < 854; i++) wide.put(j * 864 + i, (byte) (j < 61 || j >= 419 ? 16 : 120));
        float top = GlowFeed.bar(wide, 864, 1, 0, 0, 480, 854), side = GlowFeed.bar(wide, 1, 864, 0, 0, 854, 480);
        check(Math.abs(top - 61.5f / 480) < 0.0001f && side == 0, "bars to the line: " + top + " " + side);

        BarEdge e = new BarEdge();
        for (int i = 0; i < 100; i++) e.see(i == 50 || i == 70 ? 0.1111f : i > 80 && i < 90 ? 0.25f : 0.131f);
        check(e.bar == 0.131f, "one odd frame, or a dark scene, moves nothing: " + e.bar);
        for (int i = 0; i < 4; i++) e.see(0.1111f);
        check(e.bar == 0.1111f, "smaller bars that stay are taken");
        for (int i = 0; i < 40; i++) e.see(0.131f);
        check(e.bar == 0.131f, "and a wrong one is put right after 10 seconds");
        for (int i = 0; i < 40; i++) e.see(0);
        check(e.bar == 0, "a film that opens up to the full screen");
        for (int i = 0; i < 100; i++) e.see(0.12f);
        check(e.bar == 0, "bars that come and go (IMAX scenes) stay off");
        e = new BarEdge();
        for (int i = 0; i < 60; i++) e.see(i < 4 ? 60.5f / 480 : 61.5f / 480);
        check(e.bar == 61.5f / 480, "one line too small is put right too");
        e = new BarEdge();
        e.see(0.2f); check(e.see(0.131f) == 0.131f, "the first ones: the smallest");
        int[] lit = new int[1080];
        for (int i = 0; i < 1080; i++) lit[i] = i < 138 || i >= 942 ? 0 : 96;
        check(BarEdge.exact(lit, 96, 0.1281f) == 138.5f / 1080, "the picture's own edge");
        check(BarEdge.exact(lit, 96, 0.15f) == -1, "too far from the readings");
        for (int i = 138; i < 150; i++) lit[i] = 0;
        check(BarEdge.exact(lit, 96, 0.1281f) == -1, "dark at the top only: not believed");
        System.out.println("all passed");
    }
}
