package me.champdev.weblock;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/** One non-playing browser for the current video, owned by its open panel. */
final class SiteVideoReader {
    interface Listener {
        void received(ChannelDetail detail, boolean more);
        void error();
    }

    private final WebView web;
    private final ChannelScripts scripts;
    private final SiteVideoContext context;
    private final Listener listener;
    private final FrameLayout root;
    private final ChannelTiming timing = new ChannelTiming();
    private final Runnable watchdog = this::checkTimeout;
    private ChannelData.Operation next;
    private final java.util.Set<String> seen = new java.util.HashSet<>(), visited = new java.util.HashSet<>();
    private String cursor, current;
    private int ticket;
    private long scanProgress;
    private boolean closed, loading, linkedResults, advancing;

    SiteVideoReader(PlayerActivity host, SiteVideoContext context, Listener listener) throws IOException {
        scripts = new ChannelScripts(host.getAssets());
        this.context = context;
        this.listener = listener;
        web = new WebView(new android.view.ContextThemeWrapper(host.getApplicationContext(), R.style.AppTheme));
        web.setAlpha(0f);
        web.setFocusable(false);
        web.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(true);
        web.getSettings().setUserAgentString(web.getSettings().getUserAgentString().replace("; wv", "").replace(" Version/4.0", ""));
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new Client());
        root = (FrameLayout) host.controls.getParent();
        root.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    void start() { load(context.item); }
    boolean loading() { return loading; }

    private void load(String url) {
        begin();
        cursor = null;
        current = url;
        timing.opening(now());
        scheduleWatchdog();
        web.loadUrl(url);
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    private int begin() {
        loading = true;
        scanProgress = 0;
        return ++ticket;
    }

    private void scheduleWatchdog() {
        web.removeCallbacks(watchdog);
        web.postDelayed(watchdog, Math.max(0, timing.remaining(now())));
    }

    private void checkTimeout() {
        if (closed || !loading) return;
        if (timing.remaining(now()) <= 0) fail();
        else scheduleWatchdog();
    }

    private boolean pending(int generation) { return !closed && loading && generation == ticket; }

    void more() {
        if (closed || loading) return;
        if (cursor != null) {
            int generation = begin();
            timing.reading(now());
            scheduleWatchdog();
            scan(generation, true);
            return;
        }
        if (next == null) return;
        advancing = true;
        if (next.url != null) {
            if (visited.contains(ChannelFeed.routeKey(next.url))) { fail(); return; }
            linkedResults = true;
            load(next.url);
            return;
        }
        int generation = begin();
        timing.acting(now(), next.timeoutMs, false);
        scheduleWatchdog();
        String action = scripts.action(next, null);
        if (action == null) { fail(); return; }
        web.evaluateJavascript(action, raw -> {
            if (!pending(generation)) return;
            JSONObject event = json(raw);
            if (event == null || !event.optBoolean("found")) { fail(); return; }
            timing.progress(now());
            web.postDelayed(() -> scan(generation, true), 160);
        });
    }

    private void scan(int generation, boolean relatedOnly) {
        if (!pending(generation)) return;
        web.evaluateJavascript(scripts.scanDetail(cursor, relatedOnly, linkedResults), raw -> {
            if (!pending(generation)) return;
            String payload = JsonWire.unwrap(raw);
            ChannelDetail detail = ChannelDetail.parse(payload, context.entry, current);
            if (detail == null) { fail(); return; }
            receive(generation, detail, relatedOnly);
        });
    }

    private void receive(int generation, ChannelDetail detail, boolean relatedOnly) {
        cursor = detail.relatedCursor;
        if (detail.relatedProgress > scanProgress) {
            scanProgress = detail.relatedProgress;
            timing.progress(now());
        }
        if (detail.related.isEmpty() && cursor != null) {
            web.postDelayed(() -> scan(generation, relatedOnly), 120);
            return;
        }
        boolean fresh = false;
        for (ChannelDetail.Related item : detail.related) fresh |= seen.add(item.pageUrl);
        if (advancing && !fresh && (cursor != null || equalAction(next, detail.relatedAction))) {
            web.postDelayed(() -> scan(generation, relatedOnly), cursor == null ? 200 : 120);
            return;
        }
        advancing = false;
        next = detail.relatedAction;
        visited.add(ChannelFeed.routeKey(detail.pageUrl));
        loading = false;
        web.removeCallbacks(watchdog);
        listener.received(detail, cursor != null || next != null);
    }

    private static boolean equalAction(ChannelData.Operation first, ChannelData.Operation second) {
        return first != null && second != null && first.id.equals(second.id) &&
            java.util.Objects.equals(first.url, second.url) &&
            java.util.Objects.equals(first.value, second.value);
    }

    private void fail() {
        loading = false;
        web.removeCallbacks(watchdog);
        listener.error();
    }

    void close() {
        closed = true;
        ticket++;
        web.removeCallbacks(watchdog);
        web.stopLoading();
        web.setWebViewClient(new WebViewClient());
        root.removeView(web);
        web.destroy();
    }

    private static JSONObject json(String raw) {
        try { return new JSONObject(JsonWire.unwrap(raw)); }
        catch (JSONException malformed) { return null; }
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return request.isForMainFrame() && ChannelDetail.trusted(request.getUrl().toString(), context.entry) == null;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (request.isForMainFrame()) return null;
            String path = request.getUrl().getPath();
            String host = request.getUrl().getHost();
            boolean media = path != null && path.matches("(?i).*\\.(?:m3u8|mp4|mpd|ts|m4s|webm)$");
            if (!media && (host == null || !AdBlock.enabled() || !AdBlock.blocked(host))) return null;
            return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
            if (!loading) return;
            current = url;
            timing.progress(now());
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (loading && url.equals(current) && ChannelDetail.trusted(url, context.entry) != null) {
                timing.reading(now());
                scheduleWatchdog();
                scan(ticket, linkedResults);
            }
        }

        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse error) {
            if (loading && request.isForMainFrame() && error.getStatusCode() >= 400) fail();
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
            if (loading && request.isForMainFrame()) fail();
        }
    }
}
