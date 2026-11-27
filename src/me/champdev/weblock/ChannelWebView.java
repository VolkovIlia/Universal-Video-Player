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
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** One browser session for a channel: scans the catalog, performs its operations, and hands video off. */
@SuppressLint("SetJavaScriptEnabled")
final class ChannelWebView {
    interface Listener {
        void onLoading(String message);
        void onChannel(ChannelData.Scan scan, ChannelData.Structure structure, boolean append);
        void onStructureChanged();
        void onPaginationLoading();
        void onPaginationEnd();
        void onPaginationError(String message);
        void onVideo(String url, boolean dash, String mime, Map<String, String> headers, String title,
                     List<String> subtitles, String qualities);
        void onChannelError(String message);
    }

    private final WebView web;
    private final ChannelScripts scripts;
    private final Sniffer sniffer = new Sniffer(this::videoSeen, this::captureVideo);
    private final Listener listener;
    private final AtomicInteger generation = new AtomicInteger();
    private ChannelData.Structure structure;
    private String origin, channelUrl, pageUrl, structureKey;
    private boolean detail, destroyed, handed, pageError, captureQueued, autoFollowed;
    private boolean appendMode, loadingMore, lastAppend, directLoads, silentRefresh, scanningStructure, scanQueued, operationPending;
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
        detail = false; handed = false; pageError = false;
        String nextOrigin = knownOrigin == null ? SiteAddress.origin(normalized) : knownOrigin;
        boolean sameSite = structure != null && origin != null && origin.equals(nextOrigin);
        if (!sameSite) { structure = null; structureKey = null; structureValidated = false; }
        scanningStructure = false;
        scanAttempts = 0; appendMode = false; loadingMore = false; scanQueued = false; operationPending = false;
        directLoads = Warp.state == Warp.State.OFF || Warp.state == Warp.State.FAILED;
        loadedPages.clear(); channelUrl = normalized;
        origin = nextOrigin;
        lastScan = null;
        ChannelCache.Entry cached = sameSite ? null : ChannelCache.load(normalized);
        silentRefresh = cached != null;
        if (cached != null) {
            structure = cached.structure; lastScan = cached.scan;
            structureKey = ChannelCache.signature(cached.structure);
            listener.onChannel(cached.scan, cached.structure, false);
        } else if (!sameSite) listener.onLoading("Открываю сайт…");
        load(normalized);
    }

    void openItem(ChannelData.Item item) {
        if (item == null || item.pageUrl == null) return;
        generation.incrementAndGet();
        detail = true; loadingMore = false; appendMode = false; scanQueued = false; web.stopLoading();
        handed = false; pageError = false; videoAttempts = 0;
        pageUrl = item.pageUrl; sniffer.fresh();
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
            if (next == null) { listener.onPaginationEnd(); return; }
            if (next.equals(web.getUrl()) || loadedPages.contains(next)) {
                if (scanningStructure) return;
                listener.onPaginationEnd();
                return;
            }
            loadingMore = true;
            appendMode = true;
            scanQueued = false;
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
        generation.incrementAndGet();
        scanQueued = false;
        String script = scripts.action(operation, input);
        if (script == null) {
            refreshStructure();
            listener.onChannelError("Сайт не показал этот элемент управления");
            return;
        }
        appendMode = append; operationPending = !append;
        if (!append) {
            loadedPages.clear(); loadingMore = false;
            listener.onLoading(operation.kind == ChannelData.Kind.SEARCH ? "Ищу…" : "Применяю фильтр…");
            final int ticket = generation.get();
            web.postDelayed(() -> { if (operationPending && ticket == generation.get() && !detail && !destroyed) { scanQueued = false; scanNow(); } },
                operation.kind == ChannelData.Kind.SEARCH ? 6000 : 4000);
        }
        web.evaluateJavascript(script, value -> {
            if (!"{\"found\":true}".equals(JsonWire.normalize(JsonWire.unwrap(value)))) {
                if (operation.opener != null) {
                    dispatch(new ChannelData.Operation(operation.id, operation.kind, operation.opener,
                        null, ChannelData.Interaction.CLICK, operation.timeoutMs, operation.label, null,
                        operation.value), input, append);
                } else {
                    operationPending = false;
                    refreshStructure();
                    listener.onChannelError("Сайт изменил страницу; обновите канал");
                }
                return;
            }
            if (operation.kind == ChannelData.Kind.FILTER) {
                web.postDelayed(ChannelWebView.this::refreshStructure, 900);
            }
            scheduleScan(operation.kind == ChannelData.Kind.SEARCH ? 1800 : 1200);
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
            return !SiteAddress.sameOrigin(origin, request.getUrl().toString());
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            sniffer.request(request.getUrl().toString(), request.getRequestHeaders());
            String host = request.getUrl().getHost();
            if (host == null || request.isForMainFrame() || !AdBlock.enabled()
                || !AdBlock.blocked(host) || SiteAddress.sameOrigin(origin, "https://" + host)) return null;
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
                if (pageUrl != null && !pageUrl.equals(SiteAddress.normalize(url))) return;
                videoAttempts = 0; queueCapture(1200);
            } else {
                channelUrl = url; scanAttempts = 0;
                if (!loadingMore && !silentRefresh && structure == null) listener.onLoading("Строю канал…");
                scheduleScan(500);
            }
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request,
                                              android.webkit.WebResourceError error) {
            if (!request.isForMainFrame() || String.valueOf(error.getDescription()).contains("ERR_ABORTED")) {
                return;
            }
            if (detail && pageUrl != null && !pageUrl.equals(SiteAddress.normalize(request.getUrl().toString()))) {
                return;
            }
            pageError = true;
            boolean append = loadingMore;
            loadingMore = false; appendMode = false;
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
            ChannelData.Result<ChannelData.Scan> parsed = ChannelData.parseScan(JsonWire.unwrap(value));
            if (!parsed.ok()) { retryScan("Не удалось прочитать каталог: " + parsed.error); return; }
            if (parsed.value.items.isEmpty()) { retryScan("На этой странице пока нет карточек"); return; }
            scanAttempts = 0; lastScan = parsed.value; operationPending = false;
            lastAppend = appendMode; appendMode = false; loadingMore = false; silentRefresh = false;
            loadedPages.add(SiteAddress.normalize(parsed.value.documentUrl));
            listener.onChannel(parsed.value, structure, lastAppend);
            if (!structureValidated || structure == null) scanStructure(ticket);
            else { ChannelCache.save(parsed.value, structure); android.util.Log.i("channel", "structure reused " + parsed.value.documentUrl); }
            structureValidated = true;
        });
    }

    private void scheduleScan(long delay) {
        if (scanQueued || destroyed || detail) return;
        scanQueued = true; int ticket = generation.get();
        web.postDelayed(() -> { if (ticket == generation.get()) { scanQueued = false; scanNow(); } }, delay);
    }

    private void retryScan(String finalError) {
        if (++scanAttempts < 10) { scheduleScan(scanAttempts < 4 ? 600 : 1000); return; }
        boolean append = appendMode; operationPending = false;
        loadingMore = false; appendMode = false; if (append) listener.onPaginationError(finalError);
        else listener.onChannelError(finalError);
    }

    private void scanStructure(int ticket) {
        android.util.Log.i("channel", "structure scan");
        scanningStructure = true;
        web.evaluateJavascript(scripts.structure(), value -> {
            if (ticket != generation.get() || destroyed) { scanningStructure = false; return; }
            ChannelData.Result<ChannelData.Structure> parsed = ChannelData.parseStructure(JsonWire.unwrap(value));
            if (!parsed.ok()) { scanningStructure = false; return; }
            scanningStructure = false;
            String next = ChannelCache.signature(parsed.value);
            boolean changed = structureKey != null && next != null && !structureKey.equals(next);
            boolean first = structureKey == null;
            structure = parsed.value;
            structureValidated = true;
            if (lastScan != null) {
                if (first || changed || lastAppend) listener.onChannel(lastScan, structure, lastAppend);
                if (!lastAppend && (first || changed)) ChannelCache.save(lastScan, structure);
                if (changed) listener.onStructureChanged();
            }
            structureKey = next;
        });
    }

    private void refreshStructure() {
        if (destroyed || detail || scanningStructure) return;
        scanStructure(generation.get());
    }

    private ChannelData.Scan lastScan;
    private boolean structureValidated;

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
        web.evaluateJavascript(WebActivity.DECLARED_MEDIA, value -> {
            if (destroyed || handed || !detail) return;
            ChannelMedia declared = ChannelMedia.parse(JsonWire.unwrap(value));
            Sniffer.Hit hit = sniffer.best();
            if (hit != null && (declared == null || !declared.multipleQualities())) {
                handOff(hit);
                return;
            }
            if (declared != null && declared.url != null) {
                handed = true;
                web.evaluateJavascript("document.querySelectorAll('video,audio')" +
                    ".forEach(function(m){m.pause();});", null);
                listener.onVideo(declared.url, declared.dash, declared.mime,
                    StreamHeaders.of(web.getSettings().getUserAgentString(), null, declared.url,
                        pageUrl == null ? web.getUrl() : pageUrl), String.valueOf(web.getTitle()),
                    sniffer.subtitles(), String.valueOf(declared.qualities));
                return;
            }
            if (hit != null) {
                handOff(hit);
                return;
            }
            if (declared != null && declared.external != null && !autoFollowed) {
                autoFollowed = true;
                videoAttempts = 0;
                pageUrl = declared.external;
                web.loadUrl(declared.external);
                return;
            }
            retryVideo();
        });
    }

    private void handOff(Sniffer.Hit hit) {
        handed = true;
        sniffer.handedOff(hit);
        web.evaluateJavascript("postMessage({fp:'pause',hold:1},'*');" +
            "document.querySelectorAll('video,audio').forEach(function(m){m.pause();});", null);
        listener.onVideo(hit.url, hit.dash, Sniffer.mediaMime(hit),
            StreamHeaders.of(web.getSettings().getUserAgentString(), hit.headers, hit.url,
                pageUrl == null ? web.getUrl() : pageUrl),
            String.valueOf(web.getTitle()), sniffer.subtitles(), "");
    }

    private void retryVideo() {
        videoAttempts++;
        if (videoAttempts >= 3 && videoAttempts % 3 == 0) {
            tryCatalogFallback();
            return;
        }
        queueCapture(1000);
    }

    /** A card may lead to a category, model or search catalogue rather than one video: show that catalogue. */
    private void tryCatalogFallback() {
        if (destroyed || handed || !detail) return;
        web.evaluateJavascript(ChannelMedia.PLAYER_PRESENT, marker -> {
            if (destroyed || handed || !detail) return;
            if ("1".equals(JsonWire.unwrap(marker))) { queueCapture(1000); return; }
            final int ticket = generation.get();
            web.evaluateJavascript(scripts.scan(), value -> {
                if (destroyed || handed || !detail || ticket != generation.get()) return;
                ChannelData.Result<ChannelData.Scan> parsed = ChannelData.parseScan(JsonWire.unwrap(value));
                if (!parsed.ok() || parsed.value.items.size() < 3) { queueCapture(1000); return; }
                detail = false;
                handed = false;
                pageUrl = null;
                videoAttempts = 0;
                channelUrl = web.getUrl();
                sniffer.fresh();
                String page = SiteAddress.normalize(parsed.value.documentUrl);
                if (page != null) loadedPages.add(page);
                lastScan = parsed.value;
                listener.onChannel(parsed.value, null, false);
                scanStructure(ticket);
            });
        });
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
