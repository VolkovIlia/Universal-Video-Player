package me.champdev.weblock;

import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Type to find a site (by name, tag, language or row) or something you watched. */
public class SearchActivity extends Home {
    static final int MAX_SITES = 120, DEBOUNCE = 450;   // ms of quiet after the last key
    // Its own threads: the shared pool is often busy with poster downloads, and the answer would wait behind them
    static final ExecutorService lane = Executors.newCachedThreadPool();
    EditText box;
    LinearLayout results;
    String query = "";
    boolean keyboardShown;
    final Runnable render = this::showResults;
    final Runnable fetchTitles = this::searchTitles;
    private CatalogSearchPage.Results[] titles;
    private String titlesFor = "";
    private long titleGeneration, titleRender;
    private Set<String> anime = java.util.Collections.emptySet();

    @Override boolean tabs() { return false; }

    @Override boolean kindBadges() { return true; }   // movies, series and anime share one grid here

    @Override protected void onDestroy() {
        App.main.removeCallbacks(render);   // a pending redraw must not outlive the screen
        App.main.removeCallbacks(fetchTitles);
        looking = "";
        titleGeneration++;
        super.onDestroy();
    }

    @Override void build() {
        col.removeAllViews();
        firstCard = null;
        // The box drops down your recent searches (all of them while it is empty, the ones that start the same while typing)
        android.widget.AutoCompleteTextView ac = new android.widget.AutoCompleteTextView(this) {
            @Override public boolean enoughToFilter() { return true; }   // an empty box lists them all (else the list closes itself)
        };
        ac.setHint(App.t(R.string.search_hint));
        ac.setInputType(InputType.TYPE_CLASS_TEXT);
        ac.setTypeface(android.graphics.Typeface.DEFAULT);
        ac.setThreshold(1);
        ac.setAdapter(recentAdapter());
        ac.setDropDownBackgroundDrawable(rounded(CARD, dp(14)));
        ac.setDropDownVerticalOffset(dp(6));
        ac.setOnItemClickListener((p, v, i, id) -> searchNow());
        // A click listener makes TextView skip the keyboard on OK (DPAD_CENTER), so a remote could not open it (Fire TV): show it here
        ac.setOnClickListener(v -> { showRecent(); ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(v, 0); });
        box = ac;
        box.setSingleLine(true);
        box.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        box.setTextColor(TEXT);
        box.setHintTextColor(MUTED);
        box.setTextSize(sp(20, 17));
        box.setBackground(rounded(CARD, dp(14)));
        box.setPadding(u(18, 14), u(14, 10), u(18, 14), u(14, 10));
        iconize(box, R.drawable.ic_search, MUTED);
        box.setTextColor(TEXT);
        focusable(box, dp(14));
        android.view.View.OnFocusChangeListener ring = box.getOnFocusChangeListener();   // focusable's ring, plus the recent searches
        box.setOnFocusChangeListener((v, has) -> { ring.onFocusChange(v, has); if (has) showRecent(); });
        String asked = getIntent().getStringExtra("q");   // anantplay://search?q=...: searched at once, once (the page is drawn again later)
        if (asked != null) { getIntent().removeExtra("q"); query = asked; box.post(this::searchNow); }
        box.setText(query);
        box.setSelection(query.length());
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                query = e.toString();
                if (!titlesFor.equals(query.trim())) {
                    titles = null;
                    titlesFor = "";
                    titleGeneration++;
                }
                if (query.isEmpty()) showRecent();
                if (App.tv) return;   // a TV searches on Enter (the keyboard's Search key): the page stays still while the remote types
                // Nothing is searched or redrawn until typing pauses
                App.main.removeCallbacks(render);
                App.main.removeCallbacks(fetchTitles);
                App.main.postDelayed(render, DEBOUNCE);
                App.main.postDelayed(fetchTitles, DEBOUNCE);
            }
        });
        // "Search" on the keyboard (or Enter on a real one): hide it so the arrows can move over the results. OK on a remote is DPAD_CENTER
        // and reaches this listener as IME_NULL: it must open the keyboard (the default), not search an empty box (Fire TV never showed it)
        box.setOnEditorActionListener((v, action, ev) -> {
            boolean enter = ev != null && ev.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER && ev.getDevice() != null
                && ev.getDevice().getKeyboardType() == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC;   // not a remote whose OK sends Enter
            if (action != EditorInfo.IME_ACTION_SEARCH && !enter) return false;
            searchNow();
            return true;
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView mic = iconButton(R.drawable.ic_mic, App.t(R.string.search_voice), v -> listen(this::spoken));
        ((LinearLayout.LayoutParams) mic.getLayoutParams()).setMargins(0, 0, dp(10), 0);
        mic.setColorFilter(TEXT);
        bar.addView(mic);   // left of the box
        bar.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        col.addView(results, new LinearLayout.LayoutParams(-1, -2));
        showResults();

        // Keyboard up on the first visit only, not every time you come back from a site
        if (!keyboardShown) {
            keyboardShown = true;
            box.requestFocus();
            if (getIntent().getBooleanExtra("voice", false)) box.post(() -> listen(this::spoken));   // opened from the mic chip
            else if (!App.tv) getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    /** What was said goes in the box and is searched at once (no Enter to press after speaking). */
    void spoken(String said) {
        box.setText(said);
        box.setSelection(said.length());
        searchNow();
    }

    /** Search pressed (or a recent search picked): no waiting, the search is kept, the keyboard goes so the arrows reach the results. */
    boolean focusResults;   // TV: Enter was pressed, the results are on their way

    void searchNow() {
        query = box.getText().toString();
        focusResults = App.tv;
        remember(query);
        App.main.removeCallbacks(render);
        App.main.removeCallbacks(fetchTitles);
        ((android.widget.AutoCompleteTextView) box).dismissDropDown();
        redraw();
        searchTitles();
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(box.getWindowToken(), 0);
    }

    /** What the lists hold for a search. Found on another thread: thousands of sites, channels and film series held the screen for seconds. */
    static class Hits {
        String q;
        boolean adult;   // found with 18+ showing
        final List<Sites.Site> sites = new ArrayList<>();
        final List<Iptv.Channel> chans = new ArrayList<>();
        List<Catalog.Brand> series;   // null: the brand file is not read yet
    }

    Hits hits;
    String looking = "";   // the search `look` is on

    void look(String q) {
        final boolean adult = Iptv.adultShown();
        final String key = q + "|" + adult;
        if (key.equals(looking)) return;
        looking = key;
        lane.execute(() -> {
            Hits h = find(q, adult);
            runOnUiThread(() -> {
                if (!key.equals(looking)) return;
                looking = "";
                if (isFinishing() || !q.equals(query.trim())) return;
                hits = h;
                redraw();
                if (h.series == null) Catalog.lane.execute(() -> { boolean any = !Catalog.brands("filmseries").isEmpty(); if (any) runOnUiThread(() -> { if (q.equals(query.trim()) && !isFinishing()) look(q); }); });
            });
        });
    }

    static Hits find(String q, boolean adult) {
        Hits h = new Hits();
        h.q = q;
        h.adult = adult;
        String[] words = q.toLowerCase(Locale.ROOT).split("\\s+");
        for (Sites.Site s : Sites.all())
            if (matches(s.name + " " + s.tags + " " + s.group + " " + android.net.Uri.parse(s.url).getHost(), words)) h.sites.add(s);
        h.sites.sort((a, b) -> Integer.compare(rank(a, words[0]), rank(b, words[0])));
        List<Catalog.Brand> series = Catalog.brandsNow("filmseries");
        if (series != null) {
            series.addAll(Catalog.brandsNow("kidseries"));
            if (adult) series.addAll(Catalog.brandsNow("matureseries"));
            h.series = Catalog.findSeries(series, q);
        }
        // IPTV channels whose name, group or list has every typed word (plain contains: there are thousands)
        for (Iptv.Channel c : Iptv.list("all", "")) {
            String hay = (c.name + " " + c.group + " " + c.source).toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String w : words) if (!hay.contains(w)) { all = false; break; }
            if (all) h.chans.add(c);
        }
        Iptv.isDead("");   // the health file is read here, not when the first channel card is drawn
        return h;
    }

    /** More results are in: the remote stays on the card it was moved to, else (after Enter) it goes to the first one. */
    void redraw() {
        android.view.View at = getCurrentFocus();
        boolean in = inside(at, results), moved = in && at != autoFocus;
        Object tag = moved ? at.getTag() : null;
        showResults();
        if (!App.tv) return;
        android.view.View to = tag instanceof String ? keyed(results, (String) tag) : null;
        if (to == null && (in || focusResults) && firstCard != null) autoFocus = to = firstCard;
        if (to != null) to.requestFocus();
        String q = query.trim();
        if (titlesFor.equals(q) && hits != null && hits.q.equals(q)) focusResults = false;   // all of it is here
    }

    // ---- recent searches: prefs "searches", newest first ----

    static final int RECENT = 15;

    static List<String> recent() {
        List<String> out = new ArrayList<>();
        try {
            org.json.JSONArray a = new org.json.JSONArray(App.prefs.getString("searches", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (org.json.JSONException ignored) { }
        return out;
    }

    /** Kept when it was searched for real: Search pressed, a recent one picked, or something in the results opened. */
    static void remember(String q) {
        q = q.trim().replaceAll("\\s+", " ");
        if (q.length() < 2) return;
        List<String> all = recent();
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).equalsIgnoreCase(q)) all.remove(i);
        all.add(0, q);
        App.prefs.edit().putString("searches", new org.json.JSONArray(all.subList(0, Math.min(RECENT, all.size()))).toString()).apply();
    }

    android.widget.ArrayAdapter<String> recentAdapter() {
        return new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_dropdown_item_1line, recent()) {
            @Override public android.view.View getView(int i, android.view.View v, android.view.ViewGroup parent) {
                TextView t = (TextView) super.getView(i, v, parent);
                t.setTextColor(TEXT);
                t.setTextSize(sp(17, 15));
                t.setPadding(u(18, 14), u(12, 10), u(18, 14), u(12, 10));
                android.graphics.drawable.Drawable d = getDrawable(R.drawable.ic_search).mutate();
                d.setTint(MUTED);
                d.setBounds(0, 0, dp(20), dp(20));
                t.setCompoundDrawablesRelative(d, null, null, null);
                t.setCompoundDrawablePadding(dp(14));
                return t;
            }
        };
    }

    /** The whole list while the box is empty (an empty box filters nothing by itself). Not on a TV: the keyboard covers the popup and
     *  Back closes both, so there they are buttons under the box instead (showResults). */
    void showRecent() {
        android.widget.AutoCompleteTextView ac = (android.widget.AutoCompleteTextView) box;
        if (App.tv) return;
        ac.post(() -> {
            if (!canShowRecent(ac)) return;
            android.widget.ArrayAdapter<String> adapter = recentAdapter();
            ac.setAdapter(adapter);
            adapter.getFilter().filter(null, n -> {
                if (n > 0 && canShowRecent(ac) && ac.getAdapter() == adapter) ac.showDropDown();
            });
        });
    }

    private boolean canShowRecent(android.widget.AutoCompleteTextView ac) {
        // Filtering can finish after build() has replaced the view or after its window closed.
        return ac == box && ac.getWindowToken() != null && ac.hasWindowFocus() && ac.hasFocus()
            && ac.getText().length() == 0 && !isFinishing() && !isDestroyed();
    }

    /** Opening a result (a title, a site, a channel) keeps the search; a screen lock, Home or the voice dialog does not. */
    @Override public void startActivity(android.content.Intent in) {
        remember(query);
        super.startActivity(in);
    }

    void showResults() {
        results.removeAllViews();
        firstCard = null;
        String[] words = query.trim().toLowerCase(Locale.ROOT).split("\\s+");
        if (query.trim().isEmpty()) {
            if (App.tv && !recent().isEmpty()) {   // the recent searches, for the remote: Down from the box reaches them, no keyboard
                LinearLayout row = row(results);
                for (String q : recent()) {
                    TextView c = chip(v -> { box.setText(q); box.setSelection(q.length()); searchNow(); });
                    c.setText(q);
                    c.setBackground(rounded(CARD, dp(22)));
                    focusable(c, dp(22));
                    row.addView(c);
                    if (firstCard == null) firstCard = c;
                }
            }
            TextView tip = text(App.t(R.string.search_try), sp(14, 13), MUTED, false);
            tip.setPadding(dp(4), dp(16), 0, 0);
            results.addView(tip);
            return;
        }

        List<History.Entry> seen = new ArrayList<>();
        boolean showAdult = Iptv.adultShown();
        for (History.Entry e : History.list()) if ((showAdult || !Sites.adult(e.siteUrl)) && matches(e.title + " " + e.site + " " + e.episode, words)) seen.add(e);

        String q = query.trim();
        boolean here = hits != null && hits.q.equals(q) && hits.adult == Iptv.adultShown();
        if (!here) look(q);   // draws again when it is done
        List<Sites.Site> found = here ? hits.sites : new ArrayList<>();
        List<Iptv.Channel> chans = here ? hits.chans : new ArrayList<>();
        List<Catalog.Brand> series = here ? hits.series : null;
        // Film series: one with that name goes first, one that only holds such a film ("goblet of fire" finds Harry Potter) under the titles
        boolean haveSeries = series != null && !series.isEmpty(), named = haveSeries && Catalog.says(series.get(0).keys[0], Catalog.searchKey(q).trim().split(" "));
        if (named) seriesRow(series);
        boolean titlesPending = q.length() >= 2 && (titles == null || !titlesFor.equals(q));
        boolean haveTitles = titlesFor.equals(q) && anyTitles(titles);
        boolean titleArea = showTitleRows(q);
        if (!titleArea && !here && !haveTitles) {
            // The lists and the catalogue are still on their way.
            results.addView(heading(App.t(R.string.search_movies_series)));
            results.addView(searching());
            titleArea = true;
        }
        if (haveSeries && !named) seriesRow(series);
        if (here && seen.isEmpty() && found.isEmpty() && chans.isEmpty() && !haveSeries && !haveTitles && !titlesPending && !titleArea) {
            TextView none = text(App.t(R.string.search_nothing, q), sp(16, 14), MUTED, false);
            none.setPadding(dp(4), dp(16), 0, 0);
            results.addView(none);
            return;
        }
        if (!seen.isEmpty()) {
            results.addView(heading(App.t(R.string.search_you_watched)));
            LinearLayout row = row(results);
            for (History.Entry e : seen) row.addView(historyCard(e));
        }
        if (!chans.isEmpty()) {
            results.addView(heading(App.t(R.string.search_channels_n, chans.size())));
            int cols = across(6, 3, 150);
            LinearLayout row = row(results);
            for (Iptv.Channel c : chans.subList(0, Math.min(14, chans.size()))) row.addView(channelCard(c, cols, "search"));
            if (chans.size() > 14) {
                TextView more = text(App.t(R.string.search_all_n, chans.size()), sp(17, 15), TEXT, true);
                more.setGravity(Gravity.CENTER);
                more.setLayoutParams(cardParams(squareDp(cols), squareDp(cols)));
                more.setBackground(rounded(0xFF2A2236, dp(14)));
                focusable(more, dp(14));
                more.setOnClickListener(v -> startActivity(new android.content.Intent(this, IptvActivity.class).putExtra("type", "all").putExtra("key", "")
                    .putExtra("title", App.t(R.string.search_channels_for, q)).putExtra("q", q)));
                row.addView(more);
            }
        }
        if (!found.isEmpty()) {
            boolean cut = found.size() > MAX_SITES;
            results.addView(heading(cut ? App.t(R.string.search_sites_cut, found.size(), MAX_SITES) : App.t(R.string.search_sites_n, found.size())));
            Grid grid = new Grid(results);
            for (Sites.Site s : cut ? found.subList(0, MAX_SITES) : found) grid.add(s);
        }
    }

    void seriesRow(List<Catalog.Brand> series) {
        results.addView(heading(App.t(R.string.home_film_series)));
        LinearLayout row = row(results);
        for (Catalog.Brand b : series.subList(0, Math.min(rowMax(), series.size()))) row.addView(brandTile(new String[]{b.list, b.id, b.name, b.color, b.image}));
        if (firstCard == null) firstCard = row.getChildAt(0);
    }

    private static boolean anyTitles(CatalogSearchPage.Results[] kinds) {
        if (kinds == null) return false;
        for (CatalogSearchPage.Results kind : kinds) if (!kind.titles.isEmpty()) return true;
        return false;
    }

    private boolean showTitleRows(String q) {
        long rendered = ++titleRender;
        if (q.length() < 2) return false;
        if (titles == null || !titlesFor.equals(q)) {
            results.addView(heading(App.t(R.string.search_movies_series)));
            results.addView(searching());
            return true;
        }
        long generation = titleGeneration;
        boolean shown = false;
        for (CatalogSearchPage.Results kind : titles) {
            boolean series = kind.type.equals("series");
            if (kind.titles.isEmpty() && kind.end) continue;
            shown = true;
            results.addView(titleHeading(kind, series));
            if (kind.error != null) {
                results.addView(note(App.t(R.string.search_catalog_failed)));
                TextView retry = text(App.t(R.string.search_page_retry), sp(15, 13), TEXT, true);
                retry.setMinHeight(dp(44));
                focusable(retry, dp(10));
                retry.setOnClickListener(v -> {
                    if (currentTitleAction(kind, generation, rendered) && kind.error != null) {
                        request(kind, generation, true);
                    }
                });
                results.addView(retry);
            } else if (kind.titles.isEmpty()) {
                results.addView(searching());
            } else {
                LinearLayout row = row(results);
                ((HorizontalScrollView) row.getParent()).setTag(kind);
                int count = Math.min(15, kind.titles.size());
                for (int i = 0; i < count; i++) row.addView(posterCard(kind.titles.get(i), posterW()));
            }
        }
        return shown;
    }

    private View titleHeading(CatalogSearchPage.Results kind, boolean series) {
        TextView count = heading(App.t(series ? R.string.search_series_n : R.string.search_movies_n,
            kind.titles.size()));
        if (kind.titles.isEmpty()) return count;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        TextView all = text(App.t(series ? R.string.search_all_series : R.string.search_all_movies),
            sp(15, 13), TEXT, true);
        all.setGravity(Gravity.CENTER);
        all.setMinHeight(dp(44));
        all.setPadding(dp(8), 0, dp(8), 0);
        focusable(all, dp(10));
        long generation = titleGeneration, rendered = titleRender;
        all.setOnClickListener(v -> {
            if (currentTitleAction(kind, generation, rendered) && !kind.titles.isEmpty()) {
                ListActivity.openSearch(this, kind.query, kind.type);
            }
        });
        row.addView(all);
        return row;
    }

    private boolean currentTitleAction(CatalogSearchPage.Results kind, long generation, long rendered) {
        return rendered == titleRender && current(generation, kind.query) && kind.query.equals(titlesFor);
    }

    private void refreshTitleResults() {
        View focus = getCurrentFocus();
        HorizontalScrollView movies = results.findViewWithTag(titles[0]);
        HorizontalScrollView series = results.findViewWithTag(titles[1]);
        redraw();
        restoreTitleRow(movies, focus);
        restoreTitleRow(series, focus);
    }

    private void restoreTitleRow(HorizontalScrollView previous, View focus) {
        if (previous == null || previous.getChildCount() == 0) return;
        HorizontalScrollView replacement = results.findViewWithTag(previous.getTag());
        if (replacement == null) return;
        if (inside(focus, previous) && focus.getTag() instanceof String) {
            View poster = keyed(replacement, (String) focus.getTag());
            if (poster != null) poster.requestFocus();
        }
        // Keep a pending offset on the row in case the other provider answers before layout.
        Integer pending = (Integer) previous.getChildAt(0).getTag();
        int x = pending == null ? previous.getScrollX() : pending;
        if (x == 0) return;
        View row = replacement.getChildAt(0);
        row.setTag(x);
        replacement.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                replacement.removeOnLayoutChangeListener(this);
                row.setTag(null);
                replacement.scrollTo(x, 0);
            }
        });
    }

    /** Independent first-page previews; Kitsu labels an answer but never gates it. */
    void searchTitles() {
        String q = query.trim();
        if (q.length() < 2) return;
        if (titles == null || !q.equals(titlesFor)) {
            titlesFor = q;
            long generation = ++titleGeneration;
            titles = new CatalogSearchPage.Results[] {
                new CatalogSearchPage.Results("movie", q), new CatalogSearchPage.Results("series", q)
            };
            anime = java.util.Collections.emptySet();
            lane.execute(() -> {
                Set<String> ids = Catalog.animeIds(q);
                runOnUiThread(() -> {
                    if (!current(generation, q)) return;
                    anime = ids;
                    for (CatalogSearchPage.Results kind : titles) markAnime(kind.titles);
                    refreshTitleResults();
                });
            });
        }
        for (CatalogSearchPage.Results kind : titles) if (kind.titles.isEmpty()) request(kind, titleGeneration, true);
    }

    private boolean current(long request, String q) {
        return request == titleGeneration && q.equals(query.trim()) && !isDestroyed() && !isFinishing();
    }

    private void markAnime(List<Catalog.Title> values) {
        for (Catalog.Title title : values) title.anime = anime.contains(title.id);
    }

    private void request(CatalogSearchPage.Results kind, long request, boolean retry) {
        if (!current(request, kind.query) || !kind.begin(retry)) return;
        int offset = kind.offset;
        lane.execute(() -> {
            CatalogSearchPage page = Catalog.searchPage(kind.type, kind.query, offset);
            runOnUiThread(() -> {
                if (!current(request, kind.query) || offset != kind.offset) return;
                markAnime(page.titles);
                kind.accept(page);
                refreshTitleResults();
                if (kind.titles.isEmpty()) request(kind, request, false);
            });
        });
    }

    /** A spinner and a line while the catalog answers. */
    LinearLayout searching() {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(4), dp(8), 0, dp(8));
        line.addView(new Spinner(this), new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView t = text(App.t(R.string.search_searching), sp(15, 13), MUTED, false);
        t.setPadding(dp(12), 0, 0, 0);
        line.addView(t);
        return line;
    }

    /** Every typed word must appear somewhere in the text, accents ignored ("amelie" finds Amélie). */
    static boolean matches(String text, String[] words) {
        String t = Catalog.plain(text);
        for (String w : words) if (!w.isEmpty() && !t.contains(Catalog.plain(w))) return false;
        return true;
    }

    /** Name starts with it, then name contains it, then the lists' picks, then the rest. */
    static int rank(Sites.Site s, String word) {
        String n = s.name.toLowerCase(Locale.ROOT);
        return (n.startsWith(word) ? 0 : n.contains(word) ? 2 : 4) + (s.pick ? 0 : 1);
    }
}
