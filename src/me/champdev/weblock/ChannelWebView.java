package me.champdev.weblock;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Message;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** A browser session owns its network callbacks and either a feed or a media capture. */
@SuppressLint("SetJavaScriptEnabled")
final class ChannelWebView {
    interface Listener {
        default void onLoading(String message) { }
        default void onReading(boolean append) { }
        default boolean onChannel(ChannelData.Scan scan, ChannelData.Structure structure, boolean append) { return true; }
        default void onPaginationLoading() { }
        default void onPaginationEnd() { }
        default void onPaginationError(String message) { }
        void onVideo(String url, boolean dash, String mime, Map<String, String> headers, String title,
                     List<String> subtitles, String qualities);
        void onChannelError(String message);
        default void onUnavailable(String url, String message, boolean append) {
            if (append) onPaginationError(message);
            else onChannelError(message);
        }
        default void onInferredCatalog(String url) { }
        default void onAdult() { }
        default void onStructure(ChannelData.Structure structure) { }
    }

    private final WebView web;
    private final ChannelScripts scripts;
    private final Listener listener;
    private final ChannelNavigator navigator;
    private final Sniffer sniffer = new Sniffer(this::videoSeen, this::captureVideo);
    private String origin, pageUrl, blockedUrl, siteSnapshot;
    private boolean detail, destroyed, handed, captureQueued, autoFollowed, directLoads, adultChecked;
    private int detailTicket, videoAttempts;
    private ChannelData.ItemType detailType = ChannelData.ItemType.UNKNOWN;

    ChannelWebView(WebView web, ChannelScripts scripts, Listener listener) {
        this.web = web;
        this.scripts = scripts;
        this.listener = listener;
        navigator = new ChannelNavigator(web, scripts, listener, this::load);
        configure();
    }

    void open(String url, String knownOrigin) {
        String normalized = SiteAddress.normalize(url);
        if (normalized == null) { listener.onChannelError(App.t(R.string.channel_invalid_url)); return; }
        detailTicket++;
        setDetail(false);
        origin = knownOrigin == null ? SiteAddress.origin(normalized) : knownOrigin;
        blockedUrl = null;
        adultChecked = false;
        directLoads = Warp.state == Warp.State.OFF || Warp.state == Warp.State.FAILED;
        navigator.open(ChannelFeed.routeKey(url), origin);
    }

    void openItem(ChannelData.Item item) {
        navigator.stop();
        web.stopLoading();
        int ticket = ++detailTicket;
        setDetail(true);
        handed = false; autoFollowed = false; captureQueued = false;
        blockedUrl = null; videoAttempts = 0;
        detailType = item.itemType;
        pageUrl = item.pageUrl;
        siteSnapshot = null;
        sniffer.fresh();
        load(pageUrl, () -> currentDetail(ticket));
    }

    ChannelRoute snapshot() { return navigator.snapshot(); }

    void restore(ChannelRoute route) {
        origin = route.origin;
        navigator.restore(route);
    }

    void search(String query, String fallback) { navigator.search(query, fallback); }
    boolean hasSearch() { return navigator.hasSearch(); }
    void recheckStructure() { if (!destroyed) navigator.recheckStructure(); }
    String siteSnapshot() { return siteSnapshot; }
    void apply(ChannelData.Operation operation) { navigator.operation(operation, null); }
    void loadMore(boolean manual) { navigator.more(manual); }
    void retry() {
        if (detail) {
            setDetail(false);
            detailTicket++;
        }
        blockedUrl = null;
        navigator.retry();
    }

    private void setDetail(boolean playing) {
        detail = playing;
        WebSettings settings = web.getSettings();
        // The native list fetches only the visible posters; its hidden WebView reads markup.
        settings.setBlockNetworkImage(!playing);
    }

    // A phone user agent keeps site pages on their light mobile layouts: TV/desktop
    // layouts render video shelves with scripts (no links) and load far heavier pages.
    static String mobileAgent(WebView view) {
        String current = view.getSettings().getUserAgentString();
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("Chrome/[0-9.]+").matcher(current);
        String chrome = matcher.find() ? matcher.group() : "Chrome/91.0.4472.114";
        return "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) " + chrome +
            " Mobile Safari/537.36";
    }

