package me.champdev.weblock;

import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Insertion order is independent of later, higher-quality observations of the same URL. */
final class ChannelItems {
    private static final String[] FIELDS = {"title", "posterUrl", "description", "durationSeconds"};
    final List<ChannelData.Item> ordered = new ArrayList<>();
    private final Map<String, ChannelData.Item> byUrl = new HashMap<>();

    void clear() {
        ordered.clear();
        byUrl.clear();
    }

    /** 0: unchanged, 1: inserted, 2: enriched. */
    int add(ChannelData.Item item) {
        ChannelData.Item existing = byUrl.putIfAbsent(item.pageUrl, item);
        if (existing == null) {
            ordered.add(item);
            return 1;
        }
        return merge(existing, item) ? 2 : 0;
    }

    static String key(String url) {
        String normalized = SiteAddress.normalize(url);
        if (normalized == null || !normalized.endsWith("/")) return normalized;
        String path = URI.create(normalized).getRawPath();
        return path.length() > 1 ? normalized.substring(0, normalized.length() - 1) : normalized;
    }

    static int ranks(JSONObject fields) {
        int result = 0;
        if (fields != null) for (int i = 0; i < FIELDS.length; i++) {
            result |= rank(fields.optString(FIELDS[i])) << (i * 4);
        }
        return result;
    }

    private static int rank(String source) {
        switch (source) {
            case "JSON_LD": return 5;
            case "MICRODATA": return 4;
            case "OPEN_GRAPH": case "MEDIA": return 3;
            case "ARIA": case "STRUCTURAL": return 2;
            case "TEXT": return 1;
            default: return 0;
        }
    }

    private static boolean prefer(ChannelData.Item old, ChannelData.Item item, int field, boolean missing) {
        int shift = field * 4;
        int mask = 15 << shift;
        if (!missing && (item.fieldRanks & mask) <= (old.fieldRanks & mask)) return false;
        old.fieldRanks = (old.fieldRanks & ~mask) | (item.fieldRanks & mask);
        return true;
    }

    static boolean merge(ChannelData.Item old, ChannelData.Item item) {
        boolean changed = false;
        if (prefer(old, item, 0, old.title.isEmpty())) {
            changed |= !old.title.equals(item.title);
            old.title = item.title;
        }
        if (item.posterUrl != null && prefer(old, item, 1, old.posterUrl == null)) {
            changed |= !item.posterUrl.equals(old.posterUrl);
            old.posterUrl = item.posterUrl;
        }
        if (item.description != null && prefer(old, item, 2, old.description == null)) {
            changed |= !item.description.equals(old.description);
            old.description = item.description;
        }
        if (item.durationSeconds >= 0 && prefer(old, item, 3, old.durationSeconds < 0)) {
            changed |= old.durationSeconds != item.durationSeconds;
            old.durationSeconds = item.durationSeconds;
        }
        if (item.typeStrength > old.typeStrength ||
            (item.typeStrength == old.typeStrength && old.itemType != item.itemType)) {
            ChannelData.ItemType type = item.typeStrength == old.typeStrength
                ? ChannelData.ItemType.UNKNOWN : item.itemType;
            changed |= type != old.itemType;
            old.itemType = type;
            old.typeStrength = item.typeStrength;
        }
        for (String tag : item.tags) {
            if (old.tags.size() == 30) break;
            if (!old.tags.contains(tag)) { old.tags.add(tag); changed = true; }
        }
        return changed;
    }
}
