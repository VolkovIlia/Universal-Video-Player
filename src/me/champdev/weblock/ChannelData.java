package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Strict projection of discovery.js and discovery-structure.js into the app's channel model. */
final class ChannelData {
    static final int MAX_PAYLOAD_BYTES = 2 * 1024 * 1024;
    private static final int MAX_CANDIDATES = 16;
    private static final int MAX_OPERATIONS = 300;

    enum Kind { CATEGORY, TAG, FILTER, SORT, SEARCH, PAGINATION }
    enum ItemType {
        VIDEO, CATALOG, UNKNOWN;

        static ItemType read(String value) {
            ItemType parsed = enumValue(ItemType.class, value);
            return parsed == null ? UNKNOWN : parsed;
        }
    }
    enum Interaction { CLICK, TYPE_AND_SUBMIT, SELECT, TOGGLE, SCROLL }

    static final class Result<T> {
        final T value;
        final String error;

        private Result(T value, String error) {
            this.value = value;
            this.error = error;
        }

        boolean ok() { return error == null; }
    }

    static final class Candidate {
        final String id, name, href, selector;

        Candidate(String id, String name, String href, String selector) {
            this.id = id;
            this.name = name;
            this.href = href;
            this.selector = selector;
        }
    }

    static final class Locator {
        final List<Candidate> candidates;

        Locator(List<Candidate> candidates) { this.candidates = candidates; }
    }

    static final class Operation {
        final String id, url, label, value;
        final Kind kind;
        final Locator locator, opener;
        final Interaction interaction;
        final long timeoutMs;
        final String group, control, option;
        final boolean active;

        Operation(String id, Kind kind, Locator locator, String url, Interaction interaction,
                  long timeoutMs, String label, Locator opener, String value) {
            this(id, kind, locator, url, interaction, timeoutMs, label, opener, value, null, null, null, false);
        }

        Operation(String id, Kind kind, Locator locator, String url, Interaction interaction,
                  long timeoutMs, String label, Locator opener, String value,
                  String group, String control, String option, boolean active) {
            this.id = id;
            this.kind = kind;
            this.locator = locator;
            this.url = url;
            this.interaction = interaction;
            this.timeoutMs = timeoutMs;
            this.label = label;
            this.opener = opener;
            this.value = value;
            this.group = group;
            this.control = control;
            this.option = option;
            this.active = active;
        }
    }

    static final class Item {
        final String localId, id, pageUrl, referer;
        String title, posterUrl, description;
        long durationSeconds;
        final List<String> tags;
        ItemType itemType;
        int fieldRanks, typeStrength;

        Item(String localId, String id, String title, String pageUrl, String posterUrl,
             long durationSeconds, List<String> tags, ItemType itemType, String referer) {
            this.localId = localId;
            this.id = id;
            this.title = title;
            this.pageUrl = pageUrl;
            this.posterUrl = posterUrl;
            this.durationSeconds = durationSeconds;
            this.tags = tags;
            this.itemType = itemType;
            this.referer = referer;
        }
    }

    static final class Scan {
        final String documentUrl;
        final List<Item> items;
        final ItemType documentType;
        final String unavailable, nextCursor;
        final List<String> errors;
        final boolean preview, waiting;
        final long progress;

        Scan(String documentUrl, List<Item> items) {
            this(documentUrl, items, ItemType.UNKNOWN, null, null, java.util.Collections.emptyList());
        }

        Scan(String documentUrl, List<Item> items, ItemType documentType, String unavailable,
             String nextCursor, List<String> errors) {
            this(documentUrl, items, documentType, unavailable, nextCursor, errors, false);
        }

        Scan(String documentUrl, List<Item> items, ItemType documentType, String unavailable,
             String nextCursor, List<String> errors, boolean preview) {
            this(documentUrl, items, documentType, unavailable, nextCursor, errors, preview, false, 0);
        }

        Scan(String documentUrl, List<Item> items, ItemType documentType, String unavailable,
             String nextCursor, List<String> errors, boolean preview, boolean waiting, long progress) {
            this.documentUrl = documentUrl;
            this.items = items;
            this.documentType = documentType;
            this.unavailable = unavailable;
            this.nextCursor = nextCursor;
            this.errors = errors;
            this.preview = preview;
            this.waiting = waiting;
            this.progress = progress;
        }
    }

