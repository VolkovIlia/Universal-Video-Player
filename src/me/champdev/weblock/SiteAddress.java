package me.champdev.weblock;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** One address the viewer typed, reduced to a safe HTTP(S) URL without credentials or fragment. */
final class SiteAddress {
    static final int MAX_URL_CHARS = 8192;

    private SiteAddress() { }

    static String normalize(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty() || value.length() > MAX_URL_CHARS || hasWhitespace(value)) return null;
        int hash = value.indexOf('#');
        if (hash >= 0) value = value.substring(0, hash);
        if (!value.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) {
            if (!value.contains(".") || value.contains("://")) return null;
            value = "https://" + value;
        }
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException error) {
            return null;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) return null;
        if (uri.getRawUserInfo() != null || uri.getHost() == null || uri.getHost().isEmpty()) return null;
        String authority = uri.getRawAuthority();
        if (authority == null || authority.isEmpty() || authority.indexOf('@') >= 0) return null;
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        StringBuilder result = new StringBuilder(scheme).append("://")
            .append(authority.toLowerCase(Locale.ROOT)).append(path);
        if (uri.getRawQuery() != null && !uri.getRawQuery().isEmpty()) {
            result.append('?').append(uri.getRawQuery());
        }
        return result.toString();
    }

    /** Scheme, host and port only; the channel identity for requests and navigation. */
    static String origin(String raw) {
        String normalized = normalize(raw);
        if (normalized == null) return null;
        URI uri;
        try {
            uri = new URI(normalized);
        } catch (URISyntaxException error) {
            return null;
        }
        return uri.getScheme() + "://" + uri.getRawAuthority().toLowerCase(Locale.ROOT);
    }

    static boolean sameOrigin(String origin, String url) {
        String target = origin(url);
        return origin != null && target != null && origin.equals(target);
    }

    /** A page URL that belongs to the site (same host or a sibling subdomain), raw with its query; null otherwise. */
    static String channelPage(String siteUrl, String pageUrl) {
        String source = normalize(siteUrl), page = normalize(pageUrl);
        if (source == null || page == null) return null;
        URI left = URI.create(source), right = URI.create(page);
        if (left.getPort() != right.getPort()) return null;
        String a = withoutWww(left.getHost()), b = withoutWww(right.getHost());
        if (a.equals(b)) return page;
        if (a.indexOf('.') < 0 || b.indexOf('.') < 0) return null;
        return a.endsWith("." + b) || b.endsWith("." + a) ? page : null;
    }

    private static String withoutWww(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private static boolean hasWhitespace(String value) {
        for (int index = 0; index < value.length(); index++) {
            if (Character.isWhitespace(value.charAt(index))) return true;
        }
        return false;
    }
}
