package me.champdev.weblock;

import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebView;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One site as a native AnantPlay channel: the app's own chrome, chips, poster tiles and player. */
public class ChannelActivity extends Home implements ChannelWebView.Listener {
    private static final int REQ_PLAY = 11;
    private static final int MAX_SOURCE_REFRESHES = 4;

    // ---- browser session and route history ----
    private ChannelWebView engine, detail;
    private ChannelScripts scripts;
    private int detailTicket;
    private String origin, currentUrl, baseUrl, lastError, unavailableUrl;
    private String initialSearch, initialSiteItem, playerItem;
    private boolean playerOpen;
    private ChannelData.Item openedItem;
    private int sourceRefreshes;
    private final Deque<Route> history = new ArrayDeque<>();

    private static final class Route {
        final ChannelRoute browser;
        final SavedRoute screen;

        Route(ChannelRoute browser, SavedRoute screen) {
            this.browser = browser;
            this.screen = screen;
        }
    }

    /** What the screen showed for one browser route, so Back can put it back before the replay confirms it. */
    private static final class SavedRoute {
        ChannelResultStore.Session session;
        ChannelData.Structure structure;
        String label = "", activeId, searchQuery = "";
        boolean ended, hasMore, loadingMore, paginationFailed;
        String paginationError, paginationStatus;
        String focusedKey;
        int firstPosition, firstTop;
    }

    // ---- screen state ----
    private ChannelResultStore store;
    private ChannelResultStore.Session session;
    private ChannelData.Structure structure;
    private String label = "", activeId, searchQuery = "";
    private String status, paginationStatus, paginationError;
    private boolean busy, loadingMore, paginationFailed, ended, hasMore, refreshing, diskFailed, prefetchPosted;
    private String focusedKey;
    private boolean addMode;
    private String addError;

    // ---- views ----
    private FrameLayout host;
    private LinearLayout shell, topBox, chipsBox, catalogBox, footer, stateBox, searchRow, addRow;
    private TextView titleView, subView, openSiteChip, resetChip, openChannelChip, stateLabel;
    private View stateSpinner;
    private EditText searchBox, addressBox;
    private ListView list;
    private ChannelGrid grid;
    private int gridWidth;
    private int catalogsShown = -1;
    private ChannelResultStore.Session catalogsSession;
    private View opening;
    private boolean focusPending, focusRetry;
    private int focusRetries;
    private boolean contentFocus, restoringFocus;
    private long lastNavKeyAt;

    private final ChannelGrid.Actions gridActions = new ChannelGrid.Actions() {
        @Override public void open(ChannelData.Item item) { openItem(item); }
        @Override public void focused(String key) { focusedKey = key; }
        @Override public void diskError() { if (list != null) list.post(ChannelActivity.this::diskError); }
    };

    private WebView newWebView() {
        WebView web = new WebView(new android.view.ContextThemeWrapper(getApplicationContext(), R.style.AppTheme));
        web.setFocusable(false);
        web.setFocusableInTouchMode(false);
        web.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        return web;
    }

