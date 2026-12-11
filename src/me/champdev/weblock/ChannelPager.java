package me.champdev.weblock;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Footer for the endless channel list: progress, retry, end marker, or a quiet scroll hint. */
final class ChannelPager {
    private ChannelPager() { }

    static View footer(Activity activity, ChannelWidgets widgets, boolean loading, String status, boolean failed,
                       String message, boolean ended, boolean hasMore, int count, ChannelData.ItemType section,
                       Runnable load) {
        if (loading) return progress(activity, widgets, status);
        if (failed && message != null) return action(activity, widgets, message, "Повторить загрузку", load);
        if (hasMore && (count == 0 || section != ChannelData.ItemType.VIDEO)) {
            return action(activity, widgets, count == 0 ? "Пока нет карточек в этом разделе" : null,
                "Загрузить ещё", load);
        }
        if (!ended && !hasMore) return new View(activity);
        String label = hasMore ? "Прокрутите для загрузки" :
            count == 0 ? empty(section) : "Конец ленты · Собрано: " + count;
        TextView text = widgets.text(label, 13, Home.MUTED, false);
        text.setGravity(Gravity.CENTER);
        text.setPadding(0, widgets.dp(22), 0, widgets.dp(12));
        return text;
    }

    private static String empty(ChannelData.ItemType section) {
        switch (section) {
            case CATALOG: return "Каталоги не найдены";
            case UNKNOWN: return "Других ссылок нет";
            default: return "Видео не найдены";
        }
    }

    private static View progress(Activity activity, ChannelWidgets widgets, String status) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(widgets.dp(8), widgets.dp(20), widgets.dp(8), widgets.dp(20));
        ProgressBar bar = new ProgressBar(activity);
        row.addView(bar, new LinearLayout.LayoutParams(widgets.dp(28), widgets.dp(28)));
        TextView label = widgets.text(status == null ? "Загружаю следующую страницу…" : status, 14, Home.MUTED, false);
        label.setPadding(widgets.dp(12), 0, 0, 0);
        row.addView(label);
        return row;
    }

    private static View action(Activity activity, ChannelWidgets widgets, String message, String label, Runnable run) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(widgets.dp(8), widgets.dp(12), widgets.dp(8), widgets.dp(12));
        if (message != null) box.addView(widgets.text(message, 14, Home.MUTED, false));
        TextView button = widgets.action(label, false);
        button.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, widgets.dp(44));
        if (message != null) params.topMargin = widgets.dp(8);
        box.addView(button, params);
        return box;
    }
}
