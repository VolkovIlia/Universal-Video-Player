package me.champdev.weblock;

import android.content.Intent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One streaming service: its brands as tiles (Disney+ > Marvel, Pixar...), then rows of what is on it, movies or series: popular,
 * top rated, new, and a row per genre.
 * Opened with "brand" it is that brand's page: rows of what is new, popular and top rated, a row per group of the brand
 * (Marvel: MCU, Avengers, X-Men...), then its whole list as a grid, newest first. A short one (a film series) is that grid alone.
 * Opened with one of the film series lists alone, it is all of that list's series as a grid.
 * Every row shows 15 and ends in More, which opens all of it as a grid in the same order.
 */
public class PlatformActivity extends Home {
    String kind;   // the service's page: movie | series; a brand's page: "" both, movie | series
    boolean focusKind;   // a kind chip was just pressed: the remote stays on it

    @Override boolean tabs() { return false; }

    @Override void build() {
        col.removeAllViews();
        firstCard = null;
        nextPage = null;
        stepCards = 0;
        built++;
        String id = getIntent().getStringExtra("platform"), brand = getIntent().getStringExtra("brand");
        String[] s = Catalog.service(id);
        final int at = built;
        if (s == null && brand == null) {   // a brand can also come from a list that is no service (studios, kids)
            if ("watching".equals(id)) allWatching(); else if (id != null && id.endsWith("series")) allSeries(id, at); else finish();
            return;
        }
        if (brand != null) {
            if (kind == null) kind = "";
            focusFirst = App.tv && !skipFocus;
            brandPage(id, brand, at);
            return;
        }
        if (kind == null) kind = "series".equals(getIntent().getStringExtra("kind")) ? "series" : "movie";

        TextView title = text(s[1], sp(26, 22), TEXT, true);
        title.setPadding(0, 0, 0, dp(6));
        col.addView(title);
        // Brands arrive a moment later (one small file, kept for 6 hours); a service without any keeps no gap
        LinearLayout brands = new LinearLayout(this);
        brands.setOrientation(LinearLayout.VERTICAL);
        col.addView(brands);
        Catalog.lane.execute(() -> {
            List<Catalog.Brand> list = Catalog.brands(id);
            runOnUiThread(() -> {
                if (at != built || list.isEmpty()) return;
                LinearLayout row = row(brands);
                for (Catalog.Brand b : list)
                    row.addView(platformTile(b.name, b.color, v -> startActivity(new Intent(this, PlatformActivity.class).putExtra("platform", id).putExtra("brand", b.id))));
            });
        });

        boolean pressed = focusKind;
        kindChips(col, new String[][]{{"movie", App.t(R.string.home_tab_movies)}, {"series", App.t(R.string.title_show)}}, this::build);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        col.addView(holder);
        String extra = "genre=" + Catalog.PLATFORM + id, type = kind;
        List<Catalog.Title> hit = Catalog.cached(type, extra);
        if (hit != null && !hit.isEmpty()) platformRows(holder, s[1], hit, id);
        else {
            skeleton(row(holder), posterW());
            App.io.execute(() -> {
                List<Catalog.Title> list = Catalog.list(type, extra);
                runOnUiThread(() -> {
                    if (at != built) return;
                    holder.removeAllViews();
                    if (list == null || list.isEmpty()) {
                        TextView retry = text(App.t(list == null ? R.string.home_catalog_retry : R.string.home_nothing_here), sp(15, 13), TEXT, true);
                        retry.setPadding(dp(14), dp(12), dp(14), dp(12));
                        retry.setBackground(rounded(CARD, dp(14)));
                        focusable(retry, dp(14));
                        retry.setOnClickListener(v -> build());
                        holder.addView(retry, new LinearLayout.LayoutParams(-2, -2));
                        focusContent(retry);
                    } else {
                        platformRows(holder, s[1], list, id);
                        if (firstCard != null) focusContent(firstCard);
                    }
                });
            });
        }
        focusFirst = App.tv && firstCard == null && !skipFocus && !pressed;   // the list is not here yet: it hands the remote over when it is
        android.view.View first = firstCard;   // a list that was here at once: the remote starts on its first poster (not when coming back to this page)
        if (App.tv && first != null && !skipFocus && !pressed && !first.requestFocus()) col.post(first::requestFocus);
    }

