package me.champdev.weblock;

import java.util.HashMap;
import java.util.Map;

/** Request headers a page's player expects when its stream is handed to the native player. */
final class StreamHeaders {
    private StreamHeaders() { }

    static Map<String, String> of(String userAgent, Map<String, String> observed,
                                  String mediaUrl, String pageUrl) {
        Map<String, String> values = new HashMap<>();
        values.put("User-Agent", userAgent);
        values.put("Icy-MetaData", "1");
        values.put("Accept", "*/*");
        values.put("Accept-Language", "en-US,en;q=0.9");
        String referer = observed == null ? null : header(observed, "Referer");
        String origin = observed == null ? null : header(observed, "Origin");
        if (referer == null) referer = pageUrl;
        if (referer != null) values.put("Referer", referer);
        if (origin == null && referer != null) {
            String refererOrigin = SiteAddress.origin(referer);
            String mediaOrigin = SiteAddress.origin(mediaUrl);
            if (refererOrigin != null && !refererOrigin.equals(mediaOrigin)) origin = refererOrigin;
        }
        if (origin != null) values.put("Origin", origin);
        return values;
    }

    private static String header(Map<String, String> values, String name) {
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) return entry.getValue();
        }
        return null;
    }
}
