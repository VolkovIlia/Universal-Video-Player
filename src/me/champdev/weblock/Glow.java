package me.champdev.weblock;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Ambient light: the empty strips beside or above a picture that does not fill the screen, in the colors of the picture's edge next to
 * them, a little dimmer toward the screen's edge. It lies over the video and draws nothing on the picture itself, so it also covers
 * black bars that are part of the video (a wide film in a 16:9 frame).
 */
public class Glow extends View {
    static final int ACROSS = 48, DOWN = 54;   // colors along a strip: each the average of 4 columns (or lines) of the 192 x 216 frame, drawn smoothly into one another
    static final int CORNER = 6;   // a corner is this many cells wide and high
    final RectF picture = new RectF();   // where the picture is, in this view
    final float[][] now = new float[4][];   // top, bottom, left, right: r, g, b per color
    float[][] want;
    final Bitmap[] strips = new Bitmap[4];
    final int[] cells = new int[Math.max(DOWN, CORNER * CORNER)];
    final int[] mix = new int[2 * DOWN];
    final Bitmap[] seams = new Bitmap[4];   // the strip again in two rows (or columns), solid and clear: drawn large, it fades out over the picture's edge
    final Bitmap[] corners = new Bitmap[4];   // one each: a frame is drawn after onDraw, with what its bitmaps hold by then
    final Paint light = new Paint(Paint.FILTER_BITMAP_FLAG), fade = new Paint();
    final Shader[] fades = new Shader[4];
    final RectF strip = new RectF();
    boolean lit;   // a frame was read
    int soft = 2;   // how many of 1080 lines the light fades out over the picture: 36, 8 and 4 looked blurry, none showed as a thin dark line on a TV

    void soft(int lines) {
        if (soft != lines) invalidate();
        soft = lines;
    }

    public Glow(Context c) {
        super(c);
        for (int i = 0; i < 4; i++) {
            int n = i < 2 ? ACROSS : DOWN;
            now[i] = new float[n * 3];
            corners[i] = Bitmap.createBitmap(CORNER, CORNER, Bitmap.Config.ARGB_8888);
            seams[i] = Bitmap.createBitmap(i < 2 ? n : 2, i < 2 ? 2 : n, Bitmap.Config.ARGB_8888);
            strips[i] = Bitmap.createBitmap(i < 2 ? n : 1, i < 2 ? 1 : n, Bitmap.Config.ARGB_8888);
        }
    }

    /** Where the picture is; the strips are what is left of the view. */
    void place(float l, float t, float r, float b) {
        if (picture.left == l && picture.top == t && picture.right == r && picture.bottom == b) return;
        picture.set(l, t, r, b);
        int w = getWidth(), h = getHeight();
        fades[0] = fade(0, t, 0, 0);
        fades[1] = fade(0, b, 0, h);
        fades[2] = fade(l, 0, 0, 0);
        fades[3] = fade(r, 0, w, 0);
        invalidate();
    }

    /** As bright as the picture where they meet, dimmer toward the screen's edge, never black. */
    static Shader fade(float x0, float y0, float x1, float y1) {
        if (x0 == x1 && y0 == y1) return null;   // no strip on this side
        return new LinearGradient(x0, y0, x1, y1, new int[]{0, 0x73000000}, null, Shader.TileMode.CLAMP);
    }

    /** Is there anything to light? */
    boolean gap() {
        return picture.width() > 0 && (picture.left > 2 || picture.top > 2 || picture.right < getWidth() - 2 || picture.bottom < getHeight() - 2);
    }

    /** The four strips' colors from a small copy of the frame, of which each side's outer `barX` / `barY` share is black bars. Any thread. */
    static float[][] colors(int[] px, int w, int h, float barX, float barY) {
        int x0 = Math.round(w * barX), x1 = w - x0, y0 = Math.round(h * barY), y1 = h - y0;
        float[][] out = new float[4][];
        for (int side = 0; side < 4; side++) {
            boolean across = side < 2;
            int n = across ? ACROSS : DOWN, len = across ? x1 - x0 : y1 - y0, deep = Math.max(2, (across ? y1 - y0 : x1 - x0) / 10);   // the outer tenth of the picture
            float[] v = new float[n * 3];
            for (int i = 0; i < n; i++) {
                int a = Math.min(len - 1, len * i / n), z = Math.max(a + 1, len * (i + 1) / n), r = 0, g = 0, b = 0;
                for (int in = 0; in < deep; in++) for (int at = a; at < z; at++) {
                    int x = across ? x0 + at : side == 2 ? x0 + in : x1 - 1 - in, y = across ? side == 0 ? y0 + in : y1 - 1 - in : y0 + at, p = px[y * w + x];
                    r += p >> 16 & 255;
                    g += p >> 8 & 255;
                    b += p & 255;
                }
                float k = deep * (z - a);
                v[i * 3] = r / k;
                v[i * 3 + 1] = g / k;
                v[i * 3 + 2] = b / k;
            }
            out[side] = blend(v, n);
        }
        return out;
    }

