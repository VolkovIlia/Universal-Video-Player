package me.champdev.weblock;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;

/**
 * The ambient light's own small copy of the film: its lowest quality, silent, decoded by the processor and never shown. For a device that
 * needs long to read a frame off the screen: a TV's 4K frame took 0.6 s, and the menus and the film stood still meanwhile.
 */
class GlowFeed {
    static final int W = 96, H = 108, EVERY = 83;   // the frame handed over, 12 a second
    // ms after the film's clock, where the light sits with Light timing (the player's More) at 0: how late a TV shows a frame, set by eye on a TCL
    static final int LATE = "TCL".equalsIgnoreCase(android.os.Build.MANUFACTURER) ? 350 : 200;

    /** Light timing: + pushes the light forward, - holds it back. */
    static int late() { return LATE - App.prefs.getInt("lightShift", 0); }

    float slip;   // how late the film's frames come out, on average (ms)

    /** The automatic part: a film whose frames come out late (a busy device) holds the light back as much. A slow average, so the light never swings. */
    static float slip(float slip, long by) { return Math.abs(by) > 1000 ? slip : slip + (by - slip) * 0.03f; }

    static int extra(float slip) { return (int) Math.max(0, Math.min(500, slip - 50)); }   // up to 50 ms is any TV's normal

    interface Out { void frame(int[] px, int w, int h, float barX, float barY); }

    final ExoPlayer player;
    final ImageReader reader;
    final String uri;
    volatile boolean failed;
    volatile int frames;
    volatile long pts, lag;   // the last frame's place in the film, and when it was read less that place (ms)
    long last;   // reader's thread only
    final int[] px = new int[W * H];

    GlowFeed(Context c, DataSource.Factory data, MediaItem film, int height, long at, Handler on, Out out) {
        uri = film.localConfiguration.uri.toString();
        reader = ImageReader.newInstance(640, 360, ImageFormat.YUV_420_888, 3);
        reader.setOnImageAvailableListener(r -> {
            try (Image i = r.acquireLatestImage()) {
                long now = SystemClock.uptimeMillis();
                if (i == null || now - last < EVERY - 10) return;
                last = now;
                lag = System.nanoTime() / 1000000 - pts;
                Image.Plane[] p = i.getPlanes();
                Rect in = i.getCropRect();
                rgb(p[0].getBuffer(), p[1].getBuffer(), p[2].getBuffer(), p[0].getRowStride(), p[0].getPixelStride(), p[1].getRowStride(), p[1].getPixelStride(),
                    in.left, in.top, in.width(), in.height(), px);
                frames++;
                out.frame(px, W, H, bar(p[0].getBuffer(), p[0].getPixelStride(), p[0].getRowStride(), in.left, in.top, in.width(), in.height()),
                    bar(p[0].getBuffer(), p[0].getRowStride(), p[0].getPixelStride(), in.top, in.left, in.height(), in.width()));
            } catch (RuntimeException e) { failed = true; }   // a picture format it cannot read, or closed meanwhile
        }, on);
        MediaCodecSelector software = (mime, secure, tunneling) -> {   // the TV's own decoder is busy with the film
            ArrayList<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> l = new ArrayList<>();
            for (androidx.media3.exoplayer.mediacodec.MediaCodecInfo i : MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)) if (i.softwareOnly) l.add(i);
            return l;
        };
        player = new ExoPlayer.Builder(c, new DefaultRenderersFactory(c).setMediaCodecSelector(software)).setMediaSourceFactory(new DefaultMediaSourceFactory(data))
            .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(5000, 10000, 500, 1000).build()).build();
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setMaxVideoSize(Integer.MAX_VALUE, height).setForceLowestBitrate(true).build());
        player.setVideoFrameMetadataListener((ptsUs, releaseNs, format, media) -> pts = ptsUs / 1000);
        player.setVideoSurface(reader.getSurface());
        player.addListener(new Player.Listener() { @Override public void onPlayerError(PlaybackException e) { failed = true; } });
        player.setMediaItem(film.buildUpon().setSubtitleConfigurations(Collections.emptyList()).build(), at);
        player.prepare();
    }

    /** Called a few times a second: plays when the film does and stays beside it, a little faster or slower, with a jump only when far off. */
    void follow(Player film, long filmLag, boolean play) {
        player.setPlayWhenReady(play);
        if (!play || player.getPlaybackState() != Player.STATE_READY) return;
        slip = slip(slip, filmLag - (System.nanoTime() / 1000000 - film.getCurrentPosition()));
        long to = Math.max(0, film.getCurrentPosition() - late() - extra(slip)), behind = to - player.getCurrentPosition();   // by the clocks: following each frame shown made the light swing
        if (Math.abs(behind) > 3000) { player.seekTo(to); return; }
        player.setPlaybackSpeed(film.getPlaybackParameters().speed * speed(behind));
    }

    static float speed(long behind) { return Math.abs(behind) < 20 ? 1 : Math.max(0.5f, Math.min(2, 1 + behind / 500f)); }

    void release() {
        player.release();
        reader.close();
    }

    /** A W x H sample of a YUV picture, as r, g, b. */
    static void rgb(ByteBuffer y, ByteBuffer u, ByteBuffer v, int yRow, int yStep, int uvRow, int uvStep, int left, int top, int w, int h, int[] out) {
        for (int j = 0; j < H; j++) {
            int sy = top + (2 * j + 1) * h / (2 * H);
            for (int i = 0; i < W; i++) {
                int sx = left + (2 * i + 1) * w / (2 * W), uv = sy / 2 * uvRow + sx / 2 * uvStep;
                float l = 1.164f * ((y.get(sy * yRow + sx * yStep) & 255) - 16);
                int cb = (u.get(uv) & 255) - 128, cr = (v.get(uv) & 255) - 128;
                out[j * W + i] = 0xFF000000 | clamp(l + 1.793f * cr) << 16 | clamp(l - 0.213f * cb - 0.533f * cr) << 8 | clamp(l + 2.112f * cb);
            }
        }
    }

    /** The black bars at the ends of one axis, from every line of the picture: the 108 of the sample are 10 of the screen's each. `len` lines, `step` bytes apart. */
    static float bar(ByteBuffer y, int step, int acrossStep, int from, int acrossFrom, int len, int across) {
        int[] lit = new int[len];
        for (int l = 0; l < len; l++) for (int i = 0; i < W; i++)
            if ((y.get((from + l) * step + (acrossFrom + (2 * i + 1) * across / (2 * W)) * acrossStep) & 255) > 40) lit[l]++;   // 28 of 255, as light
        return BarEdge.of(lit, W, 0.5f / len);   // the edge is somewhere in the first lit line
    }

    static int clamp(float v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }
}
