package me.champdev.weblock;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** The app's first screen: type a site address and use the site as a channel. */
public class ChannelActivity extends Activity implements ChannelWebView.Listener {
    private static final int REQ_PLAY = 11;

    private ChannelScreen screen;
    private ChannelWebView engine, detail;
    private ChannelScripts scripts;
    private int detailTicket;
    private String origin, currentUrl, baseUrl, lastError, unavailableUrl;
    private String initialSearch, initialSiteItem, playerItem;
    private boolean playerOpen;
    private final Deque<Route> history = new ArrayDeque<>();
    private ChannelData.Item openedItem;
    private int sourceRefreshes;

    private static final class Route {
        final ChannelRoute browser;
        final ChannelScreen.SavedRoute screen;

        Route(ChannelRoute browser, ChannelScreen.SavedRoute screen) {
            this.browser = browser; this.screen = screen;
        }
    }

    private WebView newWebView() {
        WebView web = new WebView(new android.view.ContextThemeWrapper(getApplicationContext(), R.style.AppTheme));
        web.setFocusable(false);
        web.setFocusableInTouchMode(false);
        web.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        return web;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView web = newWebView();
        try {
            scripts = new ChannelScripts(getAssets());
            engine = new ChannelWebView(web, scripts, this);
        } catch (IOException error) {
            Toast.makeText(this, "Не удалось загрузить механизм канала", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        screen = new ChannelScreen(this, web, new ChannelScreen.Actions() {
            @Override public void openAddress(String value) { ChannelActivity.this.openAddress(value); }
            @Override public void search(String query) { ChannelActivity.this.search(query); }
            @Override public void operation(ChannelData.Operation value) { ChannelActivity.this.run(value); }
            @Override public void clearOperations() { ChannelActivity.this.clearOperations(); }
            @Override public void retry() { ChannelActivity.this.retry(); }
            @Override public void openSite() { ChannelActivity.this.openSite(); }
            @Override public void openItem(ChannelData.Item value) { ChannelActivity.this.openItem(value); }
            @Override public void loadMore(boolean manual) { if (engine != null) engine.loadMore(manual); }
            @Override public void home() { startActivity(new Intent(ChannelActivity.this, Home.class)); }
            @Override public void chooseRecent(String value) { ChannelActivity.this.openAddress(value); }
        });
        screen.setRecents(ChannelSites.recent());
        setContentView(screen.view());
        getWindow().setStatusBarColor(Home.BG);
        getWindow().setNavigationBarColor(Home.BG);
        String initial = getIntent().getStringExtra("site");
        if (initial != null) {
            String target = ChannelDetail.trustedAction(getIntent().getStringExtra("siteBrowse"), initial);
            initialSearch = getIntent().getStringExtra("siteSearch");
            initialSiteItem = ChannelDetail.trusted(getIntent().getStringExtra("siteItemUrl"), initial);
            openAddress(initial, target, getIntent().getStringExtra("siteLabel"));
        } else if (getIntent().getBooleanExtra("add", false)) screen.focusAddress();
    }

    private void openAddress(String value) {
        initialSearch = initialSiteItem = null;
        openAddress(value, null, null);
    }

    private void openAddress(String value, String target, String label) {
        String normalized = SiteAddress.normalize(value);
        if (normalized == null) {
            screen.setError("Введите корректный адрес сайта");
            return;
        }
        origin = SiteAddress.origin(normalized);
        currentUrl = target == null ? normalized : target;
        baseUrl = normalized;
        clearHistory();
        closeDetail();
        openedItem = null;
        sourceRefreshes = 0;
        ChannelSites.remember(normalized);
        screen.setAddress(currentUrl);
        screen.resetChannel();
        screen.selectRoute(label, null);
        engine.open(currentUrl, origin);
    }

    private void search(String query) {
        if (engine == null || query == null || query.trim().isEmpty()) return;
        pushRoute(query.trim(), null);
        engine.search(query, "На этом сайте не найдено поле поиска");
    }

    private void pushRoute(String label, String operationId) {
        ChannelRoute browser = engine.snapshot();
        if (browser != null) history.push(new Route(browser, screen.holdRoute()));
        screen.selectRoute(label, operationId);
    }

    private void clearHistory() {
        for (Route route : history) screen.discard(route.screen);
        history.clear();
    }

    private void run(ChannelData.Operation value) {
        if (value == null) return;
        pushRoute(value.label, value.id);
        engine.apply(value);
    }

    private void clearOperations() {
        clearHistory();
        screen.resetChannel();
        if (baseUrl != null) engine.open(baseUrl, origin);
    }

    private void retry() {
        lastError = null;
        screen.resetChannel();
        if (engine != null) engine.retry();
    }

    private void openSite() {
        if (currentUrl == null) return;
        String target = unavailableUrl == null ? currentUrl : unavailableUrl;
        String host = Uri.parse(target).getHost();
        startActivity(WebActivity.open(this, host == null ? "Сайт" : host, target, target));
    }

    private void openItem(ChannelData.Item item) {
        if (engine == null || item == null) return;
        if (item.itemType == ChannelData.ItemType.CATALOG) {
            pushRoute(item.title, null);
            engine.open(item.pageUrl, origin);
            return;
        }
        openedItem = item;
        sourceRefreshes = 0;
        requestItem(item, "Ищу видео…");
    }

    private void requestItem(ChannelData.Item item, String status) {
        closeDetail();
        int ticket = detailTicket;
        screen.showOpening(status);
        WebView web = newWebView();
        screen.attachDetail(web);
        detail = new ChannelWebView(web, scripts, new DetailCallbacks(ticket));
        detail.openItem(item);
    }

    private void closeDetail() {
        detailTicket++;
        if (detail != null) detail.destroy();
        detail = null;
    }

    private final class DetailCallbacks implements ChannelWebView.Listener {
        final int ticket;
        DetailCallbacks(int ticket) { this.ticket = ticket; }
        private boolean current() { return ticket == detailTicket && detail != null; }

        @Override public void onVideo(String url, boolean dash, String mime, Map<String, String> headers,
                                      String title, List<String> subtitles, String qualities) {
            if (current()) ChannelActivity.this.onVideo(url, dash, mime, headers, title, subtitles, qualities);
        }

        @Override public void onInferredCatalog(String url) {
            if (!current()) return;
            closeDetail();
            ChannelActivity.this.onInferredCatalog(url);
        }

        @Override public void onChannelError(String message) {
            if (!current()) return;
            closeDetail();
            openedItem = null;
            screen.setError(message);
        }

        @Override public void onUnavailable(String url, String message, boolean append) {
            if (!current()) return;
            closeDetail();
            openedItem = null;
            unavailableUrl = SiteAddress.normalize(url);
            screen.setError(message);
        }
    }

    @Override public void onLoading(String message) {
        lastError = null;
        unavailableUrl = null;
        screen.setLoading(message);
    }

    @Override public boolean onChannel(ChannelData.Scan scan, ChannelData.Structure structure, boolean append) {
        ChannelCatalogTypes.apply(scan.items);
        if (openedItem == null) screen.hideOpening();
        if (!screen.setChannel(scan, structure, append)) return false;
        unavailableUrl = null;
        currentUrl = scan.documentUrl;
        if (!append) screen.setAddress(currentUrl);
        lastError = null;
        if (!append && !scan.preview && initialSearch != null) {
            String label = initialSearch, item = initialSiteItem;
            initialSearch = initialSiteItem = null;
            App.main.post(() -> searchSiteLabel(label, item));
        }
        return true;
    }

    @Override public void onInferredCatalog(String url) {
        ChannelCatalogTypes.remember(url, ChannelData.ItemType.CATALOG);
        String title = openedItem == null ? "" : openedItem.title;
        openedItem = null;
        pushRoute(title, null);
        engine.open(url, origin);
    }

    @Override public void onReading(boolean append) {
        screen.setReading(append);
    }

    @Override public void onPaginationLoading() {
        screen.setLoadingMore();
    }

    @Override public void onPaginationEnd() {
        screen.setPaginationEnd();
    }

    @Override public void onPaginationError(String message) {
        screen.setPaginationError(message);
    }

    @Override public void onVideo(String url, boolean dash, String mime,
                                  Map<String, String> headers, String title,
                                  List<String> subtitles, String qualities) {
        if (playerOpen) return;
        if (openedItem != null && openedItem.itemType == ChannelData.ItemType.UNKNOWN) {
            ChannelCatalogTypes.remember(openedItem.pageUrl, ChannelData.ItemType.VIDEO);
        }
        playerOpen = true;
        playerItem = openedItem == null ? null : ChannelItems.key(openedItem.pageUrl);
        String snapshot = detail == null ? null : detail.siteSnapshot();
        closeDetail();
        screen.hideOpening();
        Intent player = PlayerActivity.open(this, url, dash, headers, subtitles, title)
            .putExtra("noCookie", true)
            .putExtra("qualities", qualities == null ? "" : qualities)
            .putExtra("forceMime", mime == null ? "" : mime);
        startActivityForResult(SiteVideoContext.attach(player, baseUrl, playerItem, snapshot), REQ_PLAY);
    }

    @Override public void onChannelError(String message) {
        lastError = message;
        screen.setError(message);
    }

    @Override public void onUnavailable(String url, String message, boolean append) {
        unavailableUrl = SiteAddress.normalize(url);
        if (!append && openedItem == null) screen.resetChannel();
        onChannelError(message);
        if (append) screen.setPaginationError(message);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PLAY) return;
        playerOpen = false;
        if (resultCode == PlayerActivity.RESULT_SITE_ACTION) {
            receiveSiteAction(data);
            return;
        }
        if (resultCode == PlayerActivity.RESULT_SOURCE_RETRY && openedItem != null && sourceRefreshes < 4) {
            sourceRefreshes++;
            requestItem(openedItem, sourceRefreshes == 1 ? "Обновляю видео…" : "Пробую другой источник…");
            return;
        }
        screen.hideOpening();
        if (resultCode == PlayerActivity.RESULT_SOURCE_RETRY) {
            openedItem = null;
            sourceRefreshes = 0;
            screen.setError("Не удалось открыть видео. Выберите его ещё раз.");
            return;
        }
        openedItem = null;
        sourceRefreshes = 0;
        screen.ensureFocusNow();
    }

    private void receiveSiteAction(Intent data) {
        String original = playerItem;
        SiteVideoContext.Choice choice = SiteVideoContext.choice(data, baseUrl, original);
        playerItem = null;
        openedItem = null;
        sourceRefreshes = 0;
        if (choice == null) return;
        switch (choice.action) {
            case PLAY:
                openItem(new ChannelData.Item("", null, choice.label, choice.url, null, -1,
                    java.util.Collections.emptyList(), ChannelData.ItemType.VIDEO, original));
                break;
            case BROWSE:
                pushRoute(choice.label, null);
                engine.open(choice.url, origin);
                break;
            case SEARCH:
                searchSiteLabel(choice.label, original);
                break;
        }
    }

    private void searchSiteLabel(String label, String original) {
        if (engine.hasSearch()) search(label);
        else {
            Toast.makeText(this, App.t(R.string.player_site_no_search), Toast.LENGTH_LONG).show();
            if (original != null) startActivity(WebActivity.open(this, baseUrl, baseUrl, original));
        }
    }

    @Override protected void onPause() {
        if (engine != null) engine.pause();
        if (detail != null) detail.pause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (engine != null) engine.resume();
        if (detail != null) detail.resume();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && screen != null) screen.ensureFocusNow();
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && screen != null) {
            switch (event.getKeyCode()) {
                case android.view.KeyEvent.KEYCODE_DPAD_UP:
                case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
                case android.view.KeyEvent.KEYCODE_ENTER:
                case android.view.KeyEvent.KEYCODE_NUMPAD_ENTER:
                    screen.ensureFocusNow();
                    break;
                default:
                    break;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() {
        if (openedItem != null) {
            closeDetail();
            openedItem = null;
            sourceRefreshes = 0;
            screen.hideOpening();
            screen.ensureFocusNow();
            return;
        }
        if (!history.isEmpty()) {
            Route previous = history.pop();
            currentUrl = previous.browser.current;
            origin = previous.browser.origin;
            lastError = unavailableUrl = null;
            screen.restoreRoute(previous.screen, currentUrl);
            engine.restore(previous.browser);
            return;
        }
        if (lastError != null && baseUrl != null) {
            screen.setLoading("Повторяю…");
            engine.open(baseUrl, origin);
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        closeDetail();
        if (screen != null) {
            clearHistory();
            screen.close();
        }
        if (engine != null) engine.destroy();
        super.onDestroy();
    }
}
