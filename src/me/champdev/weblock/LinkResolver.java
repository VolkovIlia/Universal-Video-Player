package me.champdev.weblock;

import android.util.Log;
import android.view.ContextThemeWrapper;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Reads a video page again in a hidden WebView to get a fresh stream address, for a download whose signed link has expired. The page is
 * loaded the way a channel loads it (mobile layout, no images, the page's own player picked up by the channel's capturer), so the
 * address and headers are the ones the player would get if the user opened the video again.
 */
final class LinkResolver {
    private static final String TAG = "Downloads";
    private static final long TIMEOUT_MS = 35_000;

    static final class Found {
        final String url, headers;
        Found(String url, String headers) { this.url = url; this.headers = headers; }
    }

    private LinkResolver() { }

    /** One refresh at a time: hidden WebViews are heavy, and two expired downloads rarely finish at the same moment. */
    static synchronized Found resolve(String pageUrl, BooleanSupplier stopped) {
        if (pageUrl == null || !pageUrl.startsWith("http")) return null;
        final CountDownLatch done = new CountDownLatch(1);
        final Found[] found = new Found[1];
        final ChannelWebView[] browser = new ChannelWebView[1];
        final WebView[] view = new WebView[1];
        App.main.post(() -> {
            try {
                WebView web = new WebView(new ContextThemeWrapper(App.app, android.R.style.Theme_DeviceDefault));
                view[0] = web;
                ChannelWebView.Listener listener = new ChannelWebView.Listener() {
                    @Override public void onVideo(String url, boolean dash, String mime, Map<String, String> headers, String title,
                                                  List<String> subtitles, String qualities) {
                        if (url != null && url.startsWith("http")) {
                            found[0] = new Found(url, headers == null || headers.isEmpty() ? "{}" : new JSONObject(headers).toString());
                        }
                        done.countDown();
                    }
                    @Override public void onChannelError(String message) { done.countDown(); }
                };
                ChannelWebView cv = new ChannelWebView(web, new ChannelScripts(App.app.getAssets()), listener);
                browser[0] = cv;
                cv.openItem(new ChannelData.Item("", null, "", pageUrl, null, -1, Collections.emptyList(),
                    ChannelData.ItemType.VIDEO, pageUrl));
            } catch (Throwable e) {
                Log.w(TAG, "link resolver failed to start", e);
                done.countDown();
            }
        });
        long until = System.currentTimeMillis() + TIMEOUT_MS;
        try {
            while (System.currentTimeMillis() < until) {
                if (stopped != null && stopped.getAsBoolean()) break;
                if (done.await(200, TimeUnit.MILLISECONDS)) break;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        final Found result = found[0];
        App.main.post(() -> {
            if (browser[0] != null) {
                try { browser[0].destroy(); } catch (RuntimeException ignored) { }
            } else if (view[0] != null) {
                try {
                    view[0].stopLoading();
                    view[0].destroy();
                } catch (RuntimeException ignored) { }
            }
        });
        return result;
    }
}
