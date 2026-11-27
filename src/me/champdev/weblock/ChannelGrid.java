package me.champdev.weblock;

import android.app.Activity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Poster grid with catalogues above videos; appends pages in place, so existing cards and images are not recreated. */
final class ChannelGrid {
    interface Actions {
        void open(ChannelData.Item item);
        void focused(String key);
        void prefetch();
        void loadMore();
    }

    private final Activity activity;
    private final Actions actions;
    private final LinearLayout box;
    private final LinearLayout videoBox;
    private final int columns, gap, cell, catalogCell;
    private final Set<String> knownCatalogs = new HashSet<>(), knownVideos = new HashSet<>();
    private LinearLayout catalogBox, catalogRow, row;
    private View videoLabel, pager, first;

    ChannelGrid(Activity activity, Actions actions) {
        this.activity = activity;
        this.actions = actions;
        box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, 0);
        videoBox = new LinearLayout(activity);
        videoBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(videoBox, new LinearLayout.LayoutParams(-1, -2));
        int target = App.tv ? 4 : 2;
        gap = dp(12);
        int width = activity.getResources().getDisplayMetrics().widthPixels - 2 * dp(App.tv ? 48 : 14);
        int cols = target;
        int size = Math.max(dp(140), (width - gap * (cols - 1)) / cols);
        while (cols > 1 && size * cols + gap * (cols - 1) > width) {
            cols--;
            size = (width - gap * (cols - 1)) / cols;
        }
        columns = cols;
        cell = size;
        catalogCell = Math.max(dp(140), Math.min(cell, dp(230)));
    }

    View view() { return box; }

    View firstFocusable() { return first; }

    void reset(ChannelData.Scan scan, State state) {
        box.removeAllViews();
        videoBox.removeAllViews();
        box.addView(videoBox, new LinearLayout.LayoutParams(-1, -2));
        catalogBox = catalogRow = row = null;
        videoLabel = pager = first = null;
        knownCatalogs.clear();
        knownVideos.clear();
        append(scan, state);
    }

    void append(ChannelData.Scan scan, State state) {
        if (pager != null) { box.removeView(pager); pager = null; }
        for (ChannelData.Item item : scan.items) {
            if (!item.catalog || !knownCatalogs.add(item.pageUrl)) continue;
            addCatalog(item, scan.documentUrl);
        }
        List<ChannelData.Item> fresh = new ArrayList<>();
        Set<String> batch = new HashSet<>();
        for (ChannelData.Item item : scan.items) {
            if (!item.catalog && !knownVideos.contains(item.pageUrl) && batch.add(item.pageUrl)) fresh.add(item);
        }
        int total = knownVideos.size() + fresh.size();
        int index = knownVideos.size();
        for (ChannelData.Item item : fresh) {
            addVideo(item, scan.documentUrl, total, index++);
            knownVideos.add(item.pageUrl);
        }
        pager = ChannelPager.footer(activity, state.loading, state.failed, state.error,
            state.ended, state.hasMore, total, actions::loadMore);
        box.addView(pager);
    }

    private void ensureCatalogSection() {
        if (catalogBox != null) return;
        catalogBox = new LinearLayout(activity);
        catalogBox.setOrientation(LinearLayout.VERTICAL);
        catalogBox.addView(ChannelCards.sectionLabel(activity, "Каталоги"));
        HorizontalScrollView rowScroll = new HorizontalScrollView(activity);
        rowScroll.setHorizontalScrollBarEnabled(false);
        rowScroll.setClipChildren(false);
        catalogRow = new LinearLayout(activity);
        catalogRow.setClipChildren(false);
        catalogRow.setPadding(0, 0, 0, dp(6));
        rowScroll.addView(catalogRow);
        catalogBox.addView(rowScroll, new LinearLayout.LayoutParams(-1, -2));
        box.addView(catalogBox, 0);
    }

    private void addCatalog(ChannelData.Item item, String documentUrl) {
        ensureCatalogSection();
        View card = ChannelCards.create(activity, item, catalogCell, documentUrl, () -> actions.open(item));
        focus(card, item, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(catalogCell, -2);
        lp.rightMargin = gap;
        catalogRow.addView(card, lp);
    }

    private void addVideo(ChannelData.Item item, String documentUrl, int total, int index) {
        if (catalogBox != null && videoLabel == null) {
            videoLabel = ChannelCards.sectionLabel(activity, "Видео");
            box.addView(videoLabel, box.indexOfChild(videoBox));
        }
        if (row == null || index % columns == 0) {
            row = new LinearLayout(activity);
            row.setClipChildren(false);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.bottomMargin = gap;
            videoBox.addView(row, rp);
        }
        View card = ChannelCards.create(activity, item, cell, documentUrl, () -> actions.open(item));
        focus(card, item, index >= total - columns * 2);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cell, -2);
        if (index % columns != columns - 1) cp.rightMargin = gap;
        row.addView(card, cp);
    }

    private void focus(View card, ChannelData.Item item, boolean nearEnd) {
        View target = ChannelFocus.findFocusable(card);
        if (target == null) return;
        target.setOnFocusChangeListener((v, on) -> {
            if (!on) return;
            actions.focused(item.pageUrl);
            if (nearEnd) actions.prefetch();
        });
        if (first == null) first = target;
    }

    void pager(State state, int count) {
        if (pager == null) return;
        int index = box.indexOfChild(pager);
        box.removeView(pager);
        pager = ChannelPager.footer(activity, state.loading, state.failed, state.error,
            state.ended, state.hasMore, count, actions::loadMore);
        box.addView(pager, Math.max(0, index));
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    static final class State {
        final boolean loading, failed, ended, hasMore;
        final String error;

        State(boolean loading, boolean failed, String error, boolean ended, boolean hasMore) {
            this.loading = loading;
            this.failed = failed;
            this.error = error;
            this.ended = ended;
            this.hasMore = hasMore;
        }
    }
}
