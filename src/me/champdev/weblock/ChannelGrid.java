package me.champdev.weblock;

import android.app.Activity;
import android.database.sqlite.SQLiteException;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;

import java.util.Collections;
import java.util.List;

/** Recycled poster rows for the selected type. */
final class ChannelGrid extends BaseAdapter {
    interface Actions {
        void open(ChannelData.Item item);
        void focused(String key);
        void diskError();
        boolean focusSection();
    }

    private final Activity activity;
    private final Actions actions;
    private final int columns, gap, cell;
    private Window window;
    private ChannelData.ItemType type;
    private ChannelResultStore store;
    private ChannelResultStore.Session session;

    private static final class Window {
        final int first;
        final List<ChannelData.Item> items;
        Window(int first, List<ChannelData.Item> items) { this.first = first; this.items = items; }
    }

    final class Row extends LinearLayout {
        final ChannelCards.Cell[] cells = new ChannelCards.Cell[columns];

        Row() {
            super(activity);
            setClipChildren(false);
            setPadding(0, 0, 0, gap);
            for (int i = 0; i < columns; i++) {
                cells[i] = new ChannelCards.Cell(activity, cell, actions::open, actions::focused);
                if (i == 0) cells[i].focusSection(actions::focusSection);
                LayoutParams params = new LayoutParams(cell, -2);
                if (i < columns - 1) params.rightMargin = gap;
                addView(cells[i], params);
            }
        }

        String key() { return cells[0].key(); }
    }

    ChannelGrid(Activity activity, Actions actions, int padding) {
        this.activity = activity;
        this.actions = actions;
        gap = dp(12);
        int width = activity.getResources().getDisplayMetrics().widthPixels - padding * 2;
        int target = App.tv ? 4 : 2;
        while (target > 1 && (width - gap * (target - 1)) / target < dp(140)) target--;
        columns = target;
        cell = (width - gap * (columns - 1)) / columns;
    }

    void attach(ChannelResultStore store, ChannelResultStore.Session session, ChannelData.ItemType type) {
        this.store = store;
        this.session = session;
        this.type = type;
        window = null;
        notifyDataSetChanged();
    }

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
        Row view = recycled == null ? new Row() : (Row) recycled;
        int first = position * columns;
        Window window = window(first);
        for (int i = 0; i < columns; i++) {
            int slot = first + i - window.first;
            view.cells[i].bind(slot < window.items.size() ? window.items.get(slot) : null);
        }
        return view;
    }

    private Window window(int first) {
        int needed = Math.min(session.count(type), first + columns);
        if (window != null && first >= window.first && needed <= window.first + window.items.size()) return window;
        int start = Math.max(0, first - columns * 2);
        List<ChannelData.Item> items;
        try { items = store.window(session, type, start, columns * 10); }
        catch (SQLiteException error) { actions.diskError(); items = Collections.emptyList(); }
        window = new Window(start, items);
        return window;
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
}