    /** A WebView reads pages behind the screen: no key may ever land in it. */
    private View blockFocus(WebView web) {
        FrameLayout holder = new FrameLayout(this) {
            @Override public void requestChildFocus(View child, View focused) {
                if (child == web || focused == web || focused != null && inside(focused, web)) {
                    if (focused != null) focused.clearFocus();
                    return;
                }
                super.requestChildFocus(child, focused);
            }
        };
        holder.setFocusable(false);
        holder.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        holder.addView(web, new FrameLayout.LayoutParams(-1, -1));
        return holder;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView web = newWebView();
        try {
            scripts = new ChannelScripts(getAssets());
            engine = new ChannelWebView(web, scripts, this);
        } catch (IOException error) {
            Toast.makeText(this, App.t(R.string.channel_engine_failed), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        buildViews(web);
        String initial = getIntent().getStringExtra("site");
        if (initial != null) {
            String directItem = ChannelDetail.trusted(getIntent().getStringExtra("siteOpenItem"), initial);
            if (directItem != null) {
                openDirect(initial, directItem, getIntent().getStringExtra("siteOpenTitle"), getIntent().getStringExtra("siteOpenPoster"));
                return;
            }
            String target = ChannelDetail.trustedAction(getIntent().getStringExtra("siteBrowse"), initial);
            initialSearch = getIntent().getStringExtra("siteSearch");
            initialSiteItem = ChannelDetail.trusted(getIntent().getStringExtra("siteItemUrl"), initial);
            openAddress(initial, target, getIntent().getStringExtra("siteLabel"));
        } else {
            enterAddMode();
        }
    }

    private void buildViews(WebView web) {
        host = new FrameLayout(this);
        host.addView(blockFocus(web), new FrameLayout.LayoutParams(-1, -1));
        shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(BG);
        shell.setPadding(side, App.tv ? dp(24) : dp(10), side, 0);

        topBox = new LinearLayout(this);
        topBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titleView = text("", sp(26, 22), TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        subView = text("", sp(13, 12), MUTED, false);
        subView.setPadding(0, dp(2), 0, 0);
        subView.setSingleLine(true);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(titleView);
        titles.addView(subView);
        headerRow.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        resetChip = pill(App.t(R.string.channel_reset), false, v -> clearOperations());
        resetChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(-2, dp(44));
        resetLp.leftMargin = dp(8);
        headerRow.addView(resetChip, resetLp);
        openSiteChip = pill(App.t(R.string.channel_open_site), false, v -> openSite());
        LinearLayout.LayoutParams siteLp = new LinearLayout.LayoutParams(-2, dp(44));
        siteLp.leftMargin = dp(8);
        headerRow.addView(openSiteChip, siteLp);
        topBox.addView(headerRow, new LinearLayout.LayoutParams(-1, -2));

        // Address row: only on the "add a site" screen.
        addRow = new LinearLayout(this);
        addRow.setOrientation(App.tv ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        addRow.setPadding(0, dp(14), 0, 0);
        addressBox = new EditText(this);
        addressBox.setHint(App.t(R.string.channel_address_hint));
        addressBox.setHintTextColor(MUTED);
        addressBox.setTextColor(TEXT);
        addressBox.setTextSize(sp(18, 16));
        addressBox.setSingleLine(true);
        addressBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressBox.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressBox.setBackground(rounded(CARD, dp(12)));
        addressBox.setPadding(dp(14), dp(11), dp(14), dp(11));
        addressBox.setOnEditorActionListener((v, action, event) -> {
            submitAdd();
            return true;
        });
        addressBox.setOnClickListener(v -> ChannelFocus.showKeyboard(this, addressBox));
        addRow.addView(addressBox, new LinearLayout.LayoutParams(App.tv ? 0 : -1, -2, App.tv ? 1 : 0));
        openChannelChip = pill(App.t(R.string.channel_open_channel), true, v -> submitAdd());
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(App.tv ? -2 : -1, dp(48));
        if (App.tv) goLp.leftMargin = dp(10);
        else goLp.topMargin = dp(10);
        addRow.addView(openChannelChip, goLp);
        topBox.addView(addRow, new LinearLayout.LayoutParams(-1, -2));

        // Site search: the app's own search field, submitted to the site's own search.
        searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(0, dp(10), 0, dp(2));
        searchBox = new EditText(this);
        searchBox.setHint(App.t(R.string.channel_search_hint));
        searchBox.setHintTextColor(MUTED);
        searchBox.setTextColor(TEXT);
        searchBox.setTextSize(sp(16, 15));
        searchBox.setSingleLine(true);
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.setBackground(rounded(CARD, dp(12)));
        searchBox.setPadding(dp(14), dp(10), dp(14), dp(10));
        searchBox.setOnClickListener(v -> ChannelFocus.showKeyboard(this, searchBox));
        searchBox.setOnEditorActionListener((v, action, event) -> {
            boolean enter = event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.getDevice() != null
                && event.getDevice().getKeyboardType() == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC;
            if (action == EditorInfo.IME_ACTION_SEARCH || enter) {
                submitSearch();
                return true;
            }
            return false;
        });
        searchRow.addView(searchBox, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageView mic = iconButton(R.drawable.ic_mic, App.t(R.string.channel_search_voice),
            v -> listen(text -> {
                searchBox.setText(text);
                submitSearch();
            }));
        ((LinearLayout.LayoutParams) mic.getLayoutParams()).setMargins(dp(8), 0, 0, 0);
        mic.setColorFilter(TEXT);
        searchRow.addView(mic);
        topBox.addView(searchRow, new LinearLayout.LayoutParams(-1, -2));

        chipsBox = new LinearLayout(this);
        chipsBox.setOrientation(LinearLayout.VERTICAL);
        chipsBox.setPadding(0, dp(4), 0, dp(4));
        topBox.addView(chipsBox, new LinearLayout.LayoutParams(-1, -2));
        shell.addView(topBox, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout content = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setClipToPadding(false);
        list.setClipChildren(false);
        list.setPadding(0, dp(2), 0, dp(18));
        list.setVerticalScrollBarEnabled(false);
        list.setItemsCanFocus(true);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        catalogBox = new LinearLayout(this);
        catalogBox.setOrientation(LinearLayout.VERTICAL);
        list.addHeaderView(catalogBox, null, false);
        footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        list.addFooterView(footer, null, false);
        gridWidth = winW();
        grid = new ChannelGrid(this, side, gridActions);
        list.setAdapter(grid);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) { }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) { maybeLoadMore(); }
        });
        content.addView(list, new FrameLayout.LayoutParams(-1, -1));
        stateBox = new LinearLayout(this);
        stateBox.setOrientation(LinearLayout.VERTICAL);
        stateBox.setGravity(Gravity.CENTER);
        stateBox.setBackgroundColor(BG);
        stateBox.setPadding(dp(24), dp(24), dp(24), dp(24));
        stateBox.setVisibility(View.GONE);
        content.addView(stateBox, new FrameLayout.LayoutParams(-1, -1));
        shell.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        host.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        setContentView(withNav(host));
        host.getViewTreeObserver().addOnGlobalFocusChangeListener(focusKeeper);
    }

    /** Rows replaced under the remote drop focus to the window root or the rail logo; bring it back to the tile it was on. */
    private final android.view.ViewTreeObserver.OnGlobalFocusChangeListener focusKeeper = (oldFocus, newFocus) -> {
        if (shell == null) return;
        if (newFocus != null && inside(newFocus, list)) { contentFocus = true; return; }
        if (newFocus != null && topBox != null && inside(newFocus, topBox)) { contentFocus = false; return; }
        boolean lost = newFocus == null || newFocus == host || newFocus == shell ||
            (railView != null && inside(newFocus, railView));
        if (!lost) return;
        if (!contentFocus || restoringFocus || opening != null || addMode) { contentFocus = false; return; }
        if (android.os.SystemClock.uptimeMillis() - lastNavKeyAt < 300) { contentFocus = false; return; }
        contentFocus = false;
        restoringFocus = true;
        list.postDelayed(() -> {
            restoringFocus = false;
            if (shell == null || opening != null || addMode) return;
            View cur = getCurrentFocus();
            if (cur != null && cur != host && cur != shell && cur != list
                && !(railView != null && inside(cur, railView)) && !(cur instanceof WebView)) return;
            focusPending = true;
            focusRetries = 0;
            ensureFocusNow();
        }, 80);
    };

    private TextView pill(String value, boolean accent, View.OnClickListener click) {
        TextView view = text(value, sp(15, 13), accent ? Color.WHITE : TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setPadding(dp(16), dp(8), dp(16), dp(8));
        view.setMinHeight(dp(44));
        view.setBackground(rounded(accent ? ACCENT : CARD, dp(22)));
        focusable(view, dp(22));
        view.setOnClickListener(click);
        return view;
    }

    // ---- Home hooks ----

    @Override boolean tabs() { return false; }

    /** Home.onResume and rebuild() redraw the channel screen from its state. */
    @Override void build() {
        if (shell == null) return;
        render();
    }

    /** The 18+ tab may appear or disappear; redraw the native navigation around the channel, not Home's page. */
    @Override void refreshNav() {
        if (host != null) setContentView(withNav(host));
    }

    @Override protected void onResume() {
        if (engine != null) engine.resume();
        if (detail != null) detail.resume();
        super.onResume();
    }

    @Override protected void onPause() {
        if (engine != null) engine.pause();
        if (detail != null) detail.pause();
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && list != null) list.post(this::ensureFocusNow);
    }

    @Override protected void onDestroy() {
        if (list != null) list.removeCallbacks(structureCheck);
        closeDetail();
        clearHistory();
        dropCurrentSession();
        if (engine != null) engine.destroy();
        super.onDestroy();
    }

    // ---- address entry and navigation ----

    private void enterAddMode() {
        clearHistory();
        closeDetail();
        openedItem = null;
        playerItem = null;
        dropCurrentSession();
        resetChannelFields();
        addMode = true;
        addError = null;
        render();
        if (!App.tv) {
            addressBox.requestFocus();
            addressBox.postDelayed(() -> ChannelFocus.showKeyboard(this, addressBox), 150);
        }
    }

    private void submitAdd() {
        String value = addressBox.getText().toString().trim();
        if (SiteAddress.normalize(value) == null) {
            addError = App.t(R.string.channel_address_error);
            renderHeader();
            return;
        }
        ChannelFocus.hideKeyboard(this, addressBox);
        openAddress(value);
    }

    private void openAddress(String value) {
        initialSearch = initialSiteItem = null;
        openAddress(value, null, null);
    }

    /** A video picked from history: open it at once; its site's listing loads behind the player for Back. */
    private void openDirect(String site, String page, String title, String poster) {
        String normalized = SiteAddress.normalize(site);
        if (normalized == null || page == null) { enterAddMode(); return; }
        origin = SiteAddress.origin(normalized);
        currentUrl = normalized;
        baseUrl = normalized;
        addMode = false;
        addError = null;
        initialSearch = initialSiteItem = null;
        clearHistory();
        closeDetail();
        openedItem = null;
        sourceRefreshes = 0;
        ChannelSites.remember(normalized);
        dropCurrentSession();
        resetChannelFields();
        label = "";
        engine.open(normalized, origin);
        render();
        openItem(new ChannelData.Item("", null, title == null ? "" : title, page, poster, -1,
            Collections.emptyList(), ChannelData.ItemType.VIDEO, null));
    }

    private void openAddress(String value, String target, String labelValue) {
        String normalized = SiteAddress.normalize(value);
        if (normalized == null) {
            if (addMode) {
                addError = App.t(R.string.channel_address_error);
                renderHeader();
            } else {
                setError(App.t(R.string.channel_address_error));
            }
            return;
        }
        origin = SiteAddress.origin(normalized);
        currentUrl = target == null ? normalized : target;
        baseUrl = normalized;
        addMode = false;
        addError = null;
        clearHistory();
        closeDetail();
        openedItem = null;
        sourceRefreshes = 0;
        ChannelSites.remember(normalized);
        dropCurrentSession();
        resetChannelFields();
        label = labelValue == null ? "" : labelValue;
        engine.open(currentUrl, origin);
        render();
    }

    private void resetChannelFields() {
        structure = null;
        label = "";
        activeId = null;
        searchQuery = "";
        error = null;
        busy = false;
        status = null;
        refreshing = false;
        loadingMore = false;
        paginationFailed = false;
        paginationError = null;
        paginationStatus = null;
        ended = false;
        hasMore = false;
        diskFailed = false;
        focusedKey = null;
    }

    private String error; // shown instead of the list when the current route produced nothing

    private void clearHistory() {
        for (Route route : history) discard(route.screen);
        history.clear();
    }

    private void discard(SavedRoute saved) {
        if (saved != null) drop(saved.session);
    }

    private void dropCurrentSession() {
        drop(session);
        session = null;
    }

    private void drop(ChannelResultStore.Session previous) {
        if (previous == null || store == null) return;
        try { store.drop(previous); }
        catch (SQLiteException failure) { android.util.Log.w("channel", "Could not delete catalog session", failure); }
    }

    private void submitSearch() {
        String query = searchBox.getText().toString().trim();
        if (query.isEmpty()) {
            toast(App.t(R.string.channel_search_empty));
            return;
        }
        ChannelFocus.hideKeyboard(this, searchBox);
        search(query);
    }

    private void search(String query) {
        if (engine == null || query == null || query.trim().isEmpty()) {
            toast(App.t(R.string.channel_search_empty));
            return;
        }
        String value = query.trim();
        if (structure == null || structure.search == null) {
            toast(App.t(R.string.channel_search_missing));
            return;
        }
        pushRoute(value, null, true);
        engine.search(value, App.t(R.string.channel_search_missing));
    }

    private void launchInitialSearch() {
        if (initialSearch == null || structure == null || structure.search == null) return;
        String search = initialSearch, item = initialSiteItem;
        initialSearch = initialSiteItem = null;
        App.main.post(() -> searchSiteLabel(search, item));
    }

    private void searchSiteLabel(String query, String original) {
        if (engine != null && engine.hasSearch() && structure != null && structure.search != null) search(query);
        else {
            toast(App.t(R.string.channel_search_missing));
            if (original != null && baseUrl != null) startActivity(WebActivity.open(this, baseUrl, baseUrl, original));
        }
    }

    private void run(ChannelData.Operation operation) {
        if (operation == null) return;
        pushRoute(operation.label == null ? operation.id : operation.label, operation.id, false);
        engine.apply(operation);
    }

    private void pushRoute(String nextLabel, String operationId, boolean forSearch) {
        ChannelRoute browser = engine == null ? null : engine.snapshot();
        if (browser != null) history.push(new Route(browser, holdRoute()));
        else dropCurrentSession();
        resetChannelFields();
        label = nextLabel == null ? "" : nextLabel;
        activeId = operationId;
        searchQuery = forSearch ? label : "";
        busy = true;
        status = App.t(forSearch ? R.string.channel_loading_searching : R.string.channel_loading_filter);
        render();
    }

    private SavedRoute holdRoute() {
        SavedRoute saved = new SavedRoute();
        saved.session = session;
        saved.structure = structure;
        saved.label = label;
        saved.activeId = activeId;
        saved.searchQuery = searchQuery;
        saved.ended = ended;
        saved.hasMore = hasMore;
        saved.loadingMore = loadingMore;
        saved.paginationFailed = paginationFailed;
        saved.paginationError = paginationError;
        saved.paginationStatus = paginationStatus;
        saved.focusedKey = focusedKey;
        saved.firstPosition = list.getFirstVisiblePosition();
        View first = list.getChildAt(0);
        saved.firstTop = first == null ? 0 : first.getTop();
        session = null;
        return saved;
    }

    private void restoreRoute(SavedRoute saved, String url) {
        dropCurrentSession();
        session = saved.session;
        structure = saved.structure;
        label = saved.label == null ? "" : saved.label;
        activeId = saved.activeId;
        searchQuery = saved.searchQuery == null ? "" : saved.searchQuery;
        ended = saved.ended;
        hasMore = saved.hasMore;
        loadingMore = saved.loadingMore;
        paginationFailed = saved.paginationFailed;
        paginationError = saved.paginationError;
        paginationStatus = saved.paginationStatus;
        focusedKey = saved.focusedKey;
        error = null;
        busy = false;
        refreshing = false;
        status = null;
        diskFailed = false;
        currentUrl = url;
        focusPending = true;
        focusRetries = 0;
        render();
        scheduleStructureChecks();
        list.post(() -> {
            list.setSelectionFromTop(Math.max(0, saved.firstPosition), saved.firstTop);
            list.post(this::ensureFocusNow);
        });
    }

    private void clearOperations() {
        clearHistory();
        closeDetail();
        openedItem = null;
        dropCurrentSession();
        resetChannelFields();
        if (baseUrl != null) {
            currentUrl = baseUrl;
            engine.open(baseUrl, origin);
        }
        render();
    }

    private void retry() {
        lastError = null;
        unavailableUrl = null;
        openedItem = null;
        closeDetail();
        hideOpening();
        error = null;
        busy = true;
        status = App.t(R.string.channel_retrying);
        render();
        if (engine != null) engine.retry();
    }

    private void openSite() {
        if (currentUrl == null) return;
        String target = unavailableUrl == null ? currentUrl : unavailableUrl;
        String host = Uri.parse(target).getHost();
        startActivity(WebActivity.open(this, host == null ? App.t(R.string.channel_site_title) : host, target, target));
    }

    private void openItem(ChannelData.Item item) {
        if (engine == null || item == null) return;
        if (item.itemType == ChannelData.ItemType.CATALOG) {
            pushRoute(item.title, null, false);
            engine.open(item.pageUrl, origin);
            return;
        }
        openedItem = item;
        sourceRefreshes = 0;
        focusedKey = "v" + item.pageUrl;
        requestItem(item, App.t(R.string.channel_finding_video));
    }

    private void requestItem(ChannelData.Item item, String message) {
        closeDetail();
        int ticket = detailTicket;
        showOpening(message);
        WebView web = newWebView();
        host.addView(blockFocus(web), 0, new FrameLayout.LayoutParams(-1, -1));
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
            setError(message);
        }

        @Override public void onUnavailable(String url, String message, boolean append) {
            if (!current()) return;
            closeDetail();
            openedItem = null;
            unavailableUrl = SiteAddress.normalize(url);
            setError(message);
        }
    }

    // ---- ChannelWebView.Listener ----

    @Override public void onLoading(String message) {
        android.util.Log.i("channel", "onLoading " + message);
        lastError = null;
        unavailableUrl = null;
        error = null;
        busy = true;
        status = message;
        render();
    }

    @Override public void onAdult() {
        String url = baseUrl != null ? baseUrl : currentUrl;
        if (url != null) ChannelSites.markAdult(url);
    }

    @Override public boolean onChannel(ChannelData.Scan scan, ChannelData.Structure shape, boolean append) {
        ChannelCatalogTypes.apply(scan.items);
        if (openedItem == null) hideOpening();
        if (android.util.Log.isLoggable("channel", android.util.Log.INFO)) {
            int v = 0, c = 0, u = 0;
            StringBuilder sample = new StringBuilder();
            for (ChannelData.Item it : scan.items) {
                if (it.itemType == ChannelData.ItemType.VIDEO) v++;
                else if (it.itemType == ChannelData.ItemType.CATALOG) c++;
                else u++;
                if (sample.length() < 160 && sample.length() < scan.items.size() * 20) sample.append('[').append(it.itemType).append("] ").append(it.title).append("; ");
            }
            android.util.Log.i("channel", "onChannel append=" + append + " preview=" + scan.preview + " url=" + scan.documentUrl
                + " items=" + scan.items.size() + " v=" + v + " c=" + c + " u=" + u + " sample=" + sample);
        }
        if (!save(scan, append)) return false;
        boolean shapeChanged = !sameStructure(structure, shape);
        if (shapeChanged || structure == null) structure = shape;
        boolean sameDoc = currentUrl != null && scan.documentUrl != null &&
            ChannelItems.key(currentUrl).equals(ChannelItems.key(scan.documentUrl));
        String priorKey = focusedKey;
        currentUrl = scan.documentUrl;
        String landed = SiteAddress.origin(scan.documentUrl);
        if (landed != null) origin = landed;
        updatePaging(scan, shape);
        error = null;
        status = null;
        busy = false;
        refreshing = false;
        paginationStatus = null;
        paginationFailed = false;
        paginationError = null;
        loadingMore = false;
        if (!append) {
            unavailableUrl = null;
            lastError = null;
            focusedKey = sameDoc ? priorKey : null;
            focusPending = true;
            focusRetries = 0;
            if (!sameDoc) list.setSelectionFromTop(0, 0);
            render();
            if (!scan.preview && !addMode) {
                scheduleStructureChecks();
                launchInitialSearch();
            }
        } else {
            renderHeader();
            if (shapeChanged) renderChips();
            if (session != catalogsSession || session.count(ChannelData.ItemType.CATALOG) != catalogsShown) renderCatalogs();
            grid.refresh();
            renderFooter();
            renderState();
        }
        list.post(this::maybeLoadMore);
        return true;
    }

    private void updatePaging(ChannelData.Scan slice, ChannelData.Structure shape) {
        boolean portion = !slice.preview && slice.nextCursor != null;
        hasMore = portion || (!slice.preview && shape != null && shape.pagination != null);
        ended = !slice.preview && !hasMore;
    }

    private static boolean sameStructure(ChannelData.Structure left, ChannelData.Structure right) {
        if (left == right) return true;
        if (left == null || right == null) return false;
        return sameOps(left.categories, right.categories) && sameOps(left.filters, right.filters)
            && sameOps(left.tags, right.tags) && sameOp(left.search, right.search)
            && sameOp(left.pagination, right.pagination);
    }

    private static boolean sameOps(List<ChannelData.Operation> left, List<ChannelData.Operation> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) if (!sameOp(left.get(i), right.get(i))) return false;
        return true;
    }