    /** Chips that pick the kind; the one pressed keeps the remote while the page is drawn again. */
    void kindChips(LinearLayout into, String[][] chips, Runnable redraw) {
        LinearLayout row = row(into);
        for (String[] c : chips) {
            boolean on = c[0].equals(kind);
            TextView chip = chip(v -> { kind = c[0]; focusKind = true; redraw.run(); });
            chip.setText(c[1]);
            chip.setTextColor(on ? BG : TEXT);
            chip.setBackground(rounded(on ? TEXT : CARD, dp(22)));
            focusable(chip, dp(22));
            if (App.tv && focusKind && on) chip.post(chip::requestFocus);
            row.addView(chip);
        }
        focusKind = false;
    }

    void titlesRow(LinearLayout into, String page, String name, String count, List<Catalog.Title> list) {
        titlesRow(into, page, name, count, list, null);
    }

    /** `pages`: the list goes on in the setup (a platform, or a genre of it), so More opens a grid that keeps loading. */
    void titlesRow(LinearLayout into, String page, String name, String count, List<Catalog.Title> list, String pages) {
        into.addView(heading(name, count));
        posterRow(row(into), page + "  ·  " + name, list, kind, pages);
    }

    /**
     * A service's list as rows: as it came (popular first), the best rated, the newest, then one row per genre with enough titles.
     * From the viewer's AIOMetadata setup, Popular and the genres go on past these (their More pages through the setup's list).
     */
    void platformRows(LinearLayout into, String page, List<Catalog.Title> list, String id) {
        String all = Catalog.PLATFORM + id;
        boolean more = Aio.forList(kind, "genre=" + all) != null;
        titlesRow(into, page, App.t(R.string.home_popular), "", list, more ? all : null);
        List<Catalog.Title> rated = new ArrayList<>(), fresh = new ArrayList<>();
        for (Catalog.Title t : list) {
            if (Catalog.Brand.number(t.rating) > 0) rated.add(t);
            if (!t.released.isEmpty()) fresh.add(t);
        }
        rated.sort((x, y) -> Float.compare(Catalog.Brand.number(y.rating), Catalog.Brand.number(x.rating)));
        fresh.sort((x, y) -> y.released.compareTo(x.released));
        if (rated.size() >= 5) titlesRow(into, page, App.t(R.string.home_top_rated), "", rated);
        if (fresh.size() >= 5) titlesRow(into, page, App.t(R.string.home_new), "", fresh);
        Map<String, List<Catalog.Title>> genres = new java.util.LinkedHashMap<>();
        for (Catalog.Title t : list)
            for (String g : t.genres.split(" · ")) if (!g.isEmpty()) genres.computeIfAbsent(g, k -> new ArrayList<>()).add(t);
        List<Map.Entry<String, List<Catalog.Title>>> rows = new ArrayList<>(genres.entrySet());
        rows.sort((x, y) -> y.getValue().size() - x.getValue().size());
        for (Map.Entry<String, List<Catalog.Title>> g : rows.subList(0, Math.min(10, rows.size())))
            if (g.getValue().size() >= 6) titlesRow(into, page, g.getKey(), more ? "" : String.valueOf(g.getValue().size()), g.getValue(),
                more && Aio.forList(kind, "genre=" + all + ":" + g.getKey()) != null ? all + ":" + g.getKey() : null);
    }

