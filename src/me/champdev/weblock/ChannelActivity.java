package me.champdev.weblock;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/** The app's first screen: type a site address and use the site as a channel. */
public class ChannelActivity extends Activity implements ChannelWebView.Listener {
    private static final int REQ_PLAY = 11;

    private ChannelScreen screen;
    private ChannelWebView engine;
    private String origin, currentUrl, baseUrl, lastError;
    private boolean playerOpen;
    private final List<ChannelData.Item> items = new ArrayList<>();
    private boolean paginationEnded;
    private final LinkedList<String> history = new LinkedList<>();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView web = new WebView(new android.view.ContextThemeWrapper(
            getApplicationContext(), R.style.AppTheme));
        try {
            ChannelScripts scripts = new ChannelScripts(getAssets());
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
            @Override public void loadMore() { if (engine != null) engine.loadMore(); }
            @Override public void home() { startActivity(new Intent(ChannelActivity.this, Home.class)); }
            @Override public void chooseRecent(String value) { ChannelActivity.this.openAddress(value); }
        });
        screen.setRecents(ChannelSites.recent());
        setContentView(screen.view());
        getWindow().setStatusBarColor(Home.BG);
        getWindow().setNavigationBarColor(Home.BG);
        String initial = getIntent().getStringExtra("site");
        if (initial != null) openAddress(initial);
        else if (getIntent().getBooleanExtra("add", false)) screen.focusAddress();
    }

    private void openAddress(String value) {
        String normalized = SiteAddress.normalize(value);
        if (normalized == null) {
            screen.setError("Введите корректный адрес сайта");
            return;
        }
        origin = SiteAddress.origin(normalized);
        currentUrl = normalized;
        baseUrl = normalized;
        items.clear();
        paginationEnded = false;
        history.clear();
        ChannelSites.remember(normalized);
        screen.setAddress(normalized);
        screen.resetChannel();
        engine.open(normalized, origin);
    }

    private void search(String query) {
        if (engine == null) return;
        paginationEnded = false;
        engine.search(query, "На этом сайте не найдено поле поиска");
    }

    private void run(ChannelData.Operation value) {
        if (value == null) return;
        if (value.url != null && !value.url.equals(currentUrl) && currentUrl != null) {
            history.push(currentUrl);
        }
        paginationEnded = false;
        engine.apply(value);
    }

    private void clearOperations() {
        history.clear();
        screen.clearOperations();
        paginationEnded = false;
        if (baseUrl != null) engine.open(baseUrl, origin);
    }

    private void retry() {
        lastError = null;
        items.clear();
        paginationEnded = false;
        screen.resetChannel();
        if (engine != null) engine.retry();
    }

    private void openSite() {
        if (currentUrl == null) return;
        String host = Uri.parse(currentUrl).getHost();
        startActivity(WebActivity.open(this, host == null ? "Сайт" : host, currentUrl, currentUrl));
    }

    private void openItem(ChannelData.Item item) {
        if (engine == null || item == null) return;
        screen.setLoading("Ищу видео…");
        engine.openItem(item);
    }

    @Override public void onLoading(String message) {
        lastError = null;
        screen.setLoading(message);
    }

    @Override public void onChannel(ChannelData.Scan scan, ChannelData.Structure structure, boolean append) {
        currentUrl = scan.documentUrl;
        lastError = null;
        if (!append) items.clear();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ChannelData.Item old : items) seen.add(old.pageUrl);
        for (ChannelData.Item item : scan.items) {
            if (seen.add(item.pageUrl)) items.add(item);
        }
        ChannelData.Scan merged = new ChannelData.Scan(scan.documentUrl, new ArrayList<>(items));
        boolean hasMore = !paginationEnded && structure != null && structure.pagination != null;
        screen.setChannel(merged, structure, hasMore, append);
    }

    @Override public void onPaginationLoading() {
        screen.setLoadingMore();
    }

    @Override public void onPaginationEnd() {
        paginationEnded = true;
        screen.setPaginationEnd();
    }

    @Override public void onPaginationError(String message) {
        screen.setPaginationError(message);
    }

    @Override public void onVideo(String url, boolean dash, String mime,
                                  Map<String, String> headers, String title,
                                  List<String> subtitles) {
        if (playerOpen) return;
        playerOpen = true;
        Intent player = PlayerActivity.open(this, url, dash, headers, subtitles, title)
            .putExtra("noCookie", true)
            .putExtra("forceMime", mime == null ? "" : mime);
        startActivityForResult(player, REQ_PLAY);
    }

    @Override public void onChannelError(String message) {
        lastError = message;
        screen.setError(message);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PLAY) return;
        playerOpen = false;
        screen.clearLoading();
    }

    @Override protected void onPause() {
        if (engine != null) engine.pause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (engine != null) engine.resume();
    }

    @Override public void onBackPressed() {
        if (!history.isEmpty()) {
            String previous = history.pop();
            items.clear();
            paginationEnded = false;
            screen.setLoading("Возвращаюсь…");
            engine.open(previous, origin);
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
        if (engine != null) engine.destroy();
        super.onDestroy();
    }
}