    private static boolean sameOp(ChannelData.Operation left, ChannelData.Operation right) {
        if (left == right) return true;
        if (left == null || right == null) return false;
        return TextUtils.equals(left.id, right.id) && TextUtils.equals(left.label, right.label)
            && TextUtils.equals(left.url, right.url) && TextUtils.equals(left.value, right.value)
            && TextUtils.equals(left.group, right.group) && TextUtils.equals(left.control, right.control)
            && TextUtils.equals(left.option, right.option) && left.active == right.active;
    }

    @Override public void onInferredCatalog(String url) {
        ChannelCatalogTypes.remember(url, ChannelData.ItemType.CATALOG);
        String title = openedItem == null ? "" : openedItem.title;
        openedItem = null;
        pushRoute(title, null, false);
        engine.open(url, origin);
    }

    @Override public void onReading(boolean append) {
        String message = App.t(R.string.channel_reading);
        if (append) {
            if (session != null) {
                loadingMore = true;
                paginationStatus = message;
                renderFooter();
            }
            return;
        }
        if (busy) {
            status = message;
            renderHeader();
            renderState();
        } else if (session != null) {
            refreshing = true;
            renderHeader();
        }
    }

    @Override public void onPaginationLoading() {
        paginationStatus = null;
        loadingMore = true;
        paginationFailed = false;
        paginationError = null;
        renderFooter();
    }

