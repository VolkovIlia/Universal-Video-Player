package me.champdev.weblock;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Footer for the endless channel list: progress, retry, end marker, or a quiet scroll hint. */
final class ChannelPager {
    private ChannelPager() { }

    static View footer(Activity activity, boolean loading, boolean failed, String message,
                       boolean ended, boolean hasMore, int count, Runnable retry) {
        if (loading) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 8), dp(activity, 20), dp(activity, 8), dp(activity, 20));
            ProgressBar bar = new ProgressBar(activity);
            row.addView(bar, new LinearLayout.LayoutParams(dp(activity, 28), dp(activity, 28)));
            TextView label = text(activity, "Загружаю следующую страницу…", 14);
            label.setPadding(dp(activity, 12), 0, 0, 0);
            row.addView(label);
            return row;
        }
        if (failed && message != null) {
            LinearLayout box = new LinearLayout(activity);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(activity, 8), dp(activity, 20), dp(activity, 8), dp(activity, 20));
            box.addView(text(activity, message, 14));
            TextView again = text(activity, "Повторить загрузку", 13);
            again.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            again.setTextColor(Home.TEXT);
            again.setGravity(Gravity.CENTER);
            again.setPadding(dp(activity, 14), dp(activity, 9), dp(activity, 14), dp(activity, 9));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Home.CARD);
            bg.setCornerRadius(dp(activity, 10));
            again.setBackground(bg);
            again.setFocusable(true);
            again.setClickable(true);
            again.setOnClickListener(v -> retry.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(activity, 44));
            lp.topMargin = dp(activity, 8);
            box.addView(again, lp);
            return box;
        }
        if (ended && count > 0) {
            TextView end = text(activity, "Конец ленты", 13);
            end.setGravity(Gravity.CENTER);
            end.setPadding(0, dp(activity, 22), 0, dp(activity, 12));
            return end;
        }
        if (hasMore) return more(activity, retry);
        return new View(activity);
    }

    private static View more(Activity activity, Runnable retry) {
        TextView more = text(activity, "Загрузить ещё", 13);
        more.setGravity(Gravity.CENTER);
        more.setPadding(0, dp(activity, 18), 0, dp(activity, 10));
        more.setFocusable(true);
        more.setClickable(true);
        more.setOnFocusChangeListener((v, focused) -> {
            more.setTextColor(focused ? Home.TEXT : Home.MUTED);
            if (focused) retry.run();
        });
        more.setOnClickListener(v -> retry.run());
        return more;
    }

    static void prefetch(android.widget.ScrollView scroller, boolean allowed, Runnable load) {
        if (!allowed || scroller.getHeight() <= 0) return;
        View child = scroller.getChildAt(0);
        if (child == null) return;
        int remaining = child.getBottom() - scroller.getScrollY() - scroller.getHeight();
        if (remaining < scroller.getHeight() * 2) load.run();
    }

    private static TextView text(Activity activity, String value, float size) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Home.MUTED);
        return view;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
