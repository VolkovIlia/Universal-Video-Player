package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class CatalogSearchPage {
    final List<Catalog.Title> titles;
    final int rawCount;
    final String error, fingerprint;

    private CatalogSearchPage(List<Catalog.Title> titles, int rawCount, String error, String fingerprint) {
        this.titles = titles; this.rawCount = rawCount; this.error = error; this.fingerprint = fingerprint;
    }

    static String path(String type, String query, int skip) {
        try {
            String extra = "search=" + URLEncoder.encode(query, "UTF-8").replace("+", "%20");
            return Catalog.path(type, extra + (skip == 0 ? "" : "&skip=" + skip));
        } catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }

    static CatalogSearchPage parse(String source, String type) {
        if (source == null) return error("unavailable");
        try {
            JSONArray raw = new JSONObject(source).getJSONArray("metas");
            List<Catalog.Title> titles = new ArrayList<>();
            for (int i = 0; i < raw.length(); i++) {
                JSONObject row = raw.optJSONObject(i);
                if (row == null || !(row.opt("id") instanceof String) || !(row.opt("name") instanceof String)) continue;
                try {
                    Catalog.Title item = Catalog.parse(row, type);
                    if (!item.id.trim().isEmpty() && !item.name.trim().isEmpty()) titles.add(item);
                } catch (JSONException malformedRecord) { /* raw slot still advances the source offset */ }
            }
            return new CatalogSearchPage(titles, raw.length(), null, digest(raw));
        } catch (JSONException malformedPage) { return error("invalid metas"); }
    }

    private static CatalogSearchPage error(String reason) {
        return new CatalogSearchPage(Collections.emptyList(), 0, reason, null);
    }

    private static String digest(JSONArray raw) throws JSONException {
        if (raw.length() == 0) return null;
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            hashValue(hash, raw);
            return java.util.Base64.getEncoder().encodeToString(hash.digest());
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    // JSON object keys are unordered; keep array order and hash all raw slots, including rejected records.
    private static void hashValue(MessageDigest hash, Object value) throws JSONException {
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            List<String> keys = new ArrayList<>(object.length());
            object.keys().forEachRemaining(keys::add);
            Collections.sort(keys);
            hash.update((byte) '{');
            for (String key : keys) {
                hashValue(hash, key);
                hash.update((byte) ':');
                hashValue(hash, object.get(key));
                hash.update((byte) ',');
            }
            hash.update((byte) '}');
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            hash.update((byte) '[');
            for (int i = 0; i < array.length(); i++) {
                hashValue(hash, array.opt(i));
                hash.update((byte) ',');
            }
            hash.update((byte) ']');
        } else {
            String encoded;
            if (value instanceof String) encoded = JSONObject.quote((String) value);
            else if (value instanceof Number) encoded = JSONObject.numberToString((Number) value);
            else encoded = String.valueOf(value);
            hash.update(encoded.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static Comparator<Catalog.Title> order(String query) {
        String[] words = plain(query).split("\\s+");
        return Comparator.<Catalog.Title, Boolean>comparing(title -> !matches(title.name, words))
            .thenComparing(title -> -Catalog.startYear(title.year));
    }

    static boolean matches(String name, String[] normalized) {
        String value = plain(name);
        for (String word : normalized) if (!word.isEmpty() && !value.contains(word)) return false;
        return true;
    }

    static String plain(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    static final class Results {
        final String type, query;
        final List<Catalog.Title> titles = new ArrayList<>();
        private final Set<String> pages = new HashSet<>(), ids = new HashSet<>();
        private final Comparator<Catalog.Title> order;
        int offset;
        boolean loading, end;
        String error;

        Results(String type, String query) {
            this.type = type; this.query = query;
            order = order(query);
        }

        boolean begin(boolean retry) {
            if (loading || end || (error != null && !retry)) return false;
            loading = true;
            error = null;
            return true;
        }

        void accept(CatalogSearchPage page) {
            loading = false;
            error = page.error;
            if (error != null) return;
            if (page.rawCount == 0 || !pages.add(page.fingerprint)) { end = true; return; }
            offset += page.rawCount;
            List<Catalog.Title> added = new ArrayList<>();
            for (Catalog.Title title : page.titles) if (ids.add(title.id)) added.add(title);
            added.sort(order);
            titles.addAll(added);
        }
    }
}
