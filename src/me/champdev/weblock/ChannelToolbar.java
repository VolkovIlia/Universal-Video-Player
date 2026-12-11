package me.champdev.weblock;

import android.app.Activity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

final class ChannelToolbar {
    private final Activity activity;
    private final ChannelWidgets widgets;
    private final ChannelScreen.Actions actions;
    String label = "", activeId;

    ChannelToolbar(Activity activity, ChannelWidgets widgets, ChannelScreen.Actions actions) {
        this.activity = activity;
        this.widgets = widgets;
        this.actions = actions;
    }

    View view(ChannelData.Structure structure) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, widgets.dp(16), 0, widgets.dp(8));
        if (structure != null && structure.search != null) box.addView(search());
        else if (!label.isEmpty()) box.addView(widgets.text(label, 16, Home.TEXT, true));
        if (structure != null) {
            add(box, "Категории", structure.categories, "");
            add(box, "Теги", structure.tags, "#");
            add(box, "Фильтры", structure.filters, "");
        }
        if (activeId != null || !label.isEmpty()) {
            TextView clear = widgets.action("Сбросить условия", false);
            clear.setOnClickListener(v -> actions.clearOperations());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = widgets.dp(8);
            box.addView(clear, lp);
        }
        return box;
    }

    private View search() {
        TextView open = widgets.action(label.isEmpty() ? "Поиск по сайту" : label, true);
        open.setOnClickListener(v -> showSearch());
        return open;
    }

    private void showSearch() {
        // Keep the text editor outside recycled ListView headers, whose first focusable
        // child (the address field) can take focus during keyboard layout.
        EditText query = widgets.field("Поиск по сайту");
        query.setText(label);
        query.setSelectAllOnFocus(true);
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(activity)
            .setTitle("Поиск по сайту")
            .setView(WebActivity.box(activity, query))
            .setPositiveButton("Найти", (window, button) -> actions.search(query.getText().toString()))
            .setNegativeButton(android.R.string.cancel, null)
            .create();
        query.setOnEditorActionListener((view, action, event) -> {
            dialog.dismiss();
            actions.search(query.getText().toString());
            return true;
        });
        dialog.setOnShowListener(window -> ChannelFocus.focusAddress(activity, query));
        dialog.show();
    }

    private void add(LinearLayout box, String title, List<ChannelData.Operation> values, String prefix) {
        if (values.isEmpty()) return;
        box.addView(ChannelCards.sectionLabel(activity, title));
        HorizontalScrollView row = widgets.horizontal();
        LinearLayout chips = new LinearLayout(activity);
        for (ChannelData.Operation operation : values) {
            TextView chip = widgets.action(prefix + operation.label, operation.id.equals(activeId));
            chip.setOnClickListener(v -> actions.operation(operation));
            widgets.addChip(chips, chip);
        }
        row.addView(chips);
        box.addView(row);
    }
}