    /**
     * Every film series of a list ("filmseries", or the children's "kidseries") as grids of pictures: Popular (the file's own
     * order, as in the row that led here), then one per kind the file gives them, the most voted series first. A list without
     * kinds is one grid.
     */
    void allSeries(String list, int at) {
        col.addView(heading(App.t(R.string.home_film_series), list.equals("kidseries") ? App.t(R.string.home_kids) : ""));
        focusFirst = App.tv && !skipFocus;
        List<Catalog.Brand> now = Catalog.brandsNow(list);
        if (now != null) { showSeries(list, now); return; }
        LinearLayout quiet = new LinearLayout(this);   // the first start: blocks where the tiles will be
        quiet.setOrientation(LinearLayout.VERTICAL);
        col.addView(quiet);
        Grid grid = new Grid(quiet, across(5, 2, 200));
        for (int i = 0; i < 4 * grid.cols; i++) {
            android.view.View v = new android.view.View(this);
            v.setLayoutParams(cardParams(grid.cell, grid.cell * 9 / 16));
            v.setBackground(rounded(CARD, dp(12)));
            grid.add(v);
        }
        Catalog.lane.execute(() -> {
            List<Catalog.Brand> all = Catalog.brands(list);
            runOnUiThread(() -> {
                if (at != built) return;
                col.removeView(quiet);
                showSeries(list, all);
            });
        });
    }

    void showSeries(String list, List<Catalog.Brand> all) {
        if (all.isEmpty()) { col.addView(note(App.t(R.string.home_catalog_offline))); return; }
        Map<String, List<Catalog.Brand>> parts = new java.util.LinkedHashMap<>();
        for (Catalog.Brand b : all) if (!b.genre.isEmpty()) parts.computeIfAbsent(b.genre, k -> new ArrayList<>()).add(b);
        for (List<Catalog.Brand> l : parts.values()) l.sort((x, y) -> y.votes() - x.votes());
        if (parts.isEmpty()) seriesGrid(list, all);
        else {
            col.addView(heading(App.t(R.string.home_popular), ""));
            seriesGrid(list, all.subList(0, Math.min(15, all.size())));
        }
        for (Map.Entry<String, List<Catalog.Brand>> p : parts.entrySet()) {
            col.addView(heading(p.getKey(), ""));
            seriesGrid(list, p.getValue());
        }
        col.post(this::checkLazy);
    }

    /** Home's Continue watching, all of it as a grid. */
    void allWatching() {
        List<History.Entry> all = watching(eventsNow(System.currentTimeMillis() / 1000, null));
        if (all.isEmpty()) { finish(); return; }   // the last one was removed here
        col.addView(heading(App.t(R.string.home_continue_watching)));
        Grid grid = new Grid(col, across(4, 2, 230));
        for (History.Entry e : all) {
            android.view.View card = historyCard(e);
            card.setLayoutParams(cardParams(grid.cell, grid.cell * 9 / 16));
            grid.add(card);
        }
        android.view.View first = firstCard;   // the first card (historyCard sets it)
        if (App.tv && first != null && !skipFocus && !first.requestFocus()) col.post(first::requestFocus);
    }

