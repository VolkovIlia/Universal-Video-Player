package me.champdev.weblock;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collections;
import java.util.Set;

/** A dedicated search results viewport; offset belongs to one query and one media type. */
final class CatalogSearchGrid {
    private final Home host;
    private final CatalogSearchPage.Results results;
    private final GridView grid;
    private final TextView heading, status;
    private final Adapter adapter = new Adapter();
    private final int columns;
    private boolean closed;
    private Set<String> anime = Collections.emptySet();

    CatalogSearchGrid(Home host, String query, String type) {
        this.host = host;
        results = new CatalogSearchPage.Results(type, query);
        columns = host.posterCols();
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = host.dp(12);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Home.BG);
        heading = host.text("", host.sp(24, 21), Home.TEXT, true);
        root.addView(heading);
        grid = new GridView(host);
        grid.setNumColumns(columns);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(pad);
        grid.setHorizontalSpacing(pad);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, index, id) -> host.openTitle(results.titles.get(index)));
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        status = host.text("", 14, Home.MUTED, false);
        status.setMinHeight(host.dp(44));
        status.setGravity(Gravity.CENTER);
        root.addView(status);
        host.setContentView(root);
        fetch(false);
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) { }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) { prefetch(); }
        });
        SearchActivity.lane.execute(() -> {
            Set<String> ids = Catalog.animeIds(query);
            host.runOnUiThread(() -> {
                if (closed) return;
                anime = ids;
                for (Catalog.Title title : results.titles) title.anime = anime.contains(title.id);
            });
        });
    }

    void close() { closed = true; }

    private void prefetch() {
        if (grid.getLastVisiblePosition() + 2 * columns >= results.titles.size() - 1) fetch(false);
    }

    private void fetch(boolean retry) {
        if (closed || !results.begin(retry)) return;
        status();
        int skip = results.offset;
        SearchActivity.lane.execute(() -> {
            CatalogSearchPage page = Catalog.searchPage(results.type, results.query, skip);
            host.runOnUiThread(() -> {
                if (closed || results.offset != skip) return;
                results.accept(page);
                for (Catalog.Title t : page.titles) t.anime = anime.contains(t.id);
                adapter.notifyDataSetChanged();
                status();
                grid.post(this::prefetch);
            });
        });
    }

    private void status() {
        int label = results.type.equals("series") ? R.string.search_series_n : R.string.search_movies_n;
        heading.setText(App.t(label, results.titles.size()) + "  ·  " + results.query);
        if (results.error != null) status.setText(R.string.search_page_retry);
        else if (results.loading) status.setText(R.string.search_searching);
        else if (results.end) status.setText(R.string.search_page_end);
        else status.setText("");
        boolean retry = results.error != null;
        status.setVisibility(status.length() == 0 ? View.GONE : View.VISIBLE);
        status.setOnClickListener(retry ? v -> fetch(true) : null);
        status.setClickable(retry);
        status.setFocusable(retry);
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return results.titles.size(); }
        @Override public Catalog.Title getItem(int position) { return results.titles.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return true; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            Cell cell = recycled == null ? new Cell() : (Cell) recycled;
            cell.bind(getItem(position));
            return cell;
        }
    }

    private final class Cell extends LinearLayout {
        final FrameLayout art;
        final ImageView image;
        final TextView letter, name, year;

        Cell() {
            super(host);
            setOrientation(VERTICAL);
            art = new FrameLayout(host);
            art.setBackground(host.rounded(Home.CARD, host.dp(10)));
            art.setClipToOutline(true);
            image = new ImageView(host);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            letter = host.text("", 26, 0x55FFFFFF, true);
            letter.setGravity(Gravity.CENTER);
            art.addView(image, new FrameLayout.LayoutParams(-1, -1));
            art.addView(letter, new FrameLayout.LayoutParams(-1, -1));
            addView(art, new LayoutParams(-1, host.dp(140)));
            name = host.text("", 12, Home.TEXT, false);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            addView(name);
            year = host.text("", 11, Home.MUTED, false);
            addView(year);
        }

        void bind(Catalog.Title title) {
            int width = grid.getColumnWidth();
            if (width <= 0) width = host.getResources().getDisplayMetrics().widthPixels / columns;
            ViewGroup.LayoutParams params = art.getLayoutParams();
            if (params.height != width * 3 / 2) { params.height = width * 3 / 2; art.setLayoutParams(params); }
            setContentDescription(title.name);
            name.setText(title.name);
            year.setText(title.year);
            letter.setText(title.name.substring(0, title.name.offsetByCodePoints(0, 1)));
            String key = title.poster + "@" + width;
            if (!key.equals(image.getTag()) || title.poster.isEmpty()) {
                image.animate().cancel();
                image.setAlpha(1f);
                image.setTag(null);
                image.setImageDrawable(null);
                letter.setVisibility(View.VISIBLE);
                if (!title.poster.isEmpty()) host.loadImage(image, title.poster, letter, width);
            }
        }
    }
}
