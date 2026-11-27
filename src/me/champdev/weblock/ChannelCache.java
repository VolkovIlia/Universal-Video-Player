package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** Last parsed catalog for a URL: shown immediately, refreshed by the live page in the background. */
final class ChannelCache {
    private static final int VERSION = 6;
    private static final int MAX_ENTRIES = 40;

    static final class Entry {
        final ChannelData.Scan scan;
        final ChannelData.Structure structure;

        Entry(ChannelData.Scan scan, ChannelData.Structure structure) {
            this.scan = scan;
            this.structure = structure;
        }
    }

    private ChannelCache() { }

    static Entry load(String url) {
        File file = file(url);
        if (!file.isFile()) return null;
        try {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Object value = new JSONTokener(text).nextValue();
            if (!(value instanceof JSONObject)) return null;
            JSONObject json = (JSONObject) value;
            if (json.optInt("version", 0) != VERSION) return null;
            String documentUrl = json.optString("url", "");
            if (documentUrl.isEmpty()) return null;
            List<ChannelData.Item> items = new ArrayList<>();
            JSONArray array = json.optJSONArray("items");
            for (int index = 0; array != null && index < array.length(); index++) {
                JSONObject item = array.optJSONObject(index);
                if (item == null) continue;
                items.add(new ChannelData.Item(
                    item.optString("localId", "item-" + index),
                    item.optString("id", null),
                    item.optString("title", ""),
                    item.optString("pageUrl", ""),
                    item.optString("posterUrl", null),
                    item.optLong("durationSeconds", -1),
                    strings(item.optJSONArray("tags")),
                    item.optBoolean("catalog", false)
                ));
            }
            if (items.isEmpty()) return null;
            ChannelData.Structure structure = null;
            JSONObject shape = json.optJSONObject("structure");
            if (shape != null) {
                ChannelData.Result<ChannelData.Structure> parsed =
                    ChannelData.parseStructure(JSONObject.quote(shape.toString()));
                if (parsed.ok()) structure = parsed.value;
            }
            return new Entry(new ChannelData.Scan(documentUrl, items), structure);
        } catch (Exception ignored) {
            return null;
        }
    }

