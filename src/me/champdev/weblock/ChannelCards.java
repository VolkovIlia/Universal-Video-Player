package me.champdev.weblock;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Poster card for one channel item; isolated from the grid so ChannelScreen stays small. */
final class ChannelCards {
    private ChannelCards() { }

    static View create(Activity activity, ChannelData.Item item, int width, String referer,
                       Runnable onOpen) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        FrameLayout art = new FrameLayout(activity);
        art.setBackground(background(activity, 0xFF24202D, 10, false));
        art.setClipToOutline(true);
        art.setTag(item.pageUrl);
        ImageView image = new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(image, new FrameLayout.LayoutParams(-1, -1));
        TextView letter = text(activity, item.title.isEmpty() ? "?" : item.title.substring(0, 1).toUpperCase(),
            App.tv ? 30 : 24, 0x55FFFFFF, true);
        letter.setGravity(Gravity.CENTER);
        art.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        ChannelPosters.load(image, letter, item.posterUrl, width, referer);
        card.addView(art, new LinearLayout.LayoutParams(-1, width * 9 / 16));
        TextView title = text(activity, item.title, App.tv ? 14 : 12, Home.TEXT, false);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(activity, 3), dp(activity, 6), dp(activity, 3), 0);
        card.addView(title);
        if (!item.tags.isEmpty()) {
            TextView tags = text(activity, join(item.tags, 2), App.tv ? 12 : 10, Home.MUTED, false);
            tags.setSingleLine(true);
            tags.setEllipsize(TextUtils.TruncateAt.END);
            tags.setPadding(dp(activity, 3), dp(activity, 2), dp(activity, 3), 0);
            card.addView(tags);
        }
        focusable(activity, art);
        art.setContentDescription(item.title);
        art.setOnClickListener(v -> onOpen.run());
        return card;
    }

    static View sectionLabel(Activity activity, String value) {
        TextView view = text(activity, value, App.tv ? 14 : 12, Home.MUTED, true);
        view.setPadding(0, dp(activity, 12), 0, dp(activity, 6));
        return view;
    }

    private static TextView text(Activity activity, String value, float size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private static void focusable(Activity activity, View view) {
        StateListDrawable ring = new StateListDrawable();
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(0x00000000);
        focused.setCornerRadius(dp(activity, 10));
        focused.setStroke(dp(activity, 3), Home.ACCENT);
        ring.addState(new int[]{android.R.attr.state_focused}, focused);
        ring.addState(new int[0], new GradientDrawable());
        view.setBackground(background(activity, Home.CARD, 10, false));
        view.setForeground(ring);
        view.setFocusable(true);
        view.setClickable(true);
    }

    private static GradientDrawable background(Activity activity, int color, int radius, boolean ring) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(activity, radius));
        if (ring) drawable.setStroke(dp(activity, 1), 0x22FFFFFF);
        return drawable;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static String join(List<String> values, int limit) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < Math.min(values.size(), limit); index++) {
            if (index > 0) result.append(" · ");
            result.append(values.get(index));
        }
        return result.toString();
    }
}
