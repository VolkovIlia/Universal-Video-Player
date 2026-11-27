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
    private static final int MAX_ITEMS = 1000;
    private static final int MAX_CANDIDATES = 16;
    private static final int MAX_OPERATIONS = 300;

    enum Kind { CATEGORY, TAG, FILTER, SORT, SEARCH, PAGINATION }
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
        final String id, name, href, structuralSignature;

        Candidate(String id, String name, String href, String structuralSignature) {
            this.id = id;
            this.name = name;
            this.href = href;
            this.structuralSignature = structuralSignature;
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

        Operation(String id, Kind kind, Locator locator, String url, Interaction interaction,
                  long timeoutMs, String label, Locator opener, String value) {
            this.id = id;
            this.kind = kind;
            this.locator = locator;
            this.url = url;
            this.interaction = interaction;
            this.timeoutMs = timeoutMs;
            this.label = label;
            this.opener = opener;
            this.value = value;
        }
    }

    static final class Item {
        final String localId, id, title, pageUrl, posterUrl;
        final long durationSeconds;
        final List<String> tags;
        boolean catalog;

        Item(String localId, String id, String title, String pageUrl, String posterUrl,
             long durationSeconds, List<String> tags, boolean catalog) {
            this.localId = localId;
            this.id = id;
            this.title = title;
            this.pageUrl = pageUrl;
            this.posterUrl = posterUrl;
            this.durationSeconds = durationSeconds;
            this.tags = tags;
            this.catalog = catalog;
        }
    }

    static final class Scan {
        final String documentUrl;
        final List<Item> items;

        Scan(String documentUrl, List<Item> items) {
            this.documentUrl = documentUrl;
            this.items = items;
        }
    }

    static boolean sameItems(Scan left, Scan right) {
        if (left == null || right == null || left.items.size() != right.items.size()) return false;
        if (left.items.isEmpty()) return true;
        return left.items.get(0).pageUrl.equals(right.items.get(0).pageUrl)
            && left.items.get(left.items.size() - 1).pageUrl
            .equals(right.items.get(right.items.size() - 1).pageUrl);
    }

    static String contentKey(Item item) {
        String title = item.title.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        if (item.durationSeconds >= 0) return title + "|d:" + item.durationSeconds;
        if (item.posterUrl != null) return title + "|p:" + item.posterUrl.replaceAll("[?#].*$", "");
        return title + "|u:" + item.pageUrl;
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
        String url = httpUrl(text(json, "url"));
        if (url == null) return fail("document url is missing");
        JSONArray array = json.optJSONArray("items");
        JSONArray errors = json.optJSONArray("errors");
        if ((array == null || array.length() == 0) && errors != null && errors.length() > 0) {
            return fail(text(errors, 0));
        }
        List<Item> items = new ArrayList<>();
        Set<String> pages = new HashSet<>();
        Set<String> ids = new HashSet<>();
        Set<String> content = new HashSet<>();
        for (int index = 0; array != null && index < Math.min(array.length(), MAX_ITEMS); index++) {
            JSONObject value = array.optJSONObject(index);
            if (value == null) continue;
            Item item = item(value, pages, ids);
            if (item != null && sameSite(item.pageUrl, url) &&
                !SiteAddress.normalize(item.pageUrl).equals(SiteAddress.normalize(url)) &&
                content.add(contentKey(item))) {
                items.add(item);
            }
        }
        return ok(new Scan(url, items));
    }

    private static boolean sameSite(String pageUrl, String documentUrl) {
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
        String url = httpUrl(text(json, "url"));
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

    private static Item item(JSONObject json, Set<String> pages, Set<String> ids) {
        String pageUrl = httpUrl(text(json, "pageUrl"));
        String title = trimmed(text(json, "title"), 500);
        if (pageUrl == null || title == null || !pages.add(pageUrl)) return null;
        String poster = httpUrl(text(json, "posterUrl"));
        long duration = json.optLong("durationSeconds", -1);
        if (duration < 0) duration = -1;
        if (!confident(json.optJSONObject("evidence"), pageUrl, poster, duration)) return null;
        String base = localId(pageUrl);
        String localId = base;
        for (int suffix = 2; !ids.add(localId); suffix++) localId = base + "-" + suffix;
        return new Item(localId, text(json, "id"), title, pageUrl, poster, duration,
            strings(json.optJSONArray("tags"), 30, 80), json.optBoolean("catalog", false));
    }

    private static boolean confident(JSONObject evidence, String pageUrl, String poster, long duration) {
        boolean video = pageUrl.matches("(?i).*(/watch/|/video|/post/|/view_video|/[?&](v|viewkey)=).*");
        if (evidence == null) {
            return (poster != null ? 0.20 : 0.0) + 0.15 + 0.15
                + (video ? 0.10 : 0.0) + (duration >= 0 ? 0.05 : 0.0) >= 0.55;
        }
        if (evidence.optBoolean("actionLike", false)) return false;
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

    private static Operation operation(JSONObject json, Kind expected) {
        if (json == null) return null;
        String id = trimmed(text(json, "id"), 120);
        Kind kind = enumValue(Kind.class, text(json, "kind"));
        Interaction interaction = enumValue(Interaction.class, text(json, "interaction"));
        Locator target = locator(json.optJSONObject("locator"));
        String url = httpUrl(text(json, "url"));
        long timeout = json.optLong("timeoutMs", 10_000);
        if (id == null || kind == null || interaction == null || (target == null && url == null)
            || (expected != null && kind != expected) || timeout < 1 || timeout > 120_000) return null;
        String label = trimmed(text(json, "label"), 120);
        String value = trimmed(text(json, "value"), 500);
        return new Operation(id, kind, target, url, interaction, timeout,
            label == null ? id : label, null, value);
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
            String signature = trimmed(text(value, "structuralSignature"), 256);
            if (id != null || name != null || href != null || signature != null) {
                candidates.add(new Candidate(id, name, href, signature));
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

    private static String text(JSONArray array, int index) {
        String value = array.optString(index).trim();
        return value.isEmpty() ? "discovery failed" : value;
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