    static final class Structure {
        final String documentUrl;
        final List<Operation> categories, tags, filters;
        final Operation search, pagination;

        Structure(String documentUrl, List<Operation> categories, List<Operation> tags,
                  List<Operation> filters, Operation search, Operation pagination) {
            this.documentUrl = documentUrl;
            this.categories = categories;
            this.tags = tags;
            this.filters = filters;
            this.search = search;
            this.pagination = pagination;
        }
    }

    private ChannelData() { }

    static Result<Scan> parseScan(String raw) {
        Result<JSONObject> decoded = decode(raw);
        if (!decoded.ok()) return fail(decoded.error);
        JSONObject json = decoded.value;
        String rawUrl = text(json, "url");
        String url = httpUrl(rawUrl) == null ? null : ChannelFeed.routeKey(rawUrl);
        if (url == null) return fail("document url is missing");
        String unavailable = ChannelAccess.barrier(text(json, "unavailable"));
        if (unavailable != null) {
            return ok(new Scan(url, new ArrayList<>(), ItemType.UNKNOWN, unavailable, null,
                java.util.Collections.emptyList()));
        }
        JSONArray array = json.optJSONArray("items");
        if (array == null) return fail("items array is missing");
        List<String> errors = strings(json.optJSONArray("errors"), 10, 200);
        ChannelItems items = new ChannelItems();
        Set<String> ids = new HashSet<>();
        String current = ChannelItems.key(url);
        for (int index = 0; index < array.length(); index++) {
            JSONObject value = array.optJSONObject(index);
            if (value == null) continue;
            Item item = item(value, url, current, ids);
            if (item != null) items.add(item);
        }
        String cursor = trimmed(text(json, "nextCursor"), 128);
        return ok(new Scan(url, items.ordered, ItemType.read(text(json, "documentType")),
            null, cursor, errors, false, json.optBoolean("waiting"), json.optLong("progress")));
    }

    static boolean sameSite(String pageUrl, String documentUrl) {
        String left = host(pageUrl);
        String right = host(documentUrl);
        if (left == null || right == null) return false;
        if (left.equals(right)) return true;
        if (left.indexOf('.') < 0 || right.indexOf('.') < 0) return false;
        return left.endsWith('.' + right) || right.endsWith('.' + left);
    }

    private static String host(String value) {
        try {
            String host = new URI(value).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        } catch (Exception ignored) {
            return null;
        }
    }

    static Result<Structure> parseStructure(String raw) {
        Result<JSONObject> decoded = decode(raw);
        if (!decoded.ok()) return fail(decoded.error);
        JSONObject json = decoded.value;
        String rawUrl = text(json, "url");
        String url = httpUrl(rawUrl) == null ? null : ChannelFeed.routeKey(rawUrl);
        if (url == null) return fail("document url is missing");
        List<Operation> categories = operations(json.optJSONArray("categories"), Kind.CATEGORY);
        if (categories == null) return fail("a category operation is malformed");
        List<Operation> tags = operations(json.optJSONArray("tags"), Kind.TAG);
        if (tags == null) return fail("a tag operation is malformed");
        List<Operation> filters = filteredOperations(json.optJSONArray("filters"));
        if (filters == null) return fail("a filter operation is malformed");
        JSONObject search = json.optJSONObject("search");
        Operation searchOperation = operation(search, Kind.SEARCH);
        if (search != null && searchOperation == null) return fail("search operation is malformed");
        Locator opener = searchOperation == null ? null : locator(search.optJSONObject("opener"));
        if (opener != null) searchOperation = new Operation(searchOperation.id, searchOperation.kind,
            searchOperation.locator, searchOperation.url, searchOperation.interaction,
            searchOperation.timeoutMs, searchOperation.label, opener, searchOperation.value);
        JSONObject pagination = json.optJSONObject("pagination");
        Operation page = operation(pagination, Kind.PAGINATION);
        if (pagination != null && page == null) return fail("pagination operation is malformed");
        return ok(new Structure(url, categories, tags, filters, searchOperation, page));
    }

