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

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** One browser session for a channel: scans the catalog, performs its operations, and hands video off. */
@SuppressLint("SetJavaScriptEnabled")
final class ChannelWebView {
    interface Listener {
        void onLoading(String message);
        void onChannel(ChannelData.Scan scan, ChannelData.Structure structure, boolean append);
        void onPaginationLoading();
        void onPaginationEnd();
        void onPaginationError(String message);
        void onVideo(String url, boolean dash, String mime, Map<String, String> headers, String title,
                     List<String> subtitles);
        void onChannelError(String message);
    }

    private final WebView web;
    private final ChannelScripts scripts;
    private final Sniffer sniffer = new Sniffer(this::videoSeen, this::captureVideo);
    private final Listener listener;
    private final AtomicInteger generation = new AtomicInteger();
    private ChannelData.Structure structure;
    private String origin, channelUrl, pageUrl;
    private boolean detail, destroyed, handed, pageError, captureQueued, autoFollowed;
    private boolean appendMode, loadingMore, lastAppend, directLoads;
    private int scanAttempts, videoAttempts;
    private final java.util.Set<String> loadedPages = new java.util.HashSet<>();

    ChannelWebView(WebView web, ChannelScripts scripts, Listener listener) {
        this.web = web;
        this.scripts = scripts;
        this.listener = listener;
        configure();
    }

    WebView view() { return web; }

    void open(String url, String knownOrigin) {
        String normalized = SiteAddress.normalize(url);
        if (normalized == null) {
            listener.onChannelError("Некорректный адрес сайта");
            return;
        }
        generation.incrementAndGet();
        detail = false;
        handed = false;
        pageError = false;
        structure = null;
        scanAttempts = 0;
        appendMode = false;
        loadingMore = false;
        directLoads = Warp.state == Warp.State.OFF || Warp.state == Warp.State.FAILED;
        loadedPages.clear();
        channelUrl = normalized;
        origin = knownOrigin == null ? SiteAddress.origin(normalized) : knownOrigin;
        listener.onLoading("Открываю сайт…");
        load(normalized);
    }

    void openItem(ChannelData.Item item) {
        if (item == null || item.pageUrl == null) return;
        generation.incrementAndGet();
        detail = true;
        handed = false;
        pageError = false;
        videoAttempts = 0;
        pageUrl = item.pageUrl;
        sniffer.fresh();
        listener.onLoading("Ищу видео…");
        load(item.pageUrl);
        queueCapture(1800);
    }

    void search(String query, String fallback) {
        if (structure == null || structure.search == null) {
            listener.onChannelError(fallback);
            return;
        }
        String value = query == null ? "" : query.trim();
        if (value.isEmpty()) {
            listener.onChannelError("Введите запрос");
            return;
        }
        dispatch(structure.search, value);
    }

    void apply(ChannelData.Operation operation) {
        if (operation == null) return;
        if (operation.url != null && (operation.kind == ChannelData.Kind.CATEGORY
            || operation.kind == ChannelData.Kind.TAG
            || operation.kind == ChannelData.Kind.FILTER
            || operation.kind == ChannelData.Kind.SORT
            || operation.kind == ChannelData.Kind.PAGINATION)) {
            open(operation.url, origin);
            return;
        }
        dispatch(operation, null);
    }

    void retry() {
        if (channelUrl != null) open(channelUrl, origin);
    }

    /** Loads the site's next catalog page and appends it; URL pagination and click/scroll pagination are both supported. */
    void loadMore() {
        if (destroyed || detail || loadingMore) return;
        if (structure == null || structure.pagination == null) {
            listener.onPaginationEnd();
            return;
        }
        ChannelData.Operation page = structure.pagination;
        if (page.url != null) {
            String next = SiteAddress.normalize(page.url);
            if (next == null || next.equals(web.getUrl()) || loadedPages.contains(next)) {
                listener.onPaginationEnd();
                return;
            }
            loadingMore = true;
            appendMode = true;
            pageError = false;
            handed = false;
            scanAttempts = 0;
            channelUrl = next;
            generation.incrementAndGet();
            listener.onPaginationLoading();
            load(next);
            return;
        }
        loadingMore = true;
        listener.onPaginationLoading();
        dispatch(page, null, true);
    }

