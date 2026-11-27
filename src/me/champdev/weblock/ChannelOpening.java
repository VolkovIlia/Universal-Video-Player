package me.champdev.weblock;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Full-screen busy layer that keeps the channel grid alive underneath (no image reload on return). */
final class ChannelOpening {
    private ChannelOpening() { }

    static View create(Activity activity, String message) {
        FrameLayout layer = new FrameLayout(activity);
        layer.setBackgroundColor(0xF20D0C12);
        layer.setFocusable(true);
        layer.setFocusableInTouchMode(true);
        layer.setClickable(true);
        layer.setOnClickListener(v -> { });
        LinearLayout card = new LinearLayout(activity);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 18));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Home.CARD);
        background.setCornerRadius(dp(activity, 14));
        card.setBackground(background);
        ProgressBar bar = new ProgressBar(activity);
        card.addView(bar, new LinearLayout.LayoutParams(dp(activity, 30), dp(activity, 30)));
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