    private static Item item(JSONObject json, String referer, String current, Set<String> ids) {
        String pageUrl = ChannelItems.key(text(json, "pageUrl"));
        String title = trimmed(text(json, "title"), 500);
        if (pageUrl == null || title == null || current.equals(pageUrl) || !sameSite(pageUrl, referer)) return null;
        String poster = httpUrl(text(json, "posterUrl"));
        long duration = json.optLong("durationSeconds", -1);
        if (duration < 0) duration = -1;
        if (!confident(json.optJSONObject("evidence"), pageUrl, poster, duration)) return null;
        String base = localId(pageUrl);
        String localId = base;
        for (int suffix = 2; !ids.add(localId); suffix++) localId = base + "-" + suffix;
        Item item = new Item(localId, text(json, "id"), title, pageUrl, poster, duration,
            strings(json.optJSONArray("tags"), 30, 80), ItemType.read(text(json, "itemType")), referer);
        item.description = trimmed(text(json, "description"), 400);
        item.fieldRanks = ChannelItems.ranks(json.optJSONObject("fieldSources"));
        item.typeStrength = Math.max(0, Math.min(3, json.optInt("typeStrength", item.itemType == ItemType.UNKNOWN ? 0 : 1)));
        return item;
    }

    private static boolean confident(JSONObject evidence, String pageUrl, String poster, long duration) {
        boolean video = pageUrl.matches("(?i).*(/watch/|/video|/post/|/view_video|/[?&](v|viewkey)=).*");
        if (evidence == null) {
            return (poster != null ? 0.20 : 0.0) + 0.15 + 0.15
                + (video ? 0.10 : 0.0) + (duration >= 0 ? 0.05 : 0.0) >= 0.55;
        }
        if (evidence.optBoolean("actionLike") || evidence.optBoolean("adLike") ||
            evidence.optBoolean("invalidUrl")) return false;
        if (evidence.optBoolean("cardCandidate") && evidence.optBoolean("hasTitle") &&
            evidence.optBoolean("hasLink")) return true;
        double score = (evidence.optBoolean("repeatedInGroup") ? 0.20 : 0)
            + (evidence.optBoolean("hasPoster", poster != null) ? 0.20 : 0)
            + (evidence.optBoolean("hasTitle", true) ? 0.15 : 0)
            + (evidence.optBoolean("hasLink", true) ? 0.15 : 0)
            + (evidence.optBoolean("videoLikeUrl") ? 0.10 : 0)
            + (evidence.optBoolean("hasMediaMetadata") ? 0.20 : 0)
            + (evidence.optBoolean("hasDuration", duration >= 0) ? 0.05 : 0)
            + (evidence.optBoolean("adLike") ? -0.50 : 0)
            + (evidence.optBoolean("navigationLike") ? -0.30 : 0)
            + (evidence.optBoolean("duplicate") ? -0.20 : 0)
            + (evidence.optBoolean("invalidUrl") ? -1.00 : 0);
        score = Math.max(0, Math.min(1, score));
        boolean media = evidence.optBoolean("hasMediaMetadata") || evidence.optBoolean("videoLikeUrl")
            || evidence.optBoolean("hasDuration");
        int group = Math.max(1, evidence.optInt("groupSize", 1));
        return !evidence.optBoolean("invalidUrl") && score >= 0.50 && (group >= 2 || media);
    }

    private static List<Operation> operations(JSONArray array, Kind expected) {
        if (array == null) return new ArrayList<>();
        List<Operation> result = new ArrayList<>();
        for (int index = 0; index < Math.min(array.length(), MAX_OPERATIONS); index++) {
            Operation value = operation(array.optJSONObject(index), expected);
            if (value == null) return null;
            result.add(value);
        }
        return result;
    }

    private static List<Operation> filteredOperations(JSONArray array) {
        if (array == null) return new ArrayList<>();
        List<Operation> result = new ArrayList<>();
        for (int index = 0; index < Math.min(array.length(), MAX_OPERATIONS); index++) {
            Operation value = operation(array.optJSONObject(index), null);
            if (value == null || (value.kind != Kind.FILTER && value.kind != Kind.SORT)) return null;
            result.add(value);
        }
        return result;
    }