    @Override public void onPaginationEnd() {
        ended = true;
        hasMore = false;
        loadingMore = false;
        paginationFailed = false;
        paginationError = null;
        renderFooter();
        renderState();
    }

    @Override public void onPaginationError(String message) {
        loadingMore = false;
        paginationFailed = true;
        paginationError = message;
        renderFooter();
    }

    @Override public void onVideo(String url, boolean dash, String mime,
                                  Map<String, String> headers, String title,
                                  List<String> subtitles, String qualities) {
        android.util.Log.i("channel", "onVideo " + title + " url=" + (url == null ? "null" : url.substring(0, Math.min(80, url.length()))));
        if (playerOpen) return;
        if (openedItem != null && openedItem.itemType == ChannelData.ItemType.UNKNOWN) {
            ChannelCatalogTypes.remember(openedItem.pageUrl, ChannelData.ItemType.VIDEO);
        }
        playerOpen = true;
        ChannelData.Item current = openedItem;
        playerItem = current == null ? null : ChannelItems.key(current.pageUrl);
        String snapshot = detail == null ? null : detail.siteSnapshot();
        String pageTitle = current == null || current.title == null || current.title.isEmpty() ? title : current.title;
        String historySite = baseUrl == null ? null : Sites.hostOf(baseUrl);
        String historyOrigin = origin != null ? origin : baseUrl;
        closeDetail();
        hideOpening();
        Intent player = PlayerActivity.open(this, url, dash, headers, subtitles, title)
            .putExtra("channelItem", true)
            .putExtra("site", historySite)
            .putExtra("siteUrl", historyOrigin)
            .putExtra("pageUrl", current == null ? null : current.pageUrl)
            .putExtra("pageTitle", pageTitle)
            .putExtra("image", current == null ? null : current.posterUrl)
            .putExtra("noCookie", true)
            .putExtra("qualities", qualities == null ? "" : qualities)
            .putExtra("forceMime", mime == null ? "" : mime);
        startActivityForResult(SiteVideoContext.attach(player, baseUrl, playerItem, snapshot), REQ_PLAY);
    }