    private void dispatch(ChannelData.Operation operation, String input) {
        dispatch(operation, input, false);
    }

    private void dispatch(ChannelData.Operation operation, String input, boolean append) {
        String script = scripts.action(operation, input);
        if (script == null) {
            listener.onChannelError("Сайт не показал этот элемент управления");
            return;
        }
        appendMode = append;
        if (!append) {
            loadedPages.clear();
            loadingMore = false;
            listener.onLoading(operation.kind == ChannelData.Kind.SEARCH ? "Ищу…" : "Применяю фильтр…");
        }
        web.evaluateJavascript(script, value -> {
            if (!"{\"found\":true}".equals(normalizeJson(unwrap(value)))) {
                if (operation.opener != null) {
                    dispatch(new ChannelData.Operation(operation.id, operation.kind, operation.opener,
                        null, ChannelData.Interaction.CLICK, operation.timeoutMs, operation.label, null),
                        input, append);
                } else {
                    listener.onChannelError("Сайт изменил страницу; обновите канал");
                }
                return;
            }
            web.postDelayed(this::scanNow, operation.kind == ChannelData.Kind.SEARCH ? 1800 : 1200);
        });
    }

    private void configure() {
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        if (android.os.Build.VERSION.SDK_INT >= 33) settings.setAlgorithmicDarkeningAllowed(true);
        else if (android.os.Build.VERSION.SDK_INT >= 29) settings.setForceDark(WebSettings.FORCE_DARK_ON);
        settings.setUserAgentString(settings.getUserAgentString()
            .replace("; wv", "").replace(" Version/4.0", ""));
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setBackgroundColor(Home.BG);
        web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String scheme = String.valueOf(request.getUrl().getScheme()).toLowerCase();
            if (scheme.equals("about") || scheme.equals("data") || scheme.equals("blob")
                || scheme.equals("javascript")) return false;
            if (!scheme.equals("http") && !scheme.equals("https")) return true;
            if (request.isForMainFrame() && request.isRedirect()) return false;
            return !sameOrigin(request.getUrl().toString());
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            sniffer.request(request.getUrl().toString(), request.getRequestHeaders());
            String host = request.getUrl().getHost();
            if (host == null || request.isForMainFrame() || !AdBlock.enabled()
                || !AdBlock.blocked(host) || sameOrigin("https://" + host)) return null;
            return new WebResourceResponse("text/plain", "utf-8",
                new ByteArrayInputStream(new byte[0]));
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
            pageError = false;
            String started = SiteAddress.origin(url);
            if (started != null) origin = started;
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (pageError || destroyed) return;
            origin = SiteAddress.origin(url);
            if (detail) {
                videoAttempts = 0;
                queueCapture(1200);
            } else {
                channelUrl = url;
                scanAttempts = 0;
                if (!loadingMore) listener.onLoading("Строю канал…");
                view.postDelayed(ChannelWebView.this::scanNow, 500);
            }
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request,
                                              android.webkit.WebResourceError error) {
            if (!request.isForMainFrame() || String.valueOf(error.getDescription()).contains("ERR_ABORTED")) {
                return;
            }
            pageError = true;
            boolean append = loadingMore;
            loadingMore = false;
            appendMode = false;
            if (append) listener.onPaginationError("Следующая страница не загрузилась");
            else listener.onChannelError("Сайт не открылся. Проверьте соединение и повторите.");
        }
    }

    private static final class Chrome extends WebChromeClient {
        @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean gesture, Message resultMsg) {
            WebView popup = new WebView(view.getContext());
            popup.getSettings().setJavaScriptEnabled(false);
            popup.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView popupView, WebResourceRequest request) {
                    return true;
                }
            });
            ((WebView.WebViewTransport) resultMsg.obj).setWebView(popup);
            resultMsg.sendToTarget();
            view.postDelayed(popup::destroy, 5000);
            return true;
        }
    }

    private void load(String url) {
        final boolean[] started = {false};
        final String host = Uri.parse(url).getHost();
        final boolean bypass = Warp.bypassed(host);
        Runnable open = () -> {
            if (started[0] || destroyed) return;
            started[0] = true;
            web.loadUrl(url);
        };
        if (directLoads || bypass || Warp.state == Warp.State.OFF || Warp.state == Warp.State.FAILED) {
            started[0] = true;
            Warp.route(false, () -> {
                if (!destroyed) web.loadUrl(url);
            });
            return;
        }
        Warp.whenSettled(() -> {
            if (started[0]) return;
            Warp.route(Warp.state == Warp.State.ON && !bypass, open);
        });
        // A failing WARP endpoint can take 40 s to fail; don't hold the catalog hostage.
        App.main.postDelayed(() -> {
            if (started[0] || destroyed) return;
            directLoads = true;
            Warp.route(false, open);
        }, 1500);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
    }

    private void scanNow() {
        if (destroyed || detail) return;
        String current = web.getUrl();
        if (current == null || SiteAddress.normalize(current) == null) {
            retryScan("Сайт ещё открывается");
            return;
        }
        final int ticket = generation.get();
        web.evaluateJavascript(scripts.scan(), value -> {
            if (ticket != generation.get() || destroyed) return;
            ChannelData.Result<ChannelData.Scan> parsed = ChannelData.parseScan(unwrap(value));
            if (!parsed.ok()) {
                retryScan("Не удалось прочитать каталог: " + parsed.error);
                return;
            }
            if (parsed.value.items.isEmpty()) {
                retryScan("На этой странице пока нет карточек");
                return;
            }
            scanAttempts = 0;
            lastScan = parsed.value;
            lastAppend = appendMode;
            appendMode = false;
            loadingMore = false;
            loadedPages.add(SiteAddress.normalize(parsed.value.documentUrl));
            listener.onChannel(parsed.value, structure, lastAppend);
            scanStructure(ticket);
        });
    }

    private void retryScan(String finalError) {
        if (++scanAttempts < 10) {
            web.postDelayed(this::scanNow, scanAttempts < 4 ? 600 : 1000);
        } else {
            boolean append = appendMode;
            loadingMore = false;
            appendMode = false;
            if (append) listener.onPaginationError(finalError);
            else listener.onChannelError(finalError);
        }
    }

    private void scanStructure(int ticket) {
        web.evaluateJavascript(scripts.structure(), value -> {
            if (ticket != generation.get() || destroyed) return;
            ChannelData.Result<ChannelData.Structure> parsed = ChannelData.parseStructure(unwrap(value));
            if (!parsed.ok()) return;
            structure = parsed.value;
            if (lastScan != null) listener.onChannel(lastScan, structure, lastAppend);
        });
    }

    private ChannelData.Scan lastScan;

    private void videoSeen() {
        if (!detail || destroyed) return;
        queueCapture(700);
    }

    private void queueCapture(long delay) {
        if (destroyed || handed || captureQueued) return;
        captureQueued = true;
        web.postDelayed(() -> {
            captureQueued = false;
            captureVideo();
        }, delay);
    }

    private void captureVideo() {
        if (destroyed || handed || !detail) return;
        if (videoAttempts == 0 || videoAttempts % 4 == 0) {
            web.evaluateJavascript(scripts.activatePlayer(), null);
        }
        Sniffer.Hit hit = sniffer.best();
        if (hit != null) {
            handed = true;
            sniffer.handedOff(hit);
            web.evaluateJavascript("postMessage({fp:'pause',hold:1},'*');" +
                "document.querySelectorAll('video,audio').forEach(function(m){m.pause();});", null);
            listener.onVideo(hit.url, hit.dash,
                hit.dash ? "application/dash+xml" : "application/x-mpegURL",
                headers(hit.headers, hit.url), String.valueOf(web.getTitle()), sniffer.subtitles());
            return;
        }
        web.evaluateJavascript(WebActivity.DECLARED_MEDIA, value -> {
            if (destroyed || handed || !detail) return;
            String text = unwrap(value);
            if (text == null) {
                retryVideo();
                return;
            }
            try {
                JSONObject media = new JSONObject(text);
                String url = media.optString("url", "");
                if (!url.isEmpty() && url.matches("(?i)^https?://.+")) {
                    handed = true;
                    web.evaluateJavascript("document.querySelectorAll('video,audio')" +
                        ".forEach(function(m){m.pause();});", null);
                    String mime = media.optString("mime", "");
                    listener.onVideo(url, media.optBoolean("dash"), mime,
                        headers(Collections.emptyMap(), url), String.valueOf(web.getTitle()),
                        sniffer.subtitles());
                    return;
                }
                String external = media.optString("external", "");
                if (!autoFollowed && external.matches("(?i)^https?://.+")) {
                    autoFollowed = true;
                    videoAttempts = 0;
                    pageUrl = external;
                    web.loadUrl(external);
                    return;
                }
            } catch (Exception ignored) { }
            retryVideo();
        });
    }

    private void retryVideo() {
        if (++videoAttempts < 45) queueCapture(1000);
        else listener.onChannelError("Видео не найдено. Вернитесь в канал или откройте страницу заново.");
    }

    private Map<String, String> headers(Map<String, String> observed, String mediaUrl) {
        Map<String, String> values = new HashMap<>();
        values.put("User-Agent", web.getSettings().getUserAgentString());
        values.put("Icy-MetaData", "1");
        values.put("Accept", "*/*");
        values.put("Accept-Language", "en-US,en;q=0.9");
        String referer = observed == null ? null : header(observed, "Referer");
        String origin = observed == null ? null : header(observed, "Origin");
        if (referer == null) referer = pageUrl == null ? web.getUrl() : pageUrl;
        if (referer != null) values.put("Referer", referer);
        if (origin == null && referer != null) {
            String refererOrigin = SiteAddress.origin(referer);
            String mediaOrigin = SiteAddress.origin(mediaUrl);
            if (refererOrigin != null && !refererOrigin.equals(mediaOrigin)) origin = refererOrigin;
        }
        if (origin != null) values.put("Origin", origin);
        return values;
    }

    private static String header(Map<String, String> values, String name) {
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) return entry.getValue();
        }
        return null;
    }

    private boolean sameOrigin(String url) {
        String target = SiteAddress.origin(url);
        return origin != null && target != null && origin.equals(target);
    }

    private static String unwrap(String raw) {
        if (raw == null || raw.equals("null")) return null;
        try {
            Object value = new JSONTokener(raw).nextValue();
            return value instanceof String ? (String) value : value instanceof JSONObject ? value.toString() : null;
        } catch (Exception error) {
            return raw;
        }
    }

    private static String normalizeJson(String raw) {
        return raw == null ? "" : raw.replace(" ", "");
    }

    void pause() { web.onPause(); web.pauseTimers(); }

    void resume() { web.onResume(); web.resumeTimers(); }

    void destroy() {
        destroyed = true;
        generation.incrementAndGet();
        web.stopLoading();
        web.setWebChromeClient(null);
        web.setWebViewClient(new WebViewClient());
        ViewGroup parent = (ViewGroup) web.getParent();
        if (parent != null) parent.removeView(web);
        web.removeAllViews();
        web.destroy();
    }
}
