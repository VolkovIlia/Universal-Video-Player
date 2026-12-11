package me.champdev.weblock;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class SiteVideoPanels implements SiteVideoReader.Listener {
    private enum Mode { CLOSED, INFO, RELATED }
    private final PlayerActivity player;
    private final SiteVideoContext context;
    private final List<ChannelDetail.Related> cards = new ArrayList<>();
    private final Set<String> seen = new HashSet<>();
    private Mode mode = Mode.CLOSED;
    private ChannelDetail detail;
    private SiteVideoReader reader;
    private View message;
    private boolean more, failed, showingShelf;

    SiteVideoPanels(PlayerActivity player, SiteVideoContext context) {
        this.player = player; this.context = context;
        detail = context.detail;
        if (detail != null) {
            add(detail.related);
            more = detail.relatedMore;
        } else more = true;
    }

    void info() { open(Mode.INFO); }
    void related() { open(Mode.RELATED); }

    boolean showingInfo() { return mode == Mode.INFO; }

    private void open(Mode wanted) {
        if (mode == wanted) { player.closePanel(); return; }
        player.closePanel();
        mode = wanted;
        if (wanted == Mode.INFO) {
            if (detail == null) { status(R.string.player_site_loading); load(); }
            else showInfo();
        } else if (!cards.isEmpty()) showRelated();
        else if (more) { status(R.string.player_site_loading); load(); }
        else status(R.string.player_site_no_related);
    }

    void closed() {
        mode = Mode.CLOSED;
        failed = showingShelf = false;
        message = null;
        if (reader != null) reader.close();
        reader = null;
    }

    private void load() {
        if (mode == Mode.CLOSED || failed || reader != null && reader.loading()) return;
        if (reader != null) { reader.more(); return; }
        try {
            reader = new SiteVideoReader(player, context, this);
            reader.start();
        } catch (IOException failure) { error(); }
    }

    @Override public void received(ChannelDetail snapshot, boolean next) {
        if (mode == Mode.CLOSED) return;
        if (detail == null || !snapshot.description.isEmpty() || !snapshot.links.isEmpty()) detail = snapshot;
        int before = cards.size();
        add(snapshot.related);
        more = next;
        if (mode == Mode.INFO) showInfo();
        else if (cards.isEmpty()) {
            if (more) load();
            else status(R.string.player_site_no_related);
        } else if (!showingShelf) showRelated();
        else if (cards.size() > before) player.extendShelf();
        else if (more) player.controls.post(this::load);
    }

    private void add(List<ChannelDetail.Related> incoming) {
        for (ChannelDetail.Related card : incoming) if (seen.add(card.pageUrl)) cards.add(card);
    }

    private void showRelated() {
        showingShelf = true;
        player.shelf(App.t(R.string.player_site_related), cards::size, 2, i -> {
            ChannelDetail.Related item = cards.get(i);
            return new String[]{item.title, item.posterUrl};
        }, i -> {
            ChannelDetail.Related item = cards.get(i);
            choose(SiteVideoContext.Action.PLAY, item.title, item.pageUrl);
        }, -1, () -> { if (more) load(); });
    }

    private void showInfo() {
        LinearLayout panel = column();
        panel.addView(text(App.t(R.string.player_site_info), 16));
        ScrollView scroll = new ScrollView(player) {
            @Override protected void onMeasure(int width, int height) {
                int limit = Math.max(player.dp(90), player.getResources().getDisplayMetrics().heightPixels / 3);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        LinearLayout details = column();
        Button first = addMetadataActions(details);
        if (!detail.description.isEmpty()) details.addView(text(detail.description, 14));
        if (detail.description.isEmpty() && detail.links.isEmpty()) details.addView(text(App.t(R.string.player_site_no_info), 14));
        for (ChannelDetail.Link link : detail.links) {
            if (SiteVideoContext.metadataAction(detail, link) == null) details.addView(text(metadataLabel(link), 14));
        }
        scroll.addView(details);
        panel.addView(scroll);
        player.installBottomPanel(panel);
        if (first != null) {
            first.setFocusableInTouchMode(true);
            first.requestFocus();
        } else scroll.requestFocus();
    }

    private Button addMetadataActions(LinearLayout details) {
        Button first = null;
        for (ChannelDetail.Link link : detail.links) {
            SiteVideoContext.Action action = SiteVideoContext.metadataAction(detail, link);
            if (action == null) continue;
            int format = action == SiteVideoContext.Action.SEARCH ? R.string.player_site_search_for : R.string.player_site_browse_to;
            Button row = button(App.t(format, metadataLabel(link)), () -> choose(action, link.label, link.url));
            details.addView(row);
            if (first == null) first = row;
        }
        return first;
    }

    private static String metadataLabel(ChannelDetail.Link link) {
        int role;
        switch (link.role) {
            case ACTOR: role = R.string.player_site_actor; break;
            case DIRECTOR: role = R.string.player_site_director; break;
            case TAG: role = R.string.player_site_tag; break;
            default: return link.label;
        }
        return App.t(role) + ": " + link.label;
    }

    @Override public void error() {
        if (mode == Mode.CLOSED) return;
        failed = true;
        LinearLayout box = column();
        box.addView(text(App.t(R.string.player_site_failed), 14));
        LinearLayout buttons = new LinearLayout(player);
        buttons.addView(button(App.t(R.string.player_site_retry), this::retry));
        buttons.addView(button(App.t(R.string.player_site_open), this::openPage));
        box.addView(buttons);
        if (showingShelf && player.panel instanceof LinearLayout) {
            if (message != null) ((LinearLayout) player.panel).removeView(message);
            message = box;
            ((LinearLayout) player.panel).addView(box);
        } else player.installBottomPanel(box);
    }

    private void retry() {
        failed = false;
        if (reader != null) reader.close();
        reader = null;
        if (message != null && message.getParent() instanceof LinearLayout) {
            ((LinearLayout) message.getParent()).removeView(message);
        }
        message = null;
        if (!showingShelf) status(R.string.player_site_loading);
        load();
    }

    private void status(int message) {
        LinearLayout panel = column();
        panel.addView(text(App.t(message), 15));
        player.installBottomPanel(panel);
    }

    private void choose(SiteVideoContext.Action action, String label, String url) {
        player.setResult(PlayerActivity.RESULT_SITE_ACTION, context.result(action, label, url));
        if (player.player != null) player.player.stop();
        player.finish();
    }

    private void openPage() {
        player.startActivity(WebActivity.open(player, context.entry, context.entry, context.item));
        player.finish();
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(player);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(player.dp(16), player.dp(5), player.dp(16), player.dp(5));
        return column;
    }

    private TextView text(String value, int size) {
        TextView view = new TextView(player);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.WHITE);
        view.setPadding(player.dp(4), player.dp(3), player.dp(6), player.dp(3));
        return view;
    }

    private Button button(String label, Runnable action) {
        Button view = new Button(player);
        view.setText(label);
        view.setTextSize(15);
        view.setTextColor(Color.WHITE);
        view.setAllCaps(false);
        view.setMinHeight(player.dp(48));
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setPadding(player.dp(10), player.dp(5), player.dp(10), player.dp(5));
        StateListDrawable background = new StateListDrawable();
        GradientDrawable focused = Home.rounded(0x29FFFFFF, player.dp(8));
        focused.setStroke(player.dp(2), Color.WHITE);
        background.addState(new int[]{android.R.attr.state_focused}, focused);
        background.addState(new int[]{android.R.attr.state_pressed}, Home.rounded(0x40FFFFFF, player.dp(8)));
        background.addState(new int[0], Home.rounded(0x1FFFFFFF, player.dp(8)));
        view.setBackground(background);
        view.setFocusable(true);
        view.setFocusableInTouchMode(App.tv);
        view.setOnClickListener(v -> action.run());
        return view;
    }

}
