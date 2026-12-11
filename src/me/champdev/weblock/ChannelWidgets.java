package me.champdev.weblock;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

final class ChannelWidgets {
    private final Activity activity;

    ChannelWidgets(Activity activity) { this.activity = activity; }

    TextView action(String value, boolean primary) {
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

    View header(Runnable openMedia) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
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
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView home = action("Медиатека", false);
        home.setOnClickListener(v -> openMedia.run());
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(-2, dp(44));
        button.leftMargin = dp(12);
        row.addView(home, button);
        return row;
    }

    View recentCard(java.util.List<String> recents, java.util.function.Consumer<String> open) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(14), 0, 0);
        box.addView(ChannelCards.sectionLabel(activity, "Недавние каналы"));
        HorizontalScrollView row = horizontal();
        LinearLayout values = new LinearLayout(activity);
        for (String url : recents) {
            TextView chip = action(url.replaceFirst("^https?://", "").replaceAll("/$", ""), false);
            chip.setOnClickListener(v -> open.accept(url));
            addChip(values, chip);
        }
        row.addView(values);
        box.addView(row);
        return box;
    }

    View loadingCard(TextView label) {
        LinearLayout card = new LinearLayout(activity);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(background(Home.CARD, 12, false));
        card.addView(new ProgressBar(activity), new LinearLayout.LayoutParams(dp(28), dp(28)));
        label.setPadding(dp(12), 0, 0, 0);
        card.addView(label);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(14);
        card.setLayoutParams(params);
        return card;
    }

    View errorCard(String message, Runnable retry, Runnable openSite) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(background(0xFF2A1720, 12, false));
        card.addView(text(message, 15, Home.TEXT, false));
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(0, dp(12), 0, 0);
        TextView again = action("Повторить", false);
        again.setOnClickListener(v -> retry.run());
        row.addView(again);
        TextView site = action("Открыть сайт", false);
        site.setOnClickListener(v -> openSite.run());
        LinearLayout.LayoutParams link = new LinearLayout.LayoutParams(-2, -2);
        link.leftMargin = dp(8);
        row.addView(site, link);
        card.addView(row);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(14);
        card.setLayoutParams(params);
        return card;
    }

    EditText addressField() {
        EditText address = field("Адрес сайта");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setTextSize(App.tv ? 18 : 16);
        address.setPadding(dp(12), dp(10), dp(12), dp(10));
        address.setBackground(background(0xFF24202D, 10, false));
        return address;
    }

    EditText field(String hint) {
        EditText view = new EditText(activity);
        view.setHint(hint);
        view.setSingleLine(true);
        view.setTextColor(Home.TEXT);
        view.setHintTextColor(Home.MUTED);
        view.setTypeface(Typeface.DEFAULT);
        return view;
    }

    TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    HorizontalScrollView horizontal() {
        HorizontalScrollView row = new HorizontalScrollView(activity);
        row.setHorizontalScrollBarEnabled(false);
        row.setClipToPadding(false);
        row.setFocusable(false);
        row.setFocusableInTouchMode(false);
        return row;
    }

    void addChip(LinearLayout row, TextView chip) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
        lp.rightMargin = dp(8);
        row.addView(chip, lp);
    }

    GradientDrawable background(int color, int radius, boolean withRing) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (withRing) drawable.setStroke(dp(1), 0x22FFFFFF);
        return drawable;
    }

    int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
}
