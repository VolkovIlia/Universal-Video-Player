package me.champdev.weblock;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.AbsListView;
import android.widget.ListView;
import android.database.sqlite.SQLiteException;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/** Native channel surface: one address, one search, real operations and a poster grid. */
final class ChannelScreen {
    interface Actions {
        void openAddress(String value);
        void search(String query);
        void operation(ChannelData.Operation operation);
        void clearOperations();
        void retry();
        void openSite();
        void openItem(ChannelData.Item item);
        void loadMore(boolean manual);
        void home();
        void chooseRecent(String url);
    }

    private final Activity activity;
    private final ChannelWidgets widgets;
    private final FrameLayout root;
    private final LinearLayout content;
    private final ListView list;
    private final FrameLayout footer;
    private final EditText address;
    private final Actions actions;
    private final int pad;
    private final List<String> recents = new ArrayList<>();
    private final ChannelToolbar toolbar;
    private ChannelResultStore store;
    private ChannelResultStore.Session session;
    private ChannelData.Structure structure;
    private String error, status, paginationError, paginationStatus;
    private TextView loadingLabel;
    private boolean busy;
    private boolean hasMore, hasPortion, loadingMore, paginationEnded, paginationFailed;
    private View initialFocus, opening;
    private final ChannelGrid grid;
    private final ChannelSectionBar sections;
    private EnumMap<ChannelData.ItemType, Anchor> anchors = new EnumMap<>(ChannelData.ItemType.class);
    private ChannelData.ItemType section = ChannelData.ItemType.VIDEO;
    private int prefetchedCount = -1;
    private boolean prefetchPosted;
    private boolean diskFailed;
    private boolean sectionPicked;
    private String focusedKey;

    static final class Anchor {
        final String key, focus;
        final int top, row;
        Anchor(String key, String focus, int top, int row) {
            this.key = key; this.focus = focus; this.top = top; this.row = row;
        }
    }

    static final class SavedRoute {
        final ChannelResultStore.Session session;
        final ChannelData.Structure structure;
        final ChannelData.ItemType section;
        final EnumMap<ChannelData.ItemType, Anchor> anchors;
        final String label, activeId;
        final boolean ended;

        SavedRoute(ChannelResultStore.Session session, ChannelData.Structure structure,
                   ChannelData.ItemType section, EnumMap<ChannelData.ItemType, Anchor> anchors,
                   String label, String activeId, boolean ended) {
            this.session = session; this.structure = structure; this.section = section; this.anchors = anchors;
            this.label = label; this.activeId = activeId; this.ended = ended;
        }
    }

