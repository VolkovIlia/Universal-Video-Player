package me.champdev.weblock;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/** Native AnantPlay video and catalog tiles: a 16:9 cover with the name on a dark fade at the bottom. */
final class ChannelCards {
    private ChannelCards() { }

    static String duration(long seconds) {
        if (seconds < 0) return "";
        long hours = seconds / 3600, minutes = (seconds % 3600) / 60, rest = seconds % 60;
        return hours > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest)
            : String.format(Locale.ROOT, "%d:%02d", minutes, rest);
    }

    static String firstLetter(String title) {
        for (int start = 0; title != null && start < title.length(); ) {
            int codePoint = title.codePointAt(start);
            int end = start + Character.charCount(codePoint);
            if (Character.isLetterOrDigit(codePoint) && (end == title.length() || title.charAt(end) != '\uFE0F')) {
                return title.substring(start, end).toUpperCase(Locale.ROOT);
            }
            start = end;
        }
        return "▸";
    }

    static String meta(ChannelData.Item item, boolean catalog) {
        StringBuilder out = new StringBuilder();
        if (catalog) out.append(App.t(R.string.channel_catalog_label));
        String time = catalog ? "" : duration(item.durationSeconds);
        if (!time.isEmpty()) {
            if (out.length() > 0) out.append(" · ");
            out.append(time);
        }
        for (int i = 0; i < item.tags.size() && i < 2; i++) {
            String tag = item.tags.get(i);
            if (tag == null || tag.isEmpty()) continue;
            if (out.length() > 0) out.append(" · ");
            out.append(tag);
        }
        return out.toString();
    }

    /** One wide tile. It takes focus, clicks, and loads its cover with the site's referer and cookies. */
    static final class Tile extends FrameLayout {
        final ImageView image;
        final TextView letter, title, sub;
        final int width, height;
        boolean catalog;
        ChannelData.Item item;

        Tile(Home host, int width, int height,
             java.util.function.Consumer<ChannelData.Item> open, java.util.function.Consumer<String> focus) {
            super(host);
            this.width = width;
            this.height = height;
            setLayoutParams(new AbsListView.LayoutParams(width, height));
            setBackground(host.rounded(Home.CARD, host.dp(14)));
            setClipToOutline(true);
            setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), host.dp(14));
                }
            });
            image = new ImageView(host);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(image, new FrameLayout.LayoutParams(-1, -1));
            letter = host.text("", host.sp(26, 22), 0x55FFFFFF, true);
            letter.setGravity(Gravity.CENTER);
            addView(letter, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout info = new LinearLayout(host);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0xD9000000}));
            info.setPadding(host.dp(10), host.dp(22), host.dp(10), host.dp(8));
            title = host.text("", host.sp(13, 12), 0xFFFFFFFF, true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(title);
            sub = host.text("", host.sp(11, 10), 0xCCFFFFFF, false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setPadding(0, host.dp(2), 0, 0);
            info.addView(sub);
            addView(info, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            host.focusable(this, host.dp(14));
            setOnClickListener(v -> {
                if (item != null) open.accept(item);
            });
            View.OnFocusChangeListener ring = getOnFocusChangeListener();
            setOnFocusChangeListener((view, has) -> {
                if (ring != null) ring.onFocusChange(view, has);
                if (has && item != null) focus.accept(String.valueOf(getTag()));
            });
        }

        void bind(ChannelData.Item value, boolean isCatalog) {
            item = value;
            catalog = isCatalog;
            if (value == null) {
                setVisibility(INVISIBLE);
                setFocusable(false);
                setClickable(false);
                setTag(null);
                image.setTag(null);
                image.setImageDrawable(null);
                return;
            }
            setVisibility(VISIBLE);
            setTag((catalog ? "c" : "v") + value.pageUrl);
            setContentDescription(value.title);
            setFocusable(true);
            setClickable(true);
            title.setText(value.title);
            letter.setText(firstLetter(value.title));
            String line = meta(value, catalog);
            sub.setText(line);
            sub.setVisibility(line.isEmpty() ? GONE : VISIBLE);
            ChannelPosters.load(image, letter, value.posterUrl, width, value.referer);
        }
    }

    static String join(List<String> values, int limit) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < Math.min(values.size(), limit); index++) {
            if (index > 0) result.append(" · ");
            result.append(values.get(index));
        }
        return result.toString();
    }
}
