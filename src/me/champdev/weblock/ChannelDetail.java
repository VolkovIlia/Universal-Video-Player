package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A bounded snapshot of one video page, never a scan of the whole channel. */
final class ChannelDetail {
    static final int MAX_BYTES = 32 * 1024;
    enum Role { ACTOR, DIRECTOR, TAG, CATALOG }

    static final class Link {
        final Role role;
        final String label, url;
        Link(Role role, String label, String url) { this.role = role; this.label = label; this.url = url; }
    }

    static final class Related {
        final String title, pageUrl, posterUrl;
        Related(String title, String pageUrl, String posterUrl) {
            this.title = title; this.pageUrl = pageUrl; this.posterUrl = posterUrl;
        }
    }

    final String pageUrl, title, description;
    final boolean canSearch;
    final List<Link> links;
    final List<Related> related;
    final ChannelData.Operation relatedAction;
    final boolean relatedMore;
    final String relatedCursor;
    final long relatedProgress;

    private ChannelDetail(String page, String title, String description, boolean canSearch, List<Link> links,
                          List<Related> related, ChannelData.Operation action, boolean more, String cursor, long progress) {
        pageUrl = page; this.title = title; this.description = description; this.links = links;
        this.canSearch = canSearch;
        this.related = related; relatedAction = action; relatedMore = more || action != null;
        relatedCursor = cursor.isEmpty() ? null : cursor;
        relatedProgress = progress;
    }

    static ChannelDetail parse(String raw, String entry, String item) {
        if (raw == null || raw.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return null;
        try {
            JSONObject json = new JSONObject(raw);
            String page = trusted(json.optString("pageUrl"), entry);
            if (page == null || !page.equals(ChannelItems.key(item))) return null;
            if (ChannelAccess.barrier(json.optString("unavailable")) != null || !json.optString("error").isEmpty()) return null;
            if (json.optJSONArray("links") == null || json.optJSONArray("related") == null) return null;
            ChannelData.Operation action = ChannelData.operation(json.optJSONObject("relatedAction"), ChannelData.Kind.PAGINATION);
            if (action != null && action.url != null && trusted(action.url, entry) == null) action = null;
            return new ChannelDetail(page, label(json, "title", 300), label(json, "description", 4000),
                Boolean.TRUE.equals(json.opt("canSearch")), links(json.optJSONArray("links"), entry),
                related(json.optJSONArray("related"), entry, page),
                action, json.optBoolean("relatedMore"), label(json, "relatedCursor", 128),
                json.optLong("relatedProgress"));
        } catch (JSONException malformed) { return null; }
    }

    private static List<Link> links(JSONArray raw, String entry) {
        List<Link> links = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < raw.length() && links.size() < 60; i++) {
            JSONObject value = raw.optJSONObject(i);
            if (value == null) continue;
            Role role = null;
            for (Role candidate : Role.values()) if (candidate.name().equals(value.optString("role"))) role = candidate;
            String label = label(value, "label", 160);
            if (role == null || label.isEmpty()) continue;
            String url = value.isNull("url") ? null : trustedAction(value.optString("url"), entry);
            if (url == null && (role == Role.CATALOG || !value.isNull("url"))) continue;
            if (seen.add(role + "\n" + label + "\n" + url)) links.add(new Link(role, label, url));
        }
        return links;
    }

    private static List<Related> related(JSONArray raw, String entry, String page) {
        Map<String, Related> related = new LinkedHashMap<>();
        for (int i = 0; i < raw.length() && related.size() < 48; i++) {
            JSONObject value = raw.optJSONObject(i);
            if (value == null || !"VIDEO".equals(value.optString("itemType"))) continue;
            String url = trusted(value.optString("pageUrl"), entry);
            String title = label(value, "title", 300);
            if (url != null && !samePage(url, page) && !title.isEmpty()) {
                related.putIfAbsent(url, new Related(title, url, http(value.optString("posterUrl"))));
            }
        }
        return new ArrayList<>(related.values());
    }

    static String trusted(String url, String entry) {
        String key = http(url);
        return key != null && ChannelData.sameSite(key, entry) ? key : null;
    }

    /** The same page even when one address carries a filter query and the other names only its path. */
    private static boolean samePage(String left, String right) {
        if (left.equals(right)) return true;
        try {
            URI a = URI.create(left), b = URI.create(right);
            if (!java.util.Objects.equals(a.getScheme(), b.getScheme()) ||
                !java.util.Objects.equals(a.getRawAuthority(), b.getRawAuthority()) ||
                !java.util.Objects.equals(a.getRawPath(), b.getRawPath())) return false;
            String x = a.getRawQuery(), y = b.getRawQuery();
            return x == null || x.isEmpty() || y == null || y.isEmpty();
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    static String trustedAction(String url, String entry) {
        return trusted(url, entry) == null ? null : ChannelFeed.routeKey(url);
    }

    private static String http(String url) {
        if (url == null || !url.regionMatches(true, 0, "http://", 0, 7) &&
            !url.regionMatches(true, 0, "https://", 0, 8)) return null;
        return ChannelItems.key(url);
    }

    private static String label(JSONObject value, String key, int max) {
        Object raw = value.opt(key);
        String text = raw instanceof String ? ((String) raw).trim() : "";
        return text.length() <= max ? text : text.substring(0, max);
    }
}
