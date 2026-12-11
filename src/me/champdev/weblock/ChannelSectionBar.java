package me.champdev.weblock;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;

import java.util.function.Consumer;

/** Fixed section controls, independent of the scrolling adapter. */
final class ChannelSectionBar extends LinearLayout {
    private static final ChannelData.ItemType[] TYPES = {ChannelData.ItemType.VIDEO,
        ChannelData.ItemType.CATALOG, ChannelData.ItemType.UNKNOWN};
    private static final String[] LABELS = {"Видео", "Каталоги", "Другие ссылки"};
    private final RadioButton[] buttons = new RadioButton[TYPES.length];
    private RadioButton active;
    private View pressedTab;
    private int pressedKey;

    ChannelSectionBar(Activity activity, ChannelWidgets widgets, int pad, Consumer<ChannelData.ItemType> select) {
        super(activity);
        setPadding(pad, widgets.dp(8), pad, widgets.dp(6));
        for (int i = 0; i < TYPES.length; i++) {
            ChannelData.ItemType type = TYPES[i];
            RadioButton button = new RadioButton(activity);
            button.setId(View.generateViewId());
            button.setButtonDrawable(null);
            button.setGravity(Gravity.CENTER);
            button.setMinHeight(widgets.dp(44));
            button.setPadding(widgets.dp(4), 0, widgets.dp(4), 0);
            button.setTextSize(App.tv ? 16 : 13);
            button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            button.setText(LABELS[i]);
            button.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Home.BG, Home.TEXT}));
            button.setBackground(styles(widgets));
            button.setOnClickListener(v -> select.accept(type));
            button.setOnKeyListener(this::activate);
            button.setOnFocusChangeListener((view, focused) -> { if (!focused) cancelPress(view); });
            buttons[i] = button;
            LayoutParams params = new LayoutParams(0, -1, 1);
            if (i > 0) params.leftMargin = widgets.dp(6);
            addView(button, params);
        }
        for (int i = 1; i < buttons.length; i++) {
            buttons[i - 1].setNextFocusRightId(buttons[i].getId());
            buttons[i].setNextFocusLeftId(buttons[i - 1].getId());
        }
        show(null);
    }

    private boolean activate(View view, int key, KeyEvent event) {
        if (key != KeyEvent.KEYCODE_DPAD_CENTER && key != KeyEvent.KEYCODE_ENTER &&
            key != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            if (pressedTab != null) cancelPress(pressedTab);
            pressedTab = view;
            pressedKey = key;
            view.setPressed(true);
        }
        if (event.getAction() == KeyEvent.ACTION_UP && view == pressedTab && key == pressedKey) {
            cancelPress(view);
            if (!event.isCanceled()) view.performClick();
        }
        return true;
    }

    private void cancelPress(View view) {
        if (view != pressedTab) return;
        pressedTab = null;
        view.setPressed(false);
    }

    static ChannelData.ItemType first(ChannelResultStore.Session session) {
        for (ChannelData.ItemType type : TYPES) if (session.count(type) != 0) return type;
        return TYPES[0];
    }

    void show(ChannelData.ItemType type) {
        setVisibility(type == null ? GONE : VISIBLE);
        active = null;
        for (int i = 0; i < TYPES.length; i++) {
            boolean checked = TYPES[i] == type;
            buttons[i].setChecked(checked);
            if (checked) active = buttons[i];
        }
    }

    boolean focusActive() { return active != null && active.requestFocus(); }

    private static StateListDrawable styles(ChannelWidgets widgets) {
        int checked = android.R.attr.state_checked, focused = android.R.attr.state_focused;
        StateListDrawable styles = new StateListDrawable();
        GradientDrawable selectedFocus = widgets.background(Home.ACCENT, 10, false);
        selectedFocus.setStroke(widgets.dp(2), Home.TEXT);
        GradientDrawable plainFocus = widgets.background(Home.CARD_HI, 10, false);
        plainFocus.setStroke(widgets.dp(2), Home.ACCENT);
        styles.addState(new int[]{checked, focused}, selectedFocus);
        styles.addState(new int[]{checked}, widgets.background(Home.ACCENT, 10, false));
        styles.addState(new int[]{focused}, plainFocus);
        styles.addState(new int[0], widgets.background(Home.CARD, 10, true));
        return styles;
    }
}