    @Override public void onChannelError(String message) {
        android.util.Log.i("channel", "onChannelError " + message);
        lastError = message;
        busy = false;
        refreshing = false;
        status = null;
        if (session != null) {
            toast(message);
            renderHeader();
            renderFooter();
            renderState();
            return;
        }
        setError(message);
    }

    @Override public void onUnavailable(String url, String message, boolean append) {
        unavailableUrl = SiteAddress.normalize(url);
        if (append) {
            onPaginationError(message);
            return;
        }
        openedItem = null;
        setError(message);
    }

    private void setError(String message) {
        hideOpening();
        error = message;
        status = null;
        busy = false;
        loadingMore = false;
        paginationFailed = false;
        render();
    }

    private void diskError() {
        if (diskFailed) return;
        diskFailed = true;
        hasMore = false;
        setError(App.t(R.string.channel_storage_failed));
    }

    private boolean save(ChannelData.Scan slice, boolean append) {
        ChannelResultStore.Session target = session;
        try {
            if (store == null) store = ChannelResultStore.open(this);
            if (!append || target == null) target = store.create();
            store.append(target, slice);
            if (target != session) {
                dropCurrentSession();
                session = target;
            }
            return true;
        } catch (SQLiteException failure) {
            if (target != null && target != session) {
                try { if (store != null) store.drop(target); }
                catch (SQLiteException cleanup) { failure.addSuppressed(cleanup); }
            }
            android.util.Log.w("channel", "Catalogue storage failed", failure);
            diskError();
            return false;
        }
    }

    // ---- opening overlay ----

    private void showOpening(String message) {
        hideOpening();
        opening = ChannelOpening.create(this, message);
        host.addView(opening, new FrameLayout.LayoutParams(-1, -1));
        opening.requestFocus();
    }

    private void hideOpening() {
        if (opening == null) return;
        if (opening.getParent() instanceof ViewGroup) ((ViewGroup) opening.getParent()).removeView(opening);
        opening = null;
        focusPending = true;
        focusRetries = 0;
        if (list != null) list.post(this::ensureFocusNow);
    }