    static void save(ChannelData.Scan scan, ChannelData.Structure structure) {
        if (scan == null || scan.items.isEmpty()) return;
        App.io.execute(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("version", VERSION);
                json.put("url", scan.documentUrl);
                JSONArray array = new JSONArray();
                for (ChannelData.Item item : scan.items) {
                    JSONObject value = new JSONObject();
                    value.put("localId", item.localId);
                    value.put("id", item.id == null ? JSONObject.NULL : item.id);
                    value.put("title", item.title);
                    value.put("pageUrl", item.pageUrl);
                    value.put("posterUrl", item.posterUrl == null ? JSONObject.NULL : item.posterUrl);
                    value.put("durationSeconds", item.durationSeconds);
                    value.put("catalog", item.catalog);
                    JSONArray tags = new JSONArray();
                    for (String tag : item.tags) tags.put(tag);
                    value.put("tags", tags);
                    array.put(value);
                }
                json.put("items", array);
                if (structure != null) json.put("structure", structureJson(structure));
                File file = file(scan.documentUrl);
                File parent = file.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return;
                File temp = new File(file.getPath() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    out.write(json.toString().getBytes(StandardCharsets.UTF_8));
                }
                if (!temp.renameTo(file)) temp.delete();
                trim(parent);
            } catch (Exception ignored) { }
        });
    }

    static String signature(ChannelData.Structure structure) {
        if (structure == null) return null;
        List<String> parts = new ArrayList<>();
        addKeys(parts, "C", structure.categories);
        addKeys(parts, "T", structure.tags);
        addKeys(parts, "F", structure.filters);
        if (structure.search != null) parts.add("S|" + operationKey(structure.search));
        if (structure.pagination != null) parts.add("P|" + operationKey(structure.pagination));
        java.util.Collections.sort(parts);
        return String.join("\n", parts);
    }

    private static void addKeys(List<String> parts, String prefix,
                                List<ChannelData.Operation> values) {
        for (ChannelData.Operation value : values) parts.add(prefix + "|" + operationKey(value));
    }

    private static String operationKey(ChannelData.Operation value) {
        return value.kind.name() + "|" + value.interaction.name() + "|" +
            target(value.url) + "|" + target(value.value) + "|" + locatorKey(value.locator) + "|" + locatorKey(value.opener);
    }

    private static String locatorKey(ChannelData.Locator locator) {
        if (locator == null) return "";
        List<String> keys = new ArrayList<>();
        for (ChannelData.Candidate candidate : locator.candidates) {
            keys.add((candidate.id == null ? "" : candidate.id) + "|" +
                target(candidate.href) + "|" +
                (candidate.structuralSignature == null ? "" : candidate.structuralSignature) + "|" +
                volatileLabel(candidate.name));
        }
        java.util.Collections.sort(keys);
        return String.join(",", keys);
    }

    private static String target(String value) {
        return value == null ? "" : value.replaceAll("\\d+", "#").replaceAll("/+$", "");
    }

    private static String volatileLabel(String value) {
        if (value == null) return "";
        return value.replaceAll("\\([^)]*\\)", "").replaceAll("\\d+", "#")
            .replaceAll("\\s+", " ").trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static JSONObject structureJson(ChannelData.Structure structure) throws Exception {
        JSONObject json = new JSONObject();
        json.put("url", structure.documentUrl);
        json.put("categories", operationsJson(structure.categories));
        json.put("tags", operationsJson(structure.tags));
        json.put("filters", operationsJson(structure.filters));
        if (structure.search != null) {
            JSONObject search = operationJson(structure.search);
            if (structure.search.opener != null) search.put("opener", locatorJson(structure.search.opener));
            json.put("search", search);
        }
        if (structure.pagination != null) json.put("pagination", operationJson(structure.pagination));
        return json;
    }

    private static JSONArray operationsJson(List<ChannelData.Operation> values) throws Exception {
        JSONArray array = new JSONArray();
        for (ChannelData.Operation value : values) array.put(operationJson(value));
        return array;
    }

    private static JSONObject operationJson(ChannelData.Operation value) throws Exception {
        JSONObject json = new JSONObject();
        json.put("id", value.id);
        json.put("kind", value.kind.name());
        json.put("interaction", value.interaction.name());
        json.put("timeoutMs", value.timeoutMs);
        if (value.locator != null) json.put("locator", locatorJson(value.locator));
        if (value.url != null) json.put("url", value.url);
        if (value.label != null) json.put("label", value.label);
        if (value.value != null) json.put("value", value.value);
        return json;
    }

    private static JSONObject locatorJson(ChannelData.Locator locator) throws Exception {
        JSONArray array = new JSONArray();
        for (ChannelData.Candidate candidate : locator.candidates) {
            JSONObject value = new JSONObject();
            if (candidate.id != null) value.put("id", candidate.id);
            if (candidate.name != null) value.put("name", candidate.name);
            if (candidate.href != null) value.put("href", candidate.href);
            if (candidate.structuralSignature != null) {
                value.put("structuralSignature", candidate.structuralSignature);
            }
            array.put(value);
        }
        return new JSONObject().put("candidates", array);
    }

    private static List<String> strings(JSONArray array) {
        List<String> result = new ArrayList<>();
        for (int index = 0; array != null && index < array.length(); index++) {
            String value = array.optString(index, "").trim();
            if (!value.isEmpty()) result.add(value);
        }
        return result;
    }

    private static File file(String url) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (int index = 0; index < 16; index++) name.append(String.format("%02x", digest[index]));
            return new File(new File(App.app.getFilesDir(), "channel-cache"), name + ".json");
        } catch (Exception ignored) {
            return new File(App.app.getFilesDir(), "channel-cache/fallback.json");
        }
    }

    private static void trim(File parent) {
        if (parent == null) return;
        File[] files = parent.listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null || files.length <= MAX_ENTRIES) return;
        java.util.Arrays.sort(files, java.util.Comparator.comparingLong(File::lastModified));
        for (int index = 0; index < files.length - MAX_ENTRIES; index++) files[index].delete();
    }
}
