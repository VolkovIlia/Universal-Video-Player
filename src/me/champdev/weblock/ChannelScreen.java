package me.champdev.weblock;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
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
        void loadMore();
        void home();
        void chooseRecent(String url);
    }

    private final Activity activity;
    private final FrameLayout root;
    private final LinearLayout content;
    private final ScrollView scroller;
    private final EditText address;
    private final Actions actions;
    private final int pad;
    private final List<String> recents = new ArrayList<>();
    private EditText search;
    private ChannelData.Scan scan;
    private ChannelData.Structure structure;
    private String activeId, error, status, paginationError;
    private boolean busy;
    private boolean hasMore, loadingMore, paginationEnded, paginationFailed;
    private int savedScroll;
    private View initialFocus, opening;
    private ChannelGrid grid;
    private boolean forceFocus;
    private String focusedKey;

    ChannelScreen(Activity activity, android.webkit.WebView web, Actions actions) {
        this.activity = activity;
        this.actions = actions;
        pad = dp(App.tv ? 48 : 14);
        root = new FrameLayout(activity);
        root.setBackgroundColor(Home.BG);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        scroller = new ScrollView(activity);
        scroller.setFillViewport(true);
        scroller.setBackgroundColor(Home.BG);
        scroller.setFocusable(false);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setFocusable(false);
        content.setPadding(pad, dp(App.tv ? 28 : 14), pad, dp(32));
        scroller.addView(content);
        root.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
        scroller.setOnScrollChangeListener((v, x, y, oldX, oldY) -> prefetch());
        address = field("pornhub.com или sxyprn.net");
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        grid = new ChannelGrid(activity, new ChannelGrid.Actions() {
            @Override public void open(ChannelData.Item item) { actions.openItem(item); }
            @Override public void focused(String key) { focusedKey = key; }
            @Override public void prefetch() { ChannelScreen.this.prefetch(); }
            @Override public void loadMore() { actions.loadMore(); }
        });
        build();
    }

    View view() { return root; }

    void resetChannel() {
        scan = null;
        structure = null;
        activeId = null;
        error = null;
        status = null;
        busy = false;
        hasMore = false;
        loadingMore = false;
        paginationEnded = false;
        paginationFailed = false;
        savedScroll = 0;
        build();
    }

    void clearOperations() { activeId = null; build(); }
    void setAddress(String value) { if (value != null) address.setText(value); }

    void setRecents(List<String> values) {
        recents.clear();
        recents.addAll(values);
        build();
    }

    void setLoading(String message) {
        hideOpening(); status = message;
        busy = true;
        error = null;
        savedScroll = scroller.getScrollY();
        build();
    }

    void showOpening(String message) {
        hideOpening(); scroller.setVisibility(View.INVISIBLE);
        opening = ChannelOpening.create(activity, message);
        root.addView(opening, new FrameLayout.LayoutParams(-1, -1)); opening.requestFocus();
    }

    void hideOpening() {
        if (opening == null) return;
        root.removeView(opening); opening = null; scroller.setVisibility(View.VISIBLE);
    }

    void setError(String message) {
        hideOpening(); error = message;
        status = null;
        busy = false;
        loadingMore = false;
        paginationFailed = false;
        savedScroll = scroller.getScrollY();
        build();
    }

    void setChannel(ChannelData.Scan value, ChannelData.Structure shape, boolean more, boolean append) {
        int before = scan == null ? 0 : scan.items.size();
        boolean sameList = scan != null && scan.documentUrl != null
            && scan.documentUrl.equals(value.documentUrl) && ChannelData.sameItems(scan, value);
        boolean sameStructure = shape != null && shape == structure;
        if (!append && sameStructure && scan != null && grid != null && !busy
            && grid.view().getParent() != null) {
            scan = value; hasMore = more;
            paginationEnded = shape == null || !more; loadingMore = false;
            paginationFailed = false; paginationError = null; error = null; status = null; busy = false;
            if (!sameList) {
                savedScroll = 0; forceFocus = true; focusedKey = null;
                grid.reset(value, gridState());
                scroller.post(() -> { scroller.scrollTo(0, 0); ensureFocus(); prefetch(); });
            }
            return;
        }
        savedScroll = !append && !sameList ? 0 : scroller.getScrollY();
        scan = value; structure = shape; hasMore = more;
        paginationEnded = shape != null && !more; loadingMore = false;
        paginationFailed = false; paginationError = null; error = null; status = null; busy = false;
        if (!append && !sameList) { forceFocus = true; focusedKey = null; }
        if (append && before > 0 && grid != null) {
            if (value.items.size() > before) grid.append(value, gridState());
            else grid.pager(gridState(), value.items.size());
            scroller.post(() -> { scroller.scrollTo(0, savedScroll); ensureFocus(); prefetch(); });
            return;
        }
        build();
    }

    void setLoadingMore() {
        loadingMore = true;
        paginationFailed = false;
        paginationError = null;
        savedScroll = scroller.getScrollY();
        if (scan != null && grid != null && !busy) grid.pager(gridState(), scan.items.size());
        else build();
    }

    void setPaginationEnd() {
        hasMore = false;
        paginationEnded = true;
        loadingMore = false;
        paginationFailed = false;
        paginationError = null;
        savedScroll = scroller.getScrollY();
        if (scan != null && grid != null && !busy) grid.pager(gridState(), scan.items.size());
        else build();
    }

    void setPaginationError(String message) {
        hasMore = true;
        loadingMore = false;
        paginationFailed = true;
        paginationError = message;
        savedScroll = scroller.getScrollY();
        if (scan != null && grid != null && !busy) grid.pager(gridState(), scan.items.size());
        else build();
    }

    private ChannelGrid.State gridState() {
        return new ChannelGrid.State(loadingMore, paginationFailed, paginationError,
            paginationEnded, hasMore);
    }

    void focusAddress() {
        ChannelFocus.focusAddress(activity, scroller, address);
    }

    void ensureFocusNow() {
        if (App.tv) ensureFocus();
    }

    private void build() {
        initialFocus = null;
        content.removeAllViews();
        content.addView(header());
        content.addView(addressCard());
        if (recents.size() > 0 && scan == null) content.addView(recentCard());
        if (busy) content.addView(loadingCard());
        if (error != null) content.addView(errorCard());
        if (scan != null && !busy) {
            content.addView(toolbar());
            grid.reset(scan, gridState());
            content.addView(grid.view());
            initialFocus = grid.firstFocusable();
        }
        if (App.tv && initialFocus == null) initialFocus = ChannelFocus.findFocusable(content);
        scroller.post(() -> {
            scroller.scrollTo(0, savedScroll);
            ensureFocus();
            prefetch();
        });
    }

    private void prefetch() {
        ChannelPager.prefetch(scroller, hasMore && !loadingMore && !paginationFailed &&
            !busy && scan != null, actions::loadMore);
    }

    private void ensureFocus() {
        if (!App.tv || opening != null) return;
        View focused = scroller.findFocus();
        if (!forceFocus && focused != null && ChannelFocus.inside(content, focused)) return;
        View remembered = forceFocus ? null : ChannelFocus.findByTag(content, focusedKey);
        if (remembered != null && remembered.requestFocus()) return;
        forceFocus = ChannelFocus.ensure(scroller, content, initialFocus, address, forceFocus);
    }

    private View header() {
        LinearLayout box = new LinearLayout(activity);
        box.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("AnantPlay", App.tv ? 30 : 24, Home.TEXT, true);
        android.text.SpannableString brand = new android.text.SpannableString("AnantPlay");
        brand.setSpan(new android.text.style.ForegroundColorSpan(Home.ACCENT), 5, 9, 0);
        title.setText(brand);
        copy.addView(title);
        TextView subtitle = text("Сайт как канал", App.tv ? 16 : 13, Home.MUTED, false);
        subtitle.setPadding(0, dp(2), 0, 0);
        copy.addView(subtitle);
        box.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView home = action("Медиатека", false);
        home.setOnClickListener(v -> actions.home());
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, dp(44));
        hp.leftMargin = dp(12);
        box.addView(home, hp);
        return box;
    }

    private View addressCard() {
        if (address.getParent() instanceof ViewGroup) {
            ((ViewGroup) address.getParent()).removeView(address);
        }
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(App.tv ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(background(Home.CARD, 14, false));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(14);
        card.setLayoutParams(cp);
        address.setHint("Адрес сайта");
        address.setTextColor(Home.TEXT);
        address.setHintTextColor(Home.MUTED);
        address.setTextSize(App.tv ? 18 : 16);
        address.setPadding(dp(12), dp(10), dp(12), dp(10));
        address.setBackground(background(0xFF24202D, 10, false));
        address.setOnEditorActionListener((v, action, event) -> {
            submitAddress();
            return true;
        });
        card.addView(address, new LinearLayout.LayoutParams(
            App.tv ? 0 : -1, -2, App.tv ? 1 : 0));
        TextView go = action("Открыть канал", true);
        go.setOnClickListener(v -> submitAddress());
        if (scan == null && initialFocus == null) initialFocus = go;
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

    private View recentCard() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(14), 0, 0);
        box.addView(ChannelCards.sectionLabel(activity, "Недавние каналы"));
        HorizontalScrollView row = horizontal();
        LinearLayout values = new LinearLayout(activity);
        for (String url : recents) {
            TextView chip = action(url.replaceFirst("^https?://", "").replaceAll("/$", ""), false);
            chip.setOnClickListener(v -> actions.chooseRecent(url));
            addChip(values, chip);
        }
        row.addView(values);
        box.addView(row);
        return box;
    }

    private View loadingCard() {
        LinearLayout card = new LinearLayout(activity);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(background(Home.CARD, 12, false));
        ProgressBar bar = new ProgressBar(activity);
        card.addView(bar, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView message = text(status == null ? "Загрузка…" : status, 15, Home.TEXT, false);
        message.setPadding(dp(12), 0, 0, 0);
        card.addView(message);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private View errorCard() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(background(0xFF2A1720, 12, false));
        card.addView(text(error, 15, Home.TEXT, false));
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(0, dp(12), 0, 0);
        TextView retry = action("Повторить", false);
        retry.setOnClickListener(v -> actions.retry());
        row.addView(retry);
        TextView site = action("Открыть сайт", false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.leftMargin = dp(8);
        site.setOnClickListener(v -> actions.openSite());
        row.addView(site, sp);
        card.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(14);
        card.setLayoutParams(lp);
        return card;
    }

    private View toolbar() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(16), 0, dp(8));
        if (structure != null && structure.search != null) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            search = field("Поиск по сайту");
            search.setTextColor(Home.TEXT);
            search.setHintTextColor(Home.MUTED);
            search.setTextSize(16);
            search.setSingleLine(true);
            search.setPadding(dp(12), dp(10), dp(12), dp(10));
            search.setBackground(background(0xFF24202D, 10, false));
            search.setOnEditorActionListener((v, action, event) -> {
                submitSearch();
                return true;
            });
            row.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
            TextView go = action("Найти", true);
            go.setOnClickListener(v -> submitSearch());
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, dp(44));
            gp.leftMargin = dp(8);
            row.addView(go, gp);
            box.addView(row);
        }
        addOperations(box, "Категории", structure == null ? null : structure.categories, null);
        addOperations(box, "Теги", structure == null ? null : structure.tags, "#");
        addOperations(box, "Фильтры", structure == null ? null : structure.filters, null);
        if (activeId != null) {
            TextView clear = action("Сбросить условия", false);
            clear.setOnClickListener(v -> actions.clearOperations());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = dp(8);
            box.addView(clear, lp);
        }
        return box;
    }

    private void submitSearch() {
        if (search == null) return;
        ChannelFocus.hideKeyboard(activity, search);
        actions.search(search.getText().toString());
    }

    private void addOperations(LinearLayout box, String title, List<ChannelData.Operation> values,
                               String prefix) {
        if (values == null || values.isEmpty()) return;
        box.addView(ChannelCards.sectionLabel(activity, title));
        HorizontalScrollView row = horizontal();
        LinearLayout chips = new LinearLayout(activity);
        for (ChannelData.Operation operation : values) {
            String label = operation.label == null ? operation.id : operation.label;
            TextView chip = action((prefix == null ? "" : prefix) + label,
                operation.id.equals(activeId));
            if (initialFocus == null) initialFocus = chip;
            chip.setOnClickListener(v -> {
                activeId = operation.id;
                build();
                actions.operation(operation);
            });
            addChip(chips, chip);
        }
        row.addView(chips);
        box.addView(row);
    }

    private TextView action(String value, boolean primary) {
        TextView view = text(value, App.tv ? 15 : 13, primary ? Home.BG : Home.TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setPadding(dp(14), dp(9), dp(14), dp(9));
        view.setMinHeight(dp(44));
        StateListDrawable states = new StateListDrawable();
        GradientDrawable focused = background(Home.CARD_HI, 10, false);
        focused.setStroke(dp(2), Home.ACCENT);
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[0], background(primary ? Home.ACCENT : Home.CARD, 10, true));
        view.setBackground(states);
        view.setFocusable(true);
        view.setClickable(true);
        return view;
    }

    private EditText field(String hint) {
        EditText view = new EditText(activity);
        view.setHint(hint);
        view.setSingleLine(true);
        view.setTextColor(Home.TEXT);
        view.setHintTextColor(Home.MUTED);
        view.setTypeface(Typeface.DEFAULT);
        return view;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private HorizontalScrollView horizontal() {
        HorizontalScrollView row = new HorizontalScrollView(activity);
        row.setHorizontalScrollBarEnabled(false);
        row.setClipToPadding(false);
        row.setFocusable(false);
        row.setFocusableInTouchMode(false);
        return row;
    }

    private void addChip(LinearLayout row, TextView chip) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
        lp.rightMargin = dp(8);
        row.addView(chip, lp);
    }

    private GradientDrawable background(int color, int radius, boolean withRing) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (withRing) drawable.setStroke(dp(1), 0x22FFFFFF);
        return drawable;
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
}