    // ---- player results ----

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PLAY) return;
        playerOpen = false;
        if (resultCode == PlayerActivity.RESULT_SITE_ACTION) {
            receiveSiteAction(data);
            return;
        }
        if (resultCode == PlayerActivity.RESULT_FAILED && openedItem != null && sourceRefreshes < MAX_SOURCE_REFRESHES) {
            sourceRefreshes++;
            requestItem(openedItem, App.t(sourceRefreshes == 1
                ? R.string.channel_refreshing_video : R.string.channel_trying_source));
            return;
        }
        hideOpening();
        if (resultCode == PlayerActivity.RESULT_FAILED) {
            openedItem = null;
            sourceRefreshes = 0;
            setError(App.t(R.string.channel_video_failed));
            return;
        }
        openedItem = null;
        sourceRefreshes = 0;
        focusPending = true;
        focusRetries = 0;
        list.post(this::ensureFocusNow);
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
                    Collections.emptyList(), ChannelData.ItemType.VIDEO, original));
                break;
            case BROWSE:
                pushRoute(choice.label, null, false);
                engine.open(choice.url, origin);
                break;
            case SEARCH:
                searchSiteLabel(choice.label, original);
                break;
        }
    }

    @Override public void onBackPressed() {
        if (openedItem != null) {
            closeDetail();
            openedItem = null;
            sourceRefreshes = 0;
            hideOpening();
            list.post(this::ensureFocusNow);
            return;
        }
        if (!history.isEmpty()) {
            Route previous = history.pop();
            currentUrl = previous.browser.current;
            origin = previous.browser.origin;
            lastError = unavailableUrl = null;
            restoreRoute(previous.screen, currentUrl);
            engine.restore(previous.browser);
            return;
        }
        if (error != null && baseUrl != null && !addMode) {
            error = null;
            busy = true;
            status = App.t(R.string.channel_retrying);
            render();
            engine.open(baseUrl, origin);
            return;
        }
        super.onBackPressed();
    }

    // ---- rendering ----

    private void render() {
        if (shell == null) return;
        renderHeader();
        renderChips();
        renderCatalogs();
        renderList();
        renderFooter();
        renderState();
        list.post(() -> {
            ensureFocusNow(false);
            maybeLoadMore();
        });
        list.postDelayed(() -> ensureFocusNow(false), 120);
        list.postDelayed(this::ensureFocusNow, 300);   // after the rows are laid out: a live refresh replaces the focused tile
    }

    private String subtitle() {
        if (busy && status != null) return status;
        if (refreshing) return App.t(R.string.channel_reading);
        if (label != null && !label.isEmpty()) return label;
        if (session != null) {
            int videos = session.count(ChannelData.ItemType.VIDEO);
            int catalogs = session.count(ChannelData.ItemType.CATALOG);
            if (catalogs > 0) return App.t(R.string.channel_videos_catalogs_n, videos, catalogs);
            return App.t(R.string.channel_videos_n, videos);
        }
        return status == null ? "" : status;
    }

    private void renderHeader() {
        if (titleView == null) return;
        boolean add = addMode;
        titleView.setText(add || baseUrl == null ? App.t(R.string.channel_title) : Sites.hostOf(baseUrl));
        String sub = add ? (addError != null ? addError : App.t(R.string.channel_add_hint)) : subtitle();
        subView.setText(sub);
        subView.setTextColor(add && addError != null ? ACCENT : MUTED);
        subView.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        boolean active = !add && (!label.isEmpty() || activeId != null);
        resetChip.setVisibility(active ? View.VISIBLE : View.GONE);
        openSiteChip.setVisibility(!add && baseUrl != null ? View.VISIBLE : View.GONE);
        addRow.setVisibility(add ? View.VISIBLE : View.GONE);
        boolean canSearch = !add && structure != null && structure.search != null;
        searchRow.setVisibility(canSearch ? View.VISIBLE : View.GONE);
        if (canSearch && !searchBox.hasFocus() && !searchQuery.equals(searchBox.getText().toString())) {
            searchBox.setText(searchQuery);
            searchBox.setSelection(searchQuery.length());
        }
    }

    private void renderChips() {
        if (chipsBox == null) return;
        chipsBox.removeAllViews();
        if (addMode) {
            addRecentChips();
            return;
        }
        if (structure == null) return;
        resetOffered = false;
        addChipRow(App.t(R.string.channel_categories), structure.categories, "");
        addQuickSearchRow();
        if (!resetOffered && (!label.isEmpty() || activeId != null)) {
            LinearLayout row = new LinearLayout(this);
            row.setPadding(0, dp(4), 0, 0);
            row.addView(resetPill());
            chipsBox.addView(row);
        }
    }

    /** One native row of quick searches: filter choices and toggles first, then tags. */
    private void addQuickSearchRow() {
        List<ChannelData.Operation> filters = structure.filters == null ? Collections.emptyList() : structure.filters;
        List<ChannelData.Operation> tags = structure.tags == null ? Collections.emptyList() : structure.tags;
        if (filters.isEmpty() && tags.isEmpty()) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView caption = text(App.t(R.string.channel_filters), sp(12, 11), MUTED, true);
        caption.setPadding(0, dp(8), 0, 0);
        box.addView(caption);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setFocusable(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(2), 0, dp(2));
        if (!resetOffered && (!label.isEmpty() || activeId != null)) row.addView(resetPill());

        Map<String, List<ChannelData.Operation>> groups = new LinkedHashMap<>();
        List<Object> entries = new ArrayList<>();
        for (ChannelData.Operation operation : filters) {
            String control = operation.control == null ? "" : operation.control;
            boolean grouped = "SELECT".equals(control) || "RADIO".equals(control) ||
                "OPTIONS".equals(control) && operation.group != null && !operation.group.isEmpty();
            if (!grouped) {
                entries.add(operation);
                continue;
            }
            String key = choiceKey(operation, control);
            List<ChannelData.Operation> group = groups.get(key);
            if (group == null) {
                group = new ArrayList<>();
                groups.put(key, group);
                entries.add(group);
            }
            group.add(operation);
        }
        for (Object entry : entries) {
            if (entry instanceof ChannelData.Operation) row.addView(filterChip((ChannelData.Operation) entry));
            else {
                @SuppressWarnings("unchecked")
                List<ChannelData.Operation> group = (List<ChannelData.Operation>) entry;
                row.addView(choiceChip(group));
            }
        }
        if (!tags.isEmpty()) {
            if (tags.size() <= 8) {
                for (ChannelData.Operation tag : tags) row.addView(tagChip(tag));
            } else row.addView(tagChooserChip(tags));
        }
        scroll.addView(row);
        box.addView(scroll);
        chipsBox.addView(box);
    }

    private static String choiceKey(ChannelData.Operation operation, String control) {
        String group = operation.group == null ? "" : operation.group;
        if ("SELECT".equals(control) || "RADIO".equals(control)) {
            ChannelData.Locator locator = operation.locator;
            ChannelData.Candidate first = locator == null || locator.candidates.isEmpty() ? null : locator.candidates.get(0);
            String target = first == null ? "" : first.id + "|" + first.name + "|" + first.href + "|" + first.selector;
            return control + "|" + operation.kind + "|" + group + "|" + target;
        }
        return control + "|" + operation.kind + "|" + group;
    }

    private static String optionLabel(ChannelData.Operation operation) {
        if (operation.option != null && !operation.option.isEmpty()) return operation.option;
        return operation.label == null ? "" : operation.label;
    }

    private TextView filterChip(ChannelData.Operation operation) {
        String name = optionLabel(operation);
        String group = operation.group == null ? "" : operation.group;
        String text = "TOGGLE".equals(operation.control) && !group.isEmpty() ? group + ": " + name : name;
        if (operation.active) text = "✓ " + text;
        TextView chip = chip(v -> run(operation));
        chip.setText(text);
        chip.setTextColor(operation.active ? Color.WHITE : TEXT);
        chip.setBackground(rounded(operation.active ? ACCENT : CARD, dp(22)));
        return chip;
    }

    private TextView choiceChip(List<ChannelData.Operation> group) {
        ChannelData.Operation first = group.get(0);
        ChannelData.Operation active = null;
        int activeIndex = -1;
        for (int i = 0; i < group.size(); i++) if (group.get(i).active) { active = group.get(i); activeIndex = i; break; }
        String label = first.group == null ? "" : first.group;
        String value = active == null ? "" : optionLabel(active);
        String text = label.isEmpty() ? (value.isEmpty() ? optionLabel(first) : value) + " ▾"
            : value.isEmpty() ? label + " ▾" : label + ": " + value + " ▾";
        final String title = label.isEmpty() ? App.t(R.string.channel_filters) : label;
        boolean on = activeIndex > 0;
        TextView chip = chip(v -> chooseFilter(title, group));
        chip.setText(text);
        chip.setTextColor(on ? Color.WHITE : TEXT);
        chip.setBackground(rounded(on ? ACCENT : CARD, dp(22)));
        return chip;
    }

    private void chooseFilter(String title, List<ChannelData.Operation> group) {
        CharSequence[] labels = new CharSequence[group.size()];
        int checked = -1;
        for (int i = 0; i < group.size(); i++) {
            ChannelData.Operation operation = group.get(i);
            labels[i] = optionLabel(operation);
            if (operation.active) checked = i;
        }
        new android.app.AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                dialog.dismiss();
                ChannelData.Operation operation = group.get(which);
                if (operation.active && operation.interaction == ChannelData.Interaction.CLICK) return;
                run(operation);
            }).show();
    }

    private boolean urlActive(ChannelData.Operation operation) {
        return operation.url != null && currentUrl != null &&
            TextUtils.equals(ChannelItems.key(operation.url), ChannelItems.key(currentUrl));
    }

    private TextView tagChip(ChannelData.Operation operation) {
        String text = operation.label == null ? "" : operation.label;
        if (!text.startsWith("#")) text = "#" + text;
        boolean on = urlActive(operation) || operation.id != null && operation.id.equals(activeId);
        TextView chip = chip(v -> run(operation));
        chip.setText(text);
        chip.setTextColor(on ? Color.WHITE : TEXT);
        chip.setBackground(rounded(on ? ACCENT : CARD, dp(22)));
        return chip;
    }

    private TextView tagChooserChip(List<ChannelData.Operation> tags) {
        ChannelData.Operation active = null;
        for (ChannelData.Operation tag : tags) {
            if (urlActive(tag) || tag.id != null && tag.id.equals(activeId)) { active = tag; break; }
        }
        String text = active != null && active.label != null && !active.label.isEmpty()
            ? "#" + active.label.replaceFirst("^#", "") + " · " + tags.size() + " ▾"
            : App.t(R.string.channel_tags) + " · " + tags.size() + " ▾";
        final String title = App.t(R.string.channel_quick_search);
        TextView chip = chip(v -> chooseTag(title, tags));
        chip.setText(text);
        chip.setTextColor(active != null ? Color.WHITE : TEXT);
        chip.setBackground(rounded(active != null ? ACCENT : CARD, dp(22)));
        return chip;
    }

    private void chooseTag(String title, List<ChannelData.Operation> tags) {
        CharSequence[] labels = new CharSequence[tags.size()];
        int checked = -1;
        for (int i = 0; i < tags.size(); i++) {
            ChannelData.Operation tag = tags.get(i);
            String label = tag.label == null ? "" : tag.label;
            labels[i] = label.startsWith("#") ? label : "#" + label;
            if (urlActive(tag) || tag.id != null && tag.id.equals(activeId)) checked = i;
        }
        new android.app.AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                dialog.dismiss();
                run(tags.get(which));
            }).show();
    }

    private boolean resetOffered;

    private void addRecentChips() {
        List<String> recents = ChannelSites.recent();
        if (recents.isEmpty()) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView caption = text(App.t(R.string.channel_recent), sp(12, 11), MUTED, true);
        caption.setPadding(0, dp(12), 0, 0);
        box.addView(caption);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setFocusable(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(4), 0, dp(4));
        for (String url : recents) {
            TextView chip = chip(v -> openAddress(url));
            chip.setText(url.replaceFirst("^https?://(www\\.)?", "").replaceAll("/$", ""));
            chip.setTextColor(TEXT);
            chip.setBackground(rounded(CARD, dp(22)));
            row.addView(chip);
        }
        scroll.addView(row);
        box.addView(scroll);
        chipsBox.addView(box);
    }

    private TextView resetPill() {
        resetOffered = true;
        TextView chip = chip(v -> clearOperations());
        chip.setText("↺  " + App.t(R.string.channel_reset));
        chip.setTextColor(TEXT);
        chip.setBackground(rounded(CARD_HI, dp(22)));
        chip.setContentDescription(App.t(R.string.channel_reset));
        return chip;
    }

    private void addChipRow(String title, List<ChannelData.Operation> operations, String prefix) {
        if (operations == null || operations.isEmpty()) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView caption = text(title, sp(12, 11), MUTED, true);
        caption.setPadding(0, dp(6), 0, 0);
        box.addView(caption);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setFocusable(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(2), 0, dp(2));
        if (!resetOffered && (!label.isEmpty() || activeId != null)) row.addView(resetPill());
        for (ChannelData.Operation operation : operations) {
            TextView chip = chip(v -> run(operation));
            String name = operation.label == null ? "" : operation.label;
            if (!prefix.isEmpty() && !name.startsWith(prefix)) name = prefix + name;
            chip.setText(name);
            boolean on = operation.id != null && operation.id.equals(activeId);
            chip.setTextColor(on ? Color.WHITE : TEXT);
            chip.setBackground(rounded(on ? ACCENT : CARD, dp(22)));
            row.addView(chip);
        }
        scroll.addView(row);
        box.addView(scroll);
        chipsBox.addView(box);
    }

    private ChannelData.ItemType displayType() {
        if (session == null) return ChannelData.ItemType.VIDEO;
        if (session.count(ChannelData.ItemType.VIDEO) > 0) return ChannelData.ItemType.VIDEO;
        if (session.count(ChannelData.ItemType.CATALOG) > 0) return ChannelData.ItemType.CATALOG;
        return ChannelData.ItemType.UNKNOWN;
    }

    private void renderCatalogs() {
        if (catalogBox == null) return;
        catalogBox.removeAllViews();
        catalogsShown = session == null ? -1 : session.count(ChannelData.ItemType.CATALOG);
        catalogsSession = session;
        if (addMode || session == null || store == null) {
            catalogBox.setVisibility(View.GONE);
            return;
        }
        int videos = session.count(ChannelData.ItemType.VIDEO);
        int catalogs = session.count(ChannelData.ItemType.CATALOG);
        boolean show = catalogs > 0 && videos > 0;
        catalogBox.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        catalogBox.addView(heading(App.t(R.string.channel_catalogs), String.valueOf(catalogs)));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        List<ChannelData.Item> items;
        try { items = store.window(session, ChannelData.ItemType.CATALOG, 0, 60); }
        catch (SQLiteException failure) { diskError(); return; }
        int w = grid.cellWidth(), h = grid.cellHeight();
        for (ChannelData.Item item : items) {
            ChannelCards.Tile tile = new ChannelCards.Tile(this, w, h, this::openItem, key -> focusedKey = key);
            tile.bind(item, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
            lp.rightMargin = dp(gapDp);
            row.addView(tile, lp);
        }
        scroll.addView(row);
        catalogBox.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
    }

    private void renderList() {
        if (addMode) {
            list.setVisibility(View.GONE);
            return;
        }
        int width = winW();
        if (width != gridWidth) {
            gridWidth = width;
            grid = new ChannelGrid(this, side, gridActions);
            list.setAdapter(grid);
        }
        ChannelData.ItemType type = displayType();
        grid.attach(store, session, type);
    }

    private String emptyText() {
        switch (displayType()) {
            case CATALOG: return App.t(R.string.channel_empty_catalogs);
            case UNKNOWN: return App.t(R.string.channel_empty_links);
            default: return App.t(R.string.channel_empty_videos);
        }
    }

    private void renderFooter() {
        if (footer == null) return;
        footer.removeAllViews();
        if (addMode || session == null) return;
        int count = session.count(displayType());
        if (loadingMore) {
            footer.addView(footerLoading(paginationStatus == null ? App.t(R.string.channel_loading_more) : paginationStatus));
        } else if (paginationFailed && paginationError != null) {
            footer.addView(footerAction(paginationError, App.t(R.string.channel_retry_loading), this::loadMoreManually));
        } else if (ended) {
            footer.addView(footerText(count == 0 ? emptyText() : App.t(R.string.channel_end_feed, count)));
        } else if (hasMore && count > 0) {
            footer.addView(footerText(App.t(R.string.channel_scroll_more)));
        }
    }

    private View footerLoading(String message) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(20), dp(8), dp(20));
        row.addView(new Spinner(this), new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView label = text(message, sp(14, 13), MUTED, false);
        label.setPadding(dp(12), 0, 0, 0);
        row.addView(label);
        return row;
    }

    private View footerAction(String message, String action, Runnable run) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(4), dp(12), dp(4), dp(12));
        if (message != null && !message.isEmpty()) box.addView(text(message, sp(14, 13), MUTED, false));
        TextView button = pill(action, false, v -> run.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
        if (message != null && !message.isEmpty()) lp.topMargin = dp(8);
        box.addView(button, lp);
        return box;
    }

    private View footerText(String message) {
        TextView label = text(message, sp(13, 12), MUTED, false);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, dp(22), 0, dp(12));
        return label;
    }

    private void renderState() {
        if (stateBox == null) return;
        boolean pending = !addMode && error == null && busy && session == null;
        if (pending && stateBox.getVisibility() == View.VISIBLE && stateLabel != null && stateLabel.getParent() != null) {
            stateLabel.setText(status == null ? App.t(R.string.channel_loading_site) : status);
            return;
        }
        boolean needed = addMode ? false : error != null || pending ||
            (session != null && session.size() == 0 && !busy && !loadingMore && !paginationFailed);
        if (!needed) {
            if (stateBox.getVisibility() != View.GONE) stateBox.setVisibility(View.GONE);
            if (list.getVisibility() != (addMode ? View.GONE : View.VISIBLE)) list.setVisibility(addMode ? View.GONE : View.VISIBLE);
            return;
        }
        stateBox.removeAllViews();
        stateLabel = null;
        stateSpinner = null;
        if (addMode) {
            stateBox.setVisibility(View.GONE);
            return;
        }
        boolean showState = false;
        if (error != null) {
            showState = true;
            TextView message = text(error, sp(16, 15), TEXT, false);
            message.setGravity(Gravity.CENTER);
            message.setMaxWidth(dp(720));
            stateBox.addView(message);
            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.CENTER);
            actions.setPadding(0, dp(14), 0, 0);
            actions.addView(pill(App.t(R.string.channel_retry), true, v -> retry()));
            if (baseUrl != null) {
                TextView site = pill(App.t(R.string.channel_open_site), false, v -> openSite());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
                lp.leftMargin = dp(10);
                actions.addView(site, lp);
            }
            stateBox.addView(actions);
        } else if (busy && session == null) {
            showState = true;
            Spinner spinner = new Spinner(this);
            stateSpinner = spinner;
            stateBox.addView(spinner, new LinearLayout.LayoutParams(dp(36), dp(36)));
            stateLabel = text(status == null ? App.t(R.string.channel_loading_site) : status, sp(16, 15), MUTED, false);
            stateLabel.setPadding(0, dp(14), 0, 0);
            stateLabel.setGravity(Gravity.CENTER);
            stateBox.addView(stateLabel);
        } else if (session != null && session.size() == 0 && !busy && !loadingMore && !paginationFailed) {
            showState = true;
            stateLabel = text(emptyText(), sp(16, 15), MUTED, false);
            stateLabel.setGravity(Gravity.CENTER);
            stateBox.addView(stateLabel);
            if (hasMore) {
                TextView more = pill(App.t(R.string.channel_load_more), false, v -> loadMoreManually());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
                lp.topMargin = dp(12);
                stateBox.addView(more, lp);
            }
        }
        stateBox.setVisibility(showState ? View.VISIBLE : View.GONE);
        list.setVisibility(showState ? View.INVISIBLE : View.VISIBLE);
    }

    private void loadMoreManually() {
        if (engine == null) return;
        engine.loadMore(true);
    }

    private void maybeLoadMore() {
        if (prefetchPosted || addMode || opening != null || session == null || busy || loadingMore || paginationFailed || !hasMore) return;
        if (error != null || diskFailed) return;
        int total = list.getCount();
        int last = list.getLastVisiblePosition();
        if (total <= 0 || last < 0 || last < total - 2) return;
        prefetchPosted = true;
        list.post(() -> {
            prefetchPosted = false;
            if (session != null && hasMore && !busy && !loadingMore && !paginationFailed && opening == null && !addMode && error == null) {
                engine.loadMore(false);
            }
        });
    }

    // ---- late-rendered controls ----

    private final Runnable structureCheck = () -> {
        if (engine != null && session != null && !addMode && !playerOpen && opening == null && detail == null) {
            engine.recheckStructure();
        }
    };

    private void scheduleStructureChecks() {
        if (list == null || addMode) return;
        list.removeCallbacks(structureCheck);
        list.postDelayed(structureCheck, 2500);
        list.postDelayed(structureCheck, 6500);
        list.postDelayed(structureCheck, 11000);
    }

    @Override public void onStructure(ChannelData.Structure shape) {
        if (addMode || shape == null || sameStructure(structure, shape)) return;
        structure = shape;
        renderHeader();
        renderChips();
        launchInitialSearch();
        if (list != null) list.post(this::ensureFocusNow);
    }

    // ---- TV focus ----

    private void ensureFocusNow() { ensureFocusNow(true); }

    private void ensureFocusNow(boolean settle) {
        if (!App.tv || shell == null) return;
        if (opening != null) {
            if (opening.getParent() != null) opening.requestFocus();
            return;
        }
        if (host.getWindowToken() == null) return;
        View current = getCurrentFocus();
        if (current instanceof WebView) current = null;   // a hidden page must never hold focus
        // A newly opened screen lands in its content, not on the rail the window started on.
        if (focusPending && current != null && railView != null && inside(current, railView)) current = null;
        if (current != null && current != host && current != shell && current != list
            && current.isAttachedToWindow() && current.isShown()) {
            if (settle) landed();
            return;
        }
        if (addMode) {
            if (addressBox != null && addressBox.getVisibility() == View.VISIBLE && addressBox.requestFocus()) return;
            return;
        }
        View remembered = ChannelFocus.findByTag(list, focusedKey);
        if (remembered != null && takeFocus(remembered)) { if (settle) landed(); return; }
        View first = firstListFocus();
        if (first != null && takeFocus(first)) { if (settle) landed(); return; }
        View chip = chipsBox != null && chipsBox.getChildCount() > 0 ? ChannelFocus.findFocusable(chipsBox) : null;
        if (chip != null && takeFocus(chip)) { if (settle) landed(); return; }
        if (openSiteChip != null && openSiteChip.isShown() && takeFocus(openSiteChip)) { if (settle) landed(); return; }
        // The first draw may not have laid the rows out yet: try again after the next frame.
        if (focusPending && !focusRetry && focusRetries < 6 && list != null) {
            focusRetry = true;
            focusRetries++;
            list.postDelayed(() -> {
                focusRetry = false;
                if (focusPending) ensureFocusNow();
            }, 200);
        }
    }

    private void landed() {
        focusPending = false;
        focusRetries = 0;
    }

    /** On a TV a tap leaves the window in touch mode, where plain requestFocus() is refused; take focus for the remote. */
    private static boolean takeFocus(View view) {
        return App.tv ? view.requestFocusFromTouch() : view.requestFocus();
    }

    private View firstListFocus() {
        if (list.getVisibility() != View.VISIBLE) return null;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            View found = ChannelFocus.findFocusable(child);
            if (found != null) return found;
        }
        return null;
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && shell != null) {
            switch (event.getKeyCode()) {
                case android.view.KeyEvent.KEYCODE_DPAD_UP:
                case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
                case android.view.KeyEvent.KEYCODE_ENTER:
                case android.view.KeyEvent.KEYCODE_NUMPAD_ENTER:
                    lastNavKeyAt = android.os.SystemClock.uptimeMillis();
                    break;
                default:
                    break;
            }
            switch (event.getKeyCode()) {
                case android.view.KeyEvent.KEYCODE_DPAD_UP:
                case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
                case android.view.KeyEvent.KEYCODE_ENTER:
                case android.view.KeyEvent.KEYCODE_NUMPAD_ENTER:
                    View focused = getCurrentFocus();
                    if (focused != null && railView != null && inside(focused, railView)) focusPending = false;
                    if (focused == null || focused == host || focused == shell || focused == list) list.post(this::ensureFocusNow);
                    break;
                default:
                    break;
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
