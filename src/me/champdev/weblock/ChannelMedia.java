package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

/** The media a page declared in its own player (Pornhub-style flashvars, a video tag, or a linked host). */
final class ChannelMedia {
    final String url, external, mime;
    final boolean dash;
    final JSONArray qualities;

    private ChannelMedia(String url, String external, String mime, boolean dash, JSONArray qualities) {
        this.url = url;
        this.external = external;
        this.mime = mime == null ? "" : mime;
        this.dash = dash;
        this.qualities = qualities == null ? new JSONArray() : qualities;
    }

    static ChannelMedia parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(raw);
            String url = o.optString("url", "").trim();
            if (!url.matches("(?i)^https?://.+")) url = null;
            String external = o.optString("external", "").trim();
            if (!external.matches("(?i)^https?://.+")) external = null;
            if (url == null && external == null) return null;
            return new ChannelMedia(url, external, o.optString("mime", ""),
                o.optBoolean("dash"), o.optJSONArray("qualities"));
        } catch (Exception ignored) {
            return null;
        }
    }

    boolean multipleQualities() {
        return qualities.length() > 1;
    }
}