    private void configure() {
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        setDetail(false);
        settings.setSupportMultipleWindows(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        if (android.os.Build.VERSION.SDK_INT >= 33) settings.setAlgorithmicDarkeningAllowed(true);
        else if (android.os.Build.VERSION.SDK_INT >= 29) settings.setForceDark(WebSettings.FORCE_DARK_ON);
        settings.setUserAgentString(mobileAgent(web));
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setBackgroundColor(Home.BG);
        web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        web.setFocusableInTouchMode(false);
        web.setFocusable(false);
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String scheme = String.valueOf(request.getUrl().getScheme()).toLowerCase(java.util.Locale.ROOT);
            if (scheme.equals("about") || scheme.equals("data") || scheme.equals("blob") || scheme.equals("javascript")) return false;
            if (!scheme.equals("http") && !scheme.equals("https")) return true;
            if (request.isForMainFrame() && request.isRedirect()) {
                if (!detail) navigator.redirected(request.getUrl().toString());
                return false;
            }
            return !SiteAddress.sameOrigin(origin, request.getUrl().toString());
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (detail) sniffer.request(request.getUrl().toString(), request.getRequestHeaders());
            String host = request.getUrl().getHost();
            if (host == null || request.isForMainFrame() || !AdBlock.enabled() || !AdBlock.blocked(host) ||
                SiteAddress.sameOrigin(origin, "https://" + host)) return null;
            return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
            String started = SiteAddress.origin(url);
            if (started != null) origin = started;
            if (!detail) navigator.started(url);
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (destroyed || SiteAddress.normalize(url) == null) return;
            if (!detail) {
                navigator.finished(url);
                if (!adultChecked) {
                    adultChecked = true;
                    web.evaluateJavascript(scripts.adultMark(), value -> {
                        if (!destroyed && "adult".equals(JsonWire.unwrap(value))) listener.onAdult();
                    });
                }
            } else if (blockedUrl == null && url.equals(web.getUrl())) {
                captureSnapshot(url);
                queueCapture(300);
            }
        }

        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse error) {
            if (!request.isForMainFrame()) return;
            int status = error.getStatusCode();
            String url = request.getUrl().toString();
            if (ChannelAccess.httpBlocked(status)) loadError(url, ChannelAccess.http(status), true);
            else if (status >= 400) loadError(url, App.t(R.string.channel_http_error, status), false);
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request,
                                              android.webkit.WebResourceError error) {
            if (!request.isForMainFrame() || String.valueOf(error.getDescription()).contains("ERR_ABORTED")) return;
            loadError(request.getUrl().toString(), App.t(R.string.channel_network_error), false);
        }
    }

    private void captureSnapshot(String url) {
        if (!ChannelItems.key(url).equals(ChannelItems.key(pageUrl))) return;
        int ticket = detailTicket;
        web.evaluateJavascript(scripts.scanDetail(null, false, false), value -> {
            if (currentDetail(ticket)) siteSnapshot = JsonWire.unwrap(value);
        });
    }

    private void loadError(String url, String message, boolean unavailable) {
        if (destroyed) return;
        if (!detail) { navigator.failed(url, message, unavailable); return; }
        if (url == null || (!url.equals(web.getUrl()) && !url.equals(pageUrl))) return;
        blockedUrl = url;
        sniffer.fresh();
        if (unavailable) listener.onUnavailable(url, message, false);
        else listener.onChannelError(message);
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView view, int progress) {
            if (!detail && !destroyed) navigator.loadProgress(view.getUrl(), progress);
        }

        @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean gesture, Message result) {
            WebView popup = new WebView(view.getContext());
            popup.getSettings().setJavaScriptEnabled(false);
            popup.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    return true;
                }
            });
            ((WebView.WebViewTransport) result.obj).setWebView(popup);
            result.sendToTarget();
            view.postDelayed(popup::destroy, 5000);
            return true;
        }
    }

    private void load(String url, BooleanSupplier current) {
        final boolean[] started = {false};
        final boolean bypass = Warp.bypassed(Uri.parse(url).getHost());
        Runnable open = () -> {
            if (started[0] || destroyed || !current.getAsBoolean()) return;
            started[0] = true;
            web.loadUrl(url);
        };
        if (directLoads || bypass || Warp.state == Warp.State.OFF || Warp.state == Warp.State.FAILED) {
            Warp.route(false, open);
            return;
        }
        Warp.whenSettled(() -> {
            if (!started[0] && current.getAsBoolean()) Warp.route(Warp.state == Warp.State.ON && !bypass, open);
        });
        App.main.postDelayed(() -> {
            if (started[0] || destroyed || !current.getAsBoolean()) return;
            directLoads = true;
            Warp.route(false, open);
        }, 5000);
    }

    private boolean currentDetail(int ticket) {
        return detail && !destroyed && !handed && blockedUrl == null && ticket == detailTicket;
    }

    private void videoSeen() {
        if (detail && !destroyed) App.main.post(() -> queueCapture(350));
    }

    private void queueCapture(long delay) {
        int ticket = detailTicket;
        if (captureQueued || !currentDetail(ticket)) return;
        captureQueued = true;
        App.main.postDelayed(() -> {
            if (ticket != detailTicket) return;
            captureQueued = false;
            captureVideo();
        }, delay);
    }

    private void captureVideo() {
        int ticket = detailTicket;
        if (!currentDetail(ticket)) return;
        web.evaluateJavascript(scripts.access(), value -> {
            if (!currentDetail(ticket)) return;
            String barrier = ChannelAccess.barrier(JsonWire.unwrap(value));
            if (barrier != null) loadError(web.getUrl(), ChannelAccess.message(barrier), true);
            else captureAccessibleVideo(ticket);
        });
    }

    private void captureAccessibleVideo(int ticket) {
        if (videoAttempts % 4 == 0) web.evaluateJavascript(scripts.activatePlayer(), null);
        web.evaluateJavascript(WebActivity.DECLARED_MEDIA, value -> {
            if (!currentDetail(ticket)) return;
            ChannelMedia declared = ChannelMedia.parse(JsonWire.unwrap(value));
            Sniffer.Hit hit = sniffer.best();
            if (hit != null && (declared == null || !declared.multipleQualities())) handOff(hit);
            else if (declared != null && declared.url != null) {
                sendVideo(declared.url, declared.dash, declared.mime, null, String.valueOf(declared.qualities));
            } else if (hit != null) handOff(hit);
            else if (declared != null && declared.external != null && !autoFollowed) {
                autoFollowed = true;
                videoAttempts = 0;
                web.loadUrl(declared.external);
            } else retryVideo();
        });
    }

    private void handOff(Sniffer.Hit hit) {
        sniffer.handedOff(hit);
        sendVideo(hit.url, hit.dash, Sniffer.mediaMime(hit), hit.headers, "");
    }

    private void sendVideo(String url, boolean dash, String mime, Map<String, String> headers, String qualities) {
        handed = true;
        web.evaluateJavascript("postMessage({fp:'pause',hold:1},'*');" +
            "document.querySelectorAll('video,audio').forEach(function(m){m.pause();});", null);
        listener.onVideo(url, dash, mime, StreamHeaders.of(web.getSettings().getUserAgentString(), headers, url,
            web.getUrl()), String.valueOf(web.getTitle()), sniffer.subtitles(), qualities);
    }

    private void retryVideo() {
        videoAttempts++;
        if (detailType != ChannelData.ItemType.UNKNOWN || videoAttempts % 3 != 0) { queueCapture(1000); return; }
        int ticket = detailTicket;
        web.evaluateJavascript(scripts.documentType(), value -> {
            if (!currentDetail(ticket)) return;
            detailType = ChannelData.ItemType.read(JsonWire.unwrap(value));
            if (detailType == ChannelData.ItemType.CATALOG) {
                setDetail(false);
                listener.onInferredCatalog(pageUrl);
            } else queueCapture(1000);
        });
    }

    void pause() { web.onPause(); }
    void resume() { web.onResume(); }

    void destroy() {
        destroyed = true;
        detailTicket++;
        navigator.stop();
        web.stopLoading();
        web.setWebChromeClient(null);
        web.setWebViewClient(new WebViewClient());
        ViewGroup parent = (ViewGroup) web.getParent();
        if (parent != null) parent.removeView(web);
        web.removeAllViews();
        web.destroy();
    }
}
