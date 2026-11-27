package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Direct stream variants a page declared (Pornhub and similar players expose one URL per quality). */
final class QualityOption {
    final String label, url, mime;

    QualityOption(String label, String url, String mime) {
        this.label = label;
        this.url = url;
        this.mime = mime;
    }

    static List<QualityOption> parse(String raw) {
        List<QualityOption> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length() && out.size() < 100; i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                String url = o.optString("url", "").trim();
                if (!url.matches("(?i)^https?://.+") || !seen.add(url)) continue;
                String label = o.optString("label", "").trim();
                if (label.isEmpty()) label = "Quality " + (out.size() + 1);
                String mime = o.optString("mime", "").trim();
                if (mime.isEmpty()) mime = mime(url);
                out.add(new QualityOption(label, url, mime));
            }
        } catch (Exception ignored) { }
        return out;
    }

    static String mime(String url) {
        String path = Sniffer.path(url);
        if (path.endsWith(".m3u8")) return "application/x-mpegURL";
        if (path.endsWith(".mpd")) return "application/dash+xml";
        if (path.endsWith(".flv")) return "video/x-flv";
        if (path.endsWith(".mp4")) return "video/mp4";
        return "";
    }

    boolean dash() {
        return mime.toLowerCase(Locale.ROOT).contains("dash") || Sniffer.path(url).endsWith(".mpd");
    }
}
