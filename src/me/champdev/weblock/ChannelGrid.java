package me.champdev.weblock;

import android.database.sqlite.SQLiteException;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;

import java.util.Collections;
import java.util.List;

/** Recycled rows of native 16:9 tiles for one channel section. */
final class ChannelGrid extends BaseAdapter {
    interface Actions {
        void open(ChannelData.Item item);
        void focused(String key);
        void diskError();
    }

    private final Home host;
    private final Actions actions;
    private final int columns, gap, cellW, cellH;
    private Window window;
    private ChannelData.ItemType type = ChannelData.ItemType.VIDEO;
    private ChannelResultStore store;
    private ChannelResultStore.Session session;

    private static final class Window {
        final int first;
        final List<ChannelData.Item> items;
        Window(int first, List<ChannelData.Item> items) { this.first = first; this.items = items; }
    }

    final class Row extends LinearLayout {
        final ChannelCards.Tile[] cells = new ChannelCards.Tile[columns];

        Row() {
            super(host);
            setClipChildren(false);
            setPadding(0, 0, 0, gap);
            for (int i = 0; i < columns; i++) {
                cells[i] = new ChannelCards.Tile(host, cellW, cellH, actions::open, actions::focused);
                LayoutParams params = new LayoutParams(cellW, cellH);
                if (i < columns - 1) params.rightMargin = gap;
                addView(cells[i], params);
            }
        }
    }

    ChannelGrid(Home host, int padding, Actions actions) {
        this.host = host;
        this.actions = actions;
        gap = host.dp(host.gapDp);
        columns = Math.max(1, host.across(5, 2, 170));
        int available = host.winW() - 2 * padding;
        cellW = Math.max(1, (available - gap * (columns - 1)) / columns);
        cellH = cellW * 9 / 16;
    }

    int cellWidth() { return cellW; }
    int cellHeight() { return cellH; }

    void attach(ChannelResultStore store, ChannelResultStore.Session session, ChannelData.ItemType type) {
        this.store = store;
        this.session = session;
        this.type = type;
        window = null;
        notifyDataSetChanged();
    }

    void refresh() { notifyDataSetChanged(); }

    int row(String key) {
        if (key == null || session == null) return -1;
        ChannelResultStore.Position position = store.position(session, key);
        return position == null || position.type != type ? -1 : position.offset / columns;
    }

    @Override public int getCount() {
        return session == null ? 0 : (session.count(type) + columns - 1) / columns;
    }

    @Override public Object getItem(int position) { return position; }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View recycled, ViewGroup parent) {
        Row view = recycled instanceof Row ? (Row) recycled : new Row();
        int first = position * columns;
        Window current = window(first);
        for (int i = 0; i < columns; i++) {
            int slot = first + i - current.first;
            view.cells[i].bind(slot >= 0 && slot < current.items.size() ? current.items.get(slot) : null,
                type == ChannelData.ItemType.CATALOG);
        }
        return view;
    }

    private Window window(int first) {
        int needed = Math.min(session.count(type), first + columns);
        if (window != null && first >= window.first && needed <= window.first + window.items.size()) return window;
        int start = Math.max(0, first - columns * 2);
        List<ChannelData.Item> items;
        try { items = store.window(session, type, start, columns * 8); }
        catch (SQLiteException error) { actions.diskError(); items = Collections.emptyList(); }
        window = new Window(start, items);
        return window;
    }
}