    /** Each color mixed with the one on either side of it, so no stripes show. */
    static float[] blend(float[] v, int n) {
        float[] out = new float[v.length];
        for (int i = 0; i < n; i++) for (int c = 0; c < 3; c++) {
            float sum = 0;
            for (int d = -1; d <= 1; d++) sum += v[Math.max(0, Math.min(n - 1, i + d)) * 3 + c] * (2 - Math.abs(d));
            out[i * 3 + c] = sum / 4;
        }
        return out;
    }

    /** The colors to go to, in small steps; at once on the first frame and when the scene was cut. */
    void go(float[][] colors) {
        float off = 0;
        int n = 0;
        for (int i = 0; i < 4; i++) for (int j = 0; j < now[i].length; j++, n++) off += Math.abs(colors[i][j] - now[i][j]);
        want = colors;
        if (!lit || off / n > 28) for (int i = 0; i < 4; i++) System.arraycopy(colors[i], 0, now[i], 0, now[i].length);
        lit = true;
    }

    void off() {
        if (lit) invalidate();
        lit = false;
    }

    /** One step toward the last frame's colors; false once they are there. */
    boolean step() {
        if (want == null) return false;
        float far = 0;
        for (int i = 0; i < 4; i++) for (int j = 0; j < now[i].length; j++) {
            float d = want[i][j] - now[i][j];
            now[i][j] += d * 0.4f;
            far = Math.max(far, Math.abs(d));
        }
        if (far < 1) return false;
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (!lit || !gap()) return;
        int w = getWidth(), h = getHeight();
        for (int i = 0; i < 4; i++) {
            if (i == 0) strip.set(picture.left, 0, picture.right, picture.top);
            else if (i == 1) strip.set(picture.left, picture.bottom, picture.right, h);
            else if (i == 2) strip.set(0, picture.top, picture.left, picture.bottom);
            else strip.set(picture.right, picture.top, w, picture.bottom);
            if (strip.width() < 2 || strip.height() < 2 || fades[i] == null) continue;
            float[] v = now[i];
            int n = i < 2 ? ACROSS : DOWN;
            for (int k = 0; k < n; k++) cells[k] = 0xFF000000 | (int) v[k * 3] << 16 | (int) v[k * 3 + 1] << 8 | (int) v[k * 3 + 2];
            strips[i].setPixels(cells, 0, i < 2 ? n : 1, 0, 0, i < 2 ? n : 1, i < 2 ? 1 : n);
            c.drawBitmap(strips[i], null, strip, light);
            fade.setShader(fades[i]);
            c.drawRect(strip, fade);
            float soft = this.soft * h / 1080f;
            if (i == 0) strip.set(picture.left, picture.top, picture.right, picture.top + soft);
            else if (i == 1) strip.set(picture.left, picture.bottom - soft, picture.right, picture.bottom);
            else if (i == 2) strip.set(picture.left, picture.top, picture.left + soft, picture.bottom);
            else strip.set(picture.right - soft, picture.top, picture.right, picture.bottom);
            seam(cells, n, i, mix);
            seams[i].setPixels(mix, 0, i < 2 ? n : 2, 0, 0, i < 2 ? n : 2, i < 2 ? 2 : n);
            c.drawBitmap(seams[i], null, strip, light);
        }
        for (int i = 0; i < 4; i++) {   // bars on all four sides (a wide film in a 16:9 frame on a wider phone): the corners too
            boolean low = i > 1, right = i % 2 == 1;
            strip.set(right ? picture.right : 0, low ? picture.bottom : 0, right ? w : picture.left, low ? h : picture.top);
            if (strip.width() < 2 || strip.height() < 2) continue;
            for (int y = 0; y < CORNER; y++) for (int x = 0; x < CORNER; x++)
                cells[(low ? y : CORNER - 1 - y) * CORNER + (right ? x : CORNER - 1 - x)] = corner(now[low ? 1 : 0], right ? ACROSS - 1 : 0, now[right ? 3 : 2], low ? DOWN - 1 : 0, x, y);
            corners[i].setPixels(cells, 0, CORNER, 0, 0, CORNER, CORNER);
            c.drawBitmap(corners[i], null, strip, light);
        }
    }

    /** A side's `n` colors twice, solid next to the strip and clear on the picture's side. */
    static void seam(int[] cells, int n, int side, int[] out) {
        for (int k = 0; k < n; k++) for (int j = 0; j < 2; j++)
            out[side < 2 ? j * n + k : k * 2 + j] = (j == 0) == (side % 2 == 0) ? cells[k] : cells[k] & 0xFFFFFF;
    }

    /** A corner's color, x and y steps out from the picture: each strip's own end color where the corner meets it, dimmed as they are. */
    static int corner(float[] flat, int flatEnd, float[] side, int sideEnd, int x, int y) {
        float of = x + y == 0 ? 0.5f : y / (float) (x + y), dim = 1 - 0x73 * (Math.max(x, y) + 0.5f) / CORNER / 255f;
        int a = flatEnd * 3, b = sideEnd * 3, color = 0xFF;
        for (int i = 0; i < 3; i++) color = color << 8 | (int) ((flat[a + i] * of + side[b + i] * (1 - of)) * dim);
        return color;
    }
}
