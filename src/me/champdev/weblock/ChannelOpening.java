package me.champdev.weblock;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Full-screen busy layer with the app's own spinner, over the channel that stays alive underneath. */
final class ChannelOpening {
    private ChannelOpening() { }

    static View create(Activity activity, String message) {
        FrameLayout layer = new FrameLayout(activity);
        layer.setBackgroundColor(0xE60D0C12);
        layer.setFocusable(true);
        layer.setFocusableInTouchMode(true);
        layer.setClickable(true);
        layer.setOnClickListener(v -> { });
        LinearLayout card = new LinearLayout(activity);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 18));
        card.setBackground(Home.rounded(Home.CARD, dp(activity, 14)));
        Home.Spinner spinner = new Home.Spinner(activity);
        card.addView(spinner, new LinearLayout.LayoutParams(dp(activity, 30), dp(activity, 30)));
        TextView label = new TextView(activity);
        label.setText(message);
        label.setTextSize(16);
        label.setTextColor(Home.TEXT);
        label.setPadding(dp(activity, 14), 0, 0, 0);
        card.addView(label);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        layer.addView(card, lp);
        return layer;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
