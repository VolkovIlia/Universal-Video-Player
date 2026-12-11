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

    static final class Cell extends LinearLayout {
        private final FrameLayout art;
        private final ImageView image;
        private final TextView letter, title, tags;
        private final int width;
        private ChannelData.Item item;

        Cell(Activity activity, int width, java.util.function.Consumer<ChannelData.Item> open,
             java.util.function.Consumer<String> focus) {
            super(activity);
            this.width = width;
            setOrientation(VERTICAL);
            setClipChildren(false);
            art = new FrameLayout(activity);
            art.setClipToOutline(true);
            image = new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.addView(image, new FrameLayout.LayoutParams(-1, -1));
            letter = text(activity, "", App.tv ? 30 : 24, 0x55FFFFFF, true);
            letter.setGravity(Gravity.CENTER);
            art.addView(letter, new FrameLayout.LayoutParams(-1, -1));
            addView(art, new LinearLayout.LayoutParams(-1, width * 9 / 16));
            title = text(activity, "", App.tv ? 14 : 12, Home.TEXT, false);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(dp(activity, 3), dp(activity, 6), dp(activity, 3), 0);
            addView(title);
            tags = text(activity, "", App.tv ? 12 : 10, Home.MUTED, false);
            tags.setSingleLine(true);
            tags.setEllipsize(TextUtils.TruncateAt.END);
            tags.setPadding(dp(activity, 3), dp(activity, 2), dp(activity, 3), 0);
            addView(tags);
            focusable(activity, art);
            art.setOnClickListener(v -> { if (item != null) open.accept(item); });
            art.setOnFocusChangeListener((v, on) -> { if (on && item != null) focus.accept(item.pageUrl); });
        }

        void bind(ChannelData.Item value) {
            item = value;
            setVisibility(value == null ? INVISIBLE : VISIBLE);
            art.setFocusable(value != null);
            art.setClickable(value != null);
            art.setTag(value == null ? null : value.pageUrl);
            art.setContentDescription(value == null ? null : value.title);
            String name = value == null ? "" : value.title;
            title.setText(name);
            letter.setText(value == null ? "" : posterLetter(name));
            tags.setText(value == null ? "" : join(value.tags, 2));
            tags.setVisibility(value == null || value.tags.isEmpty() ? GONE : VISIBLE);
            ChannelPosters.load(image, letter, value == null ? null : value.posterUrl, width,
                value == null ? null : value.referer);
        }

        void focusSection(java.util.function.BooleanSupplier move) {
            art.setOnKeyListener((v, key, event) ->
                key == android.view.KeyEvent.KEYCODE_DPAD_LEFT &&
                event.getAction() == android.view.KeyEvent.ACTION_DOWN && move.getAsBoolean());
        }

        String key() { return item == null ? null : item.pageUrl; }
    }

    private static String posterLetter(String title) {
        for (int start = 0; start < title.length();) {
            int codePoint = title.codePointAt(start);
            int end = start + Character.charCount(codePoint);
            if (Character.isLetter(codePoint) && (end == title.length() || title.charAt(end) != '\uFE0F')) {
                return title.substring(start, end).toUpperCase(java.util.Locale.ROOT);
            }
            start = end;
        }
        return "▸";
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
