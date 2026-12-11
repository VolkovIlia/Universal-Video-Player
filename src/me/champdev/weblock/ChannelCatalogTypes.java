package me.champdev.weblock;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Confirmed destinations; guesses never teach the type of another URL. */
final class ChannelCatalogTypes {
    private static final String PREF = "channelItemTypes";
    private static final String VIDEO = "VIDEO ", CATALOG = "CATALOG ";

    private ChannelCatalogTypes() { }

    static String route(String raw) {
        return ChannelItems.key(raw);
    }

    static void remember(String url, ChannelData.ItemType type) {
        String key = route(url);
        if (key == null || type == ChannelData.ItemType.UNKNOWN) return;
        Set<String> all = new HashSet<>(App.prefs.getStringSet(PREF, Collections.emptySet()));
        if (all.size() >= 500) all.clear();
        all.remove((type == ChannelData.ItemType.VIDEO ? CATALOG : VIDEO) + key);
        all.add(type.name() + " " + key);
        App.prefs.edit().putStringSet(PREF, all).apply();
    }

    static void apply(List<ChannelData.Item> items) {
        Set<String> all = App.prefs.getStringSet(PREF, Collections.emptySet());
        if (all.isEmpty()) return;
        for (ChannelData.Item item : items) {
            if (item.itemType != ChannelData.ItemType.UNKNOWN) continue;
            String key = route(item.pageUrl);
            if (all.contains(CATALOG + key)) item.itemType = ChannelData.ItemType.CATALOG;
            else if (all.contains(VIDEO + key)) item.itemType = ChannelData.ItemType.VIDEO;
            if (item.itemType != ChannelData.ItemType.UNKNOWN) item.typeStrength = 1;
        }
    }
}
