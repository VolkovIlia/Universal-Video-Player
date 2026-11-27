package me.champdev.weblock;

import org.json.JSONObject;
import org.json.JSONTokener;

/** Values returned by WebView.evaluateJavascript: usually a quoted string, sometimes an object. */
final class JsonWire {
    private JsonWire() { }

    static String unwrap(String raw) {
        if (raw == null || raw.equals("null")) return null;
        try {
            Object value = new JSONTokener(raw).nextValue();
            return value instanceof String ? (String) value : value instanceof JSONObject ? value.toString() : null;
        } catch (Exception error) {
            return raw;
        }
    }

    static String normalize(String raw) {
        return raw == null ? "" : raw.replace(" ", "");
    }
}
