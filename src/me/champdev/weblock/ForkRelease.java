package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** GitHub release data is untrusted until tag, flavor, repository and asset all agree. */
final class ForkRelease {
    static final String REPO = "VolkovIlia/Universal-Video-Player";
    private static final String PATH = "/repos/" + REPO + "/releases";
    private static final String ID_PATH = "/repositories/1471860406/releases";
    static final String API = "https://api.github.com" + PATH + "?per_page=100";
    private static final String TAG = "fork-v";
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]{0,6})\\.(0|[1-9][0-9]?)\\.(0|[1-9][0-9]?)");
    private static final Pattern NEXT = Pattern.compile("<([^>]+)>\\s*;\\s*rel=\"next\"");
    private static final Pattern PAGE = Pattern.compile("(?:per_page=100&page=[1-9][0-9]{0,8}|page=[1-9][0-9]{0,8}&per_page=100)");
    private static final int MAX_CODE = 2_100_000_000;

    interface Fetch { Page get(String url) throws IOException; }
    static final class Page {
        final String body, link;
        Page(String body, String link) { this.body = body; this.link = link; }
    }

    final String version, url, notes;
    final int code;

    private ForkRelease(String version, int code, String url, String notes) {
        this.version = version; this.code = code; this.url = url; this.notes = notes;
    }

    static int code(String version) {
        if (version == null) return -1;
        Matcher match = VERSION.matcher(version);
        if (!match.matches()) return -1;
        long result = Long.parseLong(match.group(1)) * 10000 + Integer.parseInt(match.group(2)) * 100 +
            Integer.parseInt(match.group(3));
        return result > 0 && result <= MAX_CODE ? (int) result : -1;
    }

    private static String asset(String version, String flavor) {
        if ("android".equals(flavor)) return "AnantPlay-Android-v" + version + ".apk";
        if ("tv".equals(flavor)) return "AnantPlay-TV-v" + version + ".apk";
        return null;
    }

    static ForkRelease cached(String version, String url, String notes, String flavor) {
        int code = code(version);
        String name = asset(version, flavor);
        if (code < 0 || name == null) return null;
        String expected = "https://github.com/" + REPO + "/releases/download/" + TAG + version + "/" + name;
        return expected.equals(url) ? new ForkRelease(version, code, url, notes) : null;
    }

    private static ForkRelease candidate(JSONObject release, String flavor) {
        if (release == null || !Boolean.FALSE.equals(release.opt("draft")) ||
            !Boolean.FALSE.equals(release.opt("prerelease"))) return null;
        String tag = release.optString("tag_name");
        if (!tag.startsWith(TAG)) return null;
        String version = tag.substring(TAG.length());
        if (code(version) < 0) return null;
        String expected = asset(version, flavor);
        JSONArray assets = release.optJSONArray("assets");
        for (int i = 0; assets != null && i < assets.length(); i++) {
            JSONObject row = assets.optJSONObject(i);
            if (row == null || expected == null || !expected.equals(row.optString("name")) ||
                !"uploaded".equals(row.optString("state", "uploaded")) || row.optLong("size", 1) <= 0) continue;
            ForkRelease result = cached(version, row.optString("browser_download_url"), release.optString("body"), flavor);
            if (result != null) return result;
        }
        return null;
    }

    static List<ForkRelease> read(String flavor, Fetch fetch) throws IOException, JSONException {
        Set<String> visited = new HashSet<>();
        List<ForkRelease> releases = new ArrayList<>();
        for (String url = API; url != null; ) {
            if (!visited.add(url)) throw new IOException("GitHub pagination loop");
            Page page = fetch.get(url);
            JSONArray entries = new JSONArray(page.body);
            for (int i = 0; i < entries.length(); i++) {
                ForkRelease release = candidate(entries.optJSONObject(i), flavor);
                if (release != null) releases.add(release);
            }
            url = next(page.link);
        }
        releases.sort(Comparator.comparingInt((ForkRelease version) -> version.code).reversed());
        return releases;
    }

    private static String next(String header) throws IOException {
        if (header == null) return null;
        Matcher match = NEXT.matcher(header);
        if (!match.find()) return null;
        String url = match.group(1);
        URI uri = secure(url);
        if (uri == null || !"api.github.com".equals(uri.getHost()) ||
            !(PATH.equals(uri.getRawPath()) || ID_PATH.equals(uri.getRawPath())) ||
            uri.getRawQuery() == null || !PAGE.matcher(uri.getRawQuery()).matches()) {
            throw new IOException("Unexpected GitHub pagination URL");
        }
        String query = uri.getRawQuery();
        return API + "&" + (query.startsWith("page=") ? query.substring(0, query.indexOf('&'))
            : query.substring(query.indexOf('&') + 1));
    }

    static boolean cdn(String url) {
        URI uri = secure(url);
        if (uri == null) return false;
        switch (uri.getHost()) {
            case "github.com": case "release-assets.githubusercontent.com":
            case "objects.githubusercontent.com": case "github-releases.githubusercontent.com": return true;
            default: return false;
        }
    }

    private static URI secure(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null &&
                uri.getPort() == -1 && uri.getRawFragment() == null ? uri : null;
        } catch (IllegalArgumentException malformed) { return null; }
    }
}