    ChannelScreen(Activity activity, android.webkit.WebView web, Actions actions) {
        this.activity = activity;
        this.actions = actions;
        widgets = new ChannelWidgets(activity);
        toolbar = new ChannelToolbar(activity, widgets, actions);
        pad = dp(App.tv ? 48 : 14);
        root = new FrameLayout(activity);
        root.setBackgroundColor(Home.BG);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout viewport = new LinearLayout(activity);
        viewport.setOrientation(LinearLayout.VERTICAL);
        viewport.setBackgroundColor(Home.BG);
        root.addView(viewport, new FrameLayout.LayoutParams(-1, -1));
        View header = widgets.header(actions::home);
        header.setPadding(pad, dp(App.tv ? 28 : 14), pad, 0);
        viewport.addView(header, new LinearLayout.LayoutParams(-1, -2));
        sections = new ChannelSectionBar(activity, widgets, pad, this::selectSection);
        viewport.addView(sections, new LinearLayout.LayoutParams(-1, -2));
        list = new ListView(activity);
        list.setPadding(pad, 0, pad, dp(18));
        list.setDivider(null);
        list.setItemsCanFocus(true);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        footer = new FrameLayout(activity);
        list.addHeaderView(content, null, true);
        list.addFooterView(footer, null, true);
        viewport.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        address = widgets.addressField();
        grid = new ChannelGrid(activity, new ChannelGrid.Actions() {
            @Override public void open(ChannelData.Item item) { actions.openItem(item); }
            @Override public void focused(String key) { focusedKey = key; prefetch(); }
            @Override public void diskError() { list.post(ChannelScreen.this::diskError); }
            @Override public boolean focusSection() { return sections.focusActive(); }
        }, pad);
        list.setAdapter(grid);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) { }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) { prefetch(); }
        });
        build();
    }

    View view() { return root; }

    void attachDetail(android.webkit.WebView web) {
        root.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    SavedRoute holdRoute() {
        anchors.put(section, anchor());
        SavedRoute state = new SavedRoute(session, structure, section, anchors,
            toolbar.label, toolbar.activeId, paginationEnded);
        anchors = new EnumMap<>(ChannelData.ItemType.class);
        session = null;
        resetChannel();
        return state;
    }

    void restoreRoute(SavedRoute state, String url) {
        dropSession();
        session = state.session;
        structure = state.structure;
        toolbar.label = state.label;
        toolbar.activeId = state.activeId;
        hasMore = hasPortion = busy = paginationFailed = diskFailed = false;
        paginationEnded = state.ended;
        error = status = paginationError = null;
        loadingMore = !state.ended;
        setAddress(url);
        anchors = state.anchors;
        section = state.section;
        sectionPicked = true;
        prefetchedCount = -1;
        refreshSection();
        build();
        restore(anchors.get(section), false);
    }

    void discard(SavedRoute state) { if (state != null) drop(state.session); }

    void selectRoute(String label, String operationId) {
        toolbar.label = label == null ? "" : label;
        toolbar.activeId = operationId;
    }

    void resetChannel() {
        dropSession();
        diskFailed = false;
        structure = null;
        selectRoute(null, null);
        error = status = focusedKey = null;
        busy = hasMore = hasPortion = loadingMore = paginationEnded = paginationFailed = false;
        anchors.clear();
        section = ChannelData.ItemType.VIDEO;
        sectionPicked = false;
        prefetchedCount = -1;
        refreshSection();
        list.setSelection(0);
        build();
    }

    void close() { dropSession(); }

    private void dropSession() {
        drop(session);
        session = null;
    }

    private void drop(ChannelResultStore.Session previous) {
        if (previous == null) return;
        try { store.drop(previous); }
        catch (SQLiteException failure) { android.util.Log.w("channel", "Could not delete catalog session", failure); }
    }
    void setAddress(String value) { if (value != null) address.setText(value); }

    void setRecents(List<String> values) {
        recents.clear();
        recents.addAll(values);
        build();
    }

    void focusAddress() {
        list.setSelection(0);
        ChannelFocus.focusAddress(activity, address);
    }

    void setLoading(String message) {
        hideOpening();
        status = message;
        busy = true;
        error = null;
        build();
    }

    void showOpening(String message) {
        hideOpening();
        list.setVisibility(View.INVISIBLE);
        opening = ChannelOpening.create(activity, message);
        root.addView(opening, new FrameLayout.LayoutParams(-1, -1));
        opening.requestFocus();
    }

    void hideOpening() {
        if (opening == null) return;
        list.setVisibility(View.VISIBLE);
        if (opening.hasFocus()) ChannelFocus.restoreCard(list, focusedKey);
        root.removeView(opening);
        opening = null;
    }

    void setError(String message) {
        hideOpening();
        error = message;
        status = null;
        busy = loadingMore = paginationFailed = false;
        build();
    }

    private void diskError() {
        if (diskFailed) return;
        diskFailed = true;
        hasMore = false;
        setError("Не удалось сохранить или прочитать каталог на устройстве");
    }

    boolean setChannel(ChannelData.Scan slice, ChannelData.Structure shape, boolean append) {
        Anchor previous = append ? anchor() : null;
        if (!save(slice, append)) return false;
        boolean rebuild = !append || busy || structure != shape || error != null;
        if (!append) {
            anchors.clear();
            section = ChannelData.ItemType.VIDEO;
            sectionPicked = false;
            prefetchedCount = -1;
            focusedKey = null;
        }
        updatePage(slice, shape);
        if (chooseInitialSection()) previous = null;
        refreshSection();
        if (rebuild) build();
        else updateFooter();
        if (previous == null) list.setSelection(0);
        else if (previous.key != null) restore(previous, true);
        list.post(this::prefetch);
        return true;
    }

    private void updatePage(ChannelData.Scan slice, ChannelData.Structure shape) {
        structure = shape;
        hasPortion = !slice.preview && slice.nextCursor != null;
        hasMore = hasPortion || !slice.preview && shape != null && shape.pagination != null;
        paginationEnded = !slice.preview && !hasMore;
        loadingMore = paginationFailed = busy = diskFailed = false;
        paginationError = error = status = null;
    }

    private boolean chooseInitialSection() {
        if (sectionPicked || hasPortion || session.count(section) != 0) return false;
        ChannelData.ItemType first = ChannelSectionBar.first(session);
        if (first == section) return false;
        section = first;
        return true;
    }

    private void selectSection(ChannelData.ItemType next) {
        if (session == null) return;
        sectionPicked = true;
        if (next == section) return;
        anchors.put(section, anchor());
        section = next;
        prefetchedCount = -1;
        list.smoothScrollBy(0, 0);
        refreshSection();
        updateFooter();
        restore(anchors.get(section), false);
        list.post(this::prefetch);
    }

    private void refreshSection() {
        sections.show(session == null ? null : section);
        grid.attach(store, session, section);
    }

    private boolean save(ChannelData.Scan slice, boolean append) {
        ChannelResultStore.Session target = session;
        try {
            if (store == null) store = ChannelResultStore.open(activity);
            if (!append || target == null) target = store.create();
            store.append(target, slice);
            if (target != session) {
                dropSession();
                session = target;
            }
            return true;
        } catch (SQLiteException failure) {
            if (target != null && target != session) {
                try { store.drop(target); }
                catch (SQLiteException cleanup) { failure.addSuppressed(cleanup); }
            }
            android.util.Log.w("channel", "Catalogue storage failed", failure);
            diskError();
            return false;
        }
    }

    void setLoadingMore() {
        paginationStatus = null;
        loadingMore = true;
        paginationFailed = false;
        paginationError = null;
        updateFooter();
    }

    void setReading(boolean append) {
        String message = "Читаю каталог…";
        if (!append && busy && loadingLabel != null) {
            status = message;
            loadingLabel.setText(message);
        } else if (session != null) {
            loadingMore = true;
            paginationStatus = message;
            updateFooter();
        }
    }

    void setPaginationEnd() {
        paginationEnded = true;
        loadingMore = paginationFailed = hasMore = hasPortion = false;
        paginationError = null;
        updateFooter();
    }

    void setPaginationError(String message) {
        loadingMore = false;
        paginationFailed = true;
        paginationError = message;
        updateFooter();
    }

    Anchor anchor() {
        int row = list.getFirstVisiblePosition();
        View view = list.getChildAt(0);
        String key = view instanceof ChannelGrid.Row ? ((ChannelGrid.Row) view).key() : null;
        return new Anchor(key, focusedKey, view == null ? list.getPaddingTop() : view.getTop(), row);
    }

    private void restore(Anchor anchor, boolean shiftedOnly) {
        if (anchor == null) {
            focusedKey = null;
            list.setSelectionFromTop(0, 0);
            return;
        }
        try {
            int resolved = grid.row(anchor.key);
            int position = resolved < 0 ? Math.min(anchor.row, list.getCount() - 1) : resolved + 1;
            if (shiftedOnly && position == anchor.row) return;
            focusedKey = anchor.focus;
            list.setSelectionFromTop(Math.max(0, position), anchor.top - list.getPaddingTop());
            list.post(this::ensureFocusNow);
        } catch (SQLiteException failure) { diskError(); }
    }

    void ensureFocusNow() {
        if (opening != null || (!App.tv && list.isInTouchMode())) return;
        View focused = root.findFocus();
        if (focused != null && focused != root && focused != list && focused.isShown()) return;
        View remembered = ChannelFocus.findByTag(list, focusedKey);
        if (remembered != null && remembered.requestFocus()) return;
        if (sections.focusActive()) return;
        View target = firstVisibleFocus();
        if (target != null) target.requestFocus();
    }

    private View firstVisibleFocus() {
        for (int i = 0; i < list.getChildCount(); i++) {
            View first = ChannelFocus.findFocusable(list.getChildAt(i));
            if (first != null) return first;
        }
        return initialFocus;
    }

    private void build() {
        initialFocus = null;
        loadingLabel = null;
        content.removeAllViews();
        content.addView(addressCard());
        if (!recents.isEmpty() && session == null) content.addView(widgets.recentCard(recents, actions::chooseRecent));
        if (busy) {
            loadingLabel = widgets.text(status == null ? "Загрузка…" : status, 15, Home.TEXT, false);
            content.addView(widgets.loadingCard(loadingLabel));
        }
        if (error != null) content.addView(widgets.errorCard(error, actions::retry, actions::openSite));
        if (session != null && !busy) content.addView(toolbar.view(structure));
        updateFooter();
        list.post(this::ensureFocusNow);
    }

    private void updateFooter() {
        footer.removeAllViews();
        if (session == null) return;
        footer.addView(ChannelPager.footer(activity, widgets, loadingMore, paginationStatus, paginationFailed,
            paginationError, paginationEnded, hasMore, session.count(section), section, this::loadMoreManually));
    }

    private void loadMoreManually() {
        if (!hasPortion) prefetchedCount = session.count(section);
        actions.loadMore(true);
    }

    private boolean atLoadEdge() {
        if (!hasMore || loadingMore || paginationFailed || busy || opening != null) return false;
        if (list.getHeight() == 0 || list.getLastVisiblePosition() < grid.getCount() - 1) return false;
        // A sparse section can inspect the rest of the open document without requesting another page.
        if (hasPortion) return true;
        int count = session.count(section);
        return count > 0 && (section == ChannelData.ItemType.VIDEO || count != prefetchedCount);
    }

    private void prefetch() {
        if (prefetchPosted || !atLoadEdge()) return;
        prefetchPosted = true;
        ChannelData.ItemType requested = section;
        list.post(() -> {
            prefetchPosted = false;
            if (section != requested || !atLoadEdge()) return;
            if (!hasPortion) prefetchedCount = session.count(section);
            actions.loadMore(false);
        });
    }

    private View addressCard() {
        if (address.getParent() instanceof ViewGroup) {
            ((ViewGroup) address.getParent()).removeView(address);
        }
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(App.tv ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(widgets.background(Home.CARD, 14, false));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(14);
        card.setLayoutParams(cp);
        address.setOnEditorActionListener((v, action, event) -> {
            submitAddress();
            return true;
        });
        card.addView(address, new LinearLayout.LayoutParams(
            App.tv ? 0 : -1, -2, App.tv ? 1 : 0));
        TextView go = widgets.action("Открыть канал", true);
        go.setOnClickListener(v -> submitAddress());
        if (session == null && initialFocus == null) initialFocus = go;
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
            App.tv ? -2 : -1, dp(48));
        if (App.tv) gp.leftMargin = dp(10); else gp.topMargin = dp(10);
        card.addView(go, gp);
        return card;
    }

    private void submitAddress() {
        String value = address.getText().toString().trim();
        if (SiteAddress.normalize(value) == null) {
            setError("Введите адрес вида pornhub.com или https://sxyprn.net");
            return;
        }
        ChannelFocus.hideKeyboard(activity, address);
        actions.openAddress(value);
    }

    private int dp(int value) { return widgets.dp(value); }
}
