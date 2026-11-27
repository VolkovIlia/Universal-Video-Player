package me.champdev.weblock;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ScrollView;

/** D-pad focus recovery and keyboard helpers for the channel screen. */
final class ChannelFocus {
    private ChannelFocus() { }

    /** Returns true when focus is still pending and must be retried later. */
    static boolean ensure(View scroller, View content, View initial, View fallback, boolean force) {
        View focused = scroller.findFocus();
        if (!force && focused != null && inside(content, focused)) return false;
        View target = initial != null ? initial : findFocusable(content);
        if (target == null) target = fallback;
        return !target.requestFocus();
    }

    static void focusAddress(Activity activity, ScrollView scroller, EditText address) {
        scroller.post(() -> {
            scroller.scrollTo(0, 0);
            address.requestFocus();
            address.postDelayed(() -> {
                InputMethodManager input = (InputMethodManager) activity.getSystemService(
                    android.content.Context.INPUT_METHOD_SERVICE);
                if (input != null) input.showSoftInput(address, 0);
            }, 150);
        });
    }

    static void hideKeyboard(Activity activity, View view) {
        InputMethodManager input = (InputMethodManager) activity.getSystemService(
            android.content.Context.INPUT_METHOD_SERVICE);
        if (input != null) input.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    static boolean inside(View parent, View child) {
        for (View view = child; view != null; ) {
            if (view == parent) return true;
            if (!(view.getParent() instanceof View)) return false;
            view = (View) view.getParent();
        }
        return false;
    }

    static View findFocusable(View root) {
        if (root.isFocusable() && root.getVisibility() == View.VISIBLE) return root;
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int index = 0; index < group.getChildCount(); index++) {
            View found = findFocusable(group.getChildAt(index));
            if (found != null) return found;
        }
        return null;
    }

    static View findByTag(View root, String key) {
        if (key != null && key.equals(root.getTag())) return root;
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int index = 0; index < group.getChildCount(); index++) {
            View found = findByTag(group.getChildAt(index), key);
            if (found != null) return found;
        }
        return null;
    }
}