    /** Rows of tiles. Each has its height from the start and gets its tiles when it is on screen or half a screen from it. */
    void seriesGrid(String list, List<Catalog.Brand> some) {
        int cols = across(5, 2, 200);
        boolean top = firstCard == null;   // the page's first rows are there at once
        for (int i = 0; i < some.size(); i += cols) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.VERTICAL);
            Grid grid = new Grid(line, cols);
            col.addView(line, new LinearLayout.LayoutParams(-1, dp(grid.cell * 9 / 16) + grid.gap));
            List<Catalog.Brand> part = some.subList(i, Math.min(some.size(), i + cols));
            Runnable fill = () -> {
                for (Catalog.Brand b : part) {
                    android.view.View tile = seriesTile(b.name, b.image, grid.cell, v -> startActivity(new Intent(this, PlatformActivity.class).putExtra("platform", list).putExtra("brand", b.id)));
                    grid.add(tile);
                    if (firstCard == null) focusContent(tile);
                }
            };
            // The row the remote was on is there at once too: the same series can sit in Popular and in its kind
            if (top && i < 4 * cols || focusPath != null && focusPath[0] == col.indexOfChild(line)) fill.run();
            else lazy.add(new Object[]{line, fill});
        }
    }

    void brandPage(String platform, String brand, int at) {
        TextView title = text("", sp(26, 22), TEXT, true);
        title.setPadding(0, 0, 0, dp(6));
        col.addView(title);
        Catalog.lane.execute(() -> {
            Catalog.Brand found = null;
            for (Catalog.Brand b : Catalog.brands(platform)) if (b.id.equals(brand)) found = b;
            final Catalog.Brand b = found;
            runOnUiThread(() -> {
                if (at != built) return;
                if (b == null) { col.addView(note(App.t(R.string.home_catalog_offline))); return; }
                title.setText(b.name);
                try { title.setTextColor(android.graphics.Color.parseColor(b.color)); } catch (RuntimeException ignored) { }
                LinearLayout body = new LinearLayout(this);
                body.setOrientation(LinearLayout.VERTICAL);
                col.addView(body);
                showBrand(b, body);
                if (App.tv && firstCard != null && !skipFocus) focusContent(firstCard);
            });
        });
    }

    /** All / Movies / Series chips, then the brand's rows for the picked kind. */
    void showBrand(Catalog.Brand b, LinearLayout body) {
        body.removeAllViews();
        firstCard = null;
        nextPage = null;
        stepCards = 0;
        built++;   // a page of the grid still on its way belongs to the chip picked before
        boolean movies = false, series = false;
        for (Catalog.Title t : b.titles) { if (t.series()) series = true; else movies = true; }
        if (movies && series)
            kindChips(body, new String[][]{{"", App.t(R.string.home_all)}, {"movie", App.t(R.string.home_tab_movies)}, {"series", App.t(R.string.title_show)}}, () -> showBrand(b, body));
        // What is new, popular and top rated (a short list is all in its other rows already), the brand's groups, then everything
        boolean many = !getIntent().getStringExtra("platform").endsWith("series") && b.list(kind, "new").size() >= 30;
        List<String[]> rows = new ArrayList<>();   // {row, name}
        rows.add(new String[]{"new", App.t(R.string.home_new)});
        rows.add(new String[]{"popular", App.t(R.string.home_popular)});
        rows.add(new String[]{"rated", App.t(R.string.home_top_rated)});
        for (String[] g : b.groups)
            rows.add(new String[]{g[0], g[0].equals("animation") ? App.t(R.string.home_animation) : g[0].equals("documentary") ? App.t(R.string.home_documentaries) : g[1]});
        String full = kind.isEmpty() ? movies ? "movie" : "series" : kind;   // the kind the grid at the end lists
        if (many && kind.isEmpty() && movies && series) rows.add(new String[]{"series", App.t(R.string.title_show)});
        for (int i = 0; i < rows.size(); i++) {
            String[] r = rows.get(i);
            List<Catalog.Title> list = b.list(kind, r[0]);
            boolean top = i < 3;
            // an older file has no numbers to order by: no such rows
            if (list.isEmpty() || top && (!many || list.size() < 5 || list.get(0).pop <= 0 && list.get(0).votes <= 0)) continue;
            boolean whole = r[0].equals("series");   // the brand's whole list: its More goes on through it, file after file
            titlesRow(body, b.name, r[1], top || whole ? "" : String.valueOf(list.size()), list, whole ? Catalog.BRAND + b.id + "/" + r[0] : null);
        }
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        if (many) body.addView(heading(App.t(full.equals("movie") ? R.string.home_tab_movies : R.string.title_show), ""));
        else if (!b.groups.isEmpty()) body.addView(heading(App.t(R.string.home_all), ""));
        body.addView(holder);
        Grid grid = new Grid(holder, posterCols());
        if (many) loadPage(full, Catalog.BRAND + b.id + "/" + full, 0, holder, grid, built);
        else for (Catalog.Title t : b.list(kind, "new")) grid.add(posterCard(t, grid.cell));
    }
}
