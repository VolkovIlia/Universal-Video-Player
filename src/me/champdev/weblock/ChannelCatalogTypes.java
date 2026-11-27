package me.champdev.weblock;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Remembers card routes that turned out to be catalogues, so the next visit can label them before opening. */
final class ChannelCatalogTypes {
    private static final String PREF = "catalogRoutes";

    private ChannelCatalogTypes() { }

    /** origin + first two path segments; ids are folded so one catalogue teaches its whole route. */
    static String route(String raw) {
        String normalized = SiteAddress.normalize(raw);
        if (normalized == null) return null;
        try {
            URI uri = new URI(normalized);
            String[] parts = uri.getPath() == null ? new String[0] : uri.getPath().split("/");
            String first = "", second = "";
            for (String part : parts) {
                if (part.isEmpty()) continue;
                if (first.isEmpty()) first = fold(part);
                else if (second.isEmpty()) second = fold(part);
                else break;
            }
            if (first.isEmpty()) return null;
            String origin = uri.getScheme() + "://" + uri.getRawAuthority().toLowerCase(Locale.ROOT);
            return origin + "|" + first + (second.isEmpty() ? "" : "|" + second);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String fold(String part) {
        String value = part.toLowerCase(Locale.ROOT);
        return value.matches("\\d+|[0-9a-f-]{12,}") ? "*" : value;
    }

    static boolean known(String url) {
        String route = route(url);
        return route != null && App.prefs.getStringSet(PREF, java.util.Collections.emptySet()).contains(route);
    }

    static void remember(String url) {
        String route = route(url);
        if (route == null) return;
        Set<String> all = new HashSet<>(App.prefs.getStringSet(PREF, java.util.Collections.emptySet()));
        if (all.size() >= 500) all.clear();
        if (all.add(route)) App.prefs.edit().putStringSet(PREF, all).apply();
    }

    static void apply(List<ChannelData.Item> items) {
        Set<String> all = App.prefs.getStringSet(PREF, java.util.Collections.emptySet());
        if (all.isEmpty()) return;
        for (ChannelData.Item item : items) {
            String route = route(item.pageUrl);
            if (route != null && all.contains(route)) item.catalog = true;
        }
    }
}