    static Operation operation(JSONObject json, Kind expected) {
        if (json == null) return null;
        String id = trimmed(text(json, "id"), 120);
        Kind kind = enumValue(Kind.class, text(json, "kind"));
        Interaction interaction = enumValue(Interaction.class, text(json, "interaction"));
        Locator target = locator(json.optJSONObject("locator"));
        String rawUrl = text(json, "url");
        String url = httpUrl(rawUrl) == null ? null : ChannelFeed.routeKey(rawUrl);
        long timeout = json.optLong("timeoutMs", 10_000);
        if (id == null || kind == null || interaction == null || (target == null && url == null)
            || (expected != null && kind != expected) || timeout < 1 || timeout > 120_000) return null;
        String label = trimmed(text(json, "label"), 120);
        String value = json.has("value") && !json.isNull("value")
            ? trimmed(json.optString("value"), 500) : null;
        return new Operation(id, kind, target, url, interaction, timeout,
            label == null ? id : label, null, value,
            trimmed(text(json, "group"), 80), trimmed(text(json, "control"), 20),
            trimmed(text(json, "option"), 120), json.optBoolean("active", false));
    }

    private static Locator locator(JSONObject json) {
        JSONArray array = json == null ? null : json.optJSONArray("candidates");
        if (array == null) return null;
        List<Candidate> candidates = new ArrayList<>();
        for (int index = 0; index < Math.min(array.length(), MAX_CANDIDATES); index++) {
            JSONObject value = array.optJSONObject(index);
            if (value == null) continue;
            String id = trimmed(text(value, "id"), 256);
            String name = trimmed(text(value, "name"), 256);
            String href = httpUrl(text(value, "href"));
            String selector = trimmed(text(value, "selector"), 1024);
            if (id != null || name != null || href != null || selector != null) {
                candidates.add(new Candidate(id, name, href, selector));
            }
        }
        return candidates.isEmpty() ? null : new Locator(candidates);
    }

    private static Result<JSONObject> decode(String raw) {
        if (raw == null || raw.trim().isEmpty()) return fail("empty result");
        if (raw.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES * 3) {
            return fail("result exceeds the payload limit");
        }
        Object value;
        try {
            value = new JSONTokener(raw).nextValue();
        } catch (JSONException error) {
            return fail("result is not JSON");
        }
        String text = value instanceof String ? (String) value
            : value instanceof JSONObject ? value.toString() : null;
        if (text == null || text.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            return fail("result exceeds 2 MiB");
        }
        try {
            return ok(new JSONObject(text));
        } catch (JSONException error) {
            return fail("result is not a JSON object");
        }
    }

    private static String text(JSONObject json, String key) {
        if (json == null || !json.has(key) || json.isNull(key)) return null;
        String value = json.optString(key).trim();
        return value.isEmpty() ? null : value;
    }

    private static String trimmed(String value, int limit) {
        return value == null ? null : value.substring(0, Math.min(value.length(), limit));
    }

    private static String httpUrl(String value) {
        String normalized = SiteAddress.normalize(value);
        return normalized == null ? null : normalized;
    }

    private static String localId(String pageUrl) {
        try {
            String path = new URI(pageUrl).getPath();
            String[] parts = path.split("/");
            for (int index = parts.length - 1; index >= 0; index--) {
                String value = parts[index].replaceAll("[^A-Za-z0-9._-]", "-").replaceAll("(^-|-$)", "");
                if (!value.isEmpty()) return value.substring(0, Math.min(80, value.length()));
            }
        } catch (Exception ignored) { }
        return "item-" + Integer.toHexString(pageUrl.hashCode());
    }

    private static List<String> strings(JSONArray array, int limit, int maxChars) {
        List<String> result = new ArrayList<>();
        if (array == null) return result;
        for (int index = 0; index < Math.min(array.length(), limit); index++) {
            Object raw = array.opt(index);
            if (!(raw instanceof String)) continue;
            String value = trimmed(((String) raw).trim(), maxChars);
            if (value != null && !value.isEmpty()) result.add(value);
        }
        return result;
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String name) {
        if (name == null) return null;
        for (E value : type.getEnumConstants()) {
            if (value.name().equals(name.toUpperCase(Locale.ROOT))) return value;
        }
        return null;
    }

    private static <T> Result<T> ok(T value) { return new Result<>(value, null); }
    private static <T> Result<T> fail(String error) { return new Result<>(null, error); }
}
