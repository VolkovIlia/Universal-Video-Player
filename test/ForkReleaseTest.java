package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class ForkReleaseTest {
    private static void check(String why, boolean pass) {
        if (!pass) throw new AssertionError(why);
    }

    private static JSONObject release(String tag, String flavor, boolean draft, boolean rc, String alternate) {
        String version = tag.replaceFirst("^fork-v", "");
        String name = "AnantPlay-" + flavor + "-v" + version + ".apk";
        String url = "https://github.com/VolkovIlia/Universal-Video-Player/releases/download/" + tag + "/" + name;
        return new JSONObject().put("tag_name", tag).put("draft", draft).put("prerelease", rc)
            .put("assets", new JSONArray().put(new JSONObject().put("name", name)
                .put("browser_download_url", alternate == null ? url : alternate)));
    }

    public static void main(String[] args) throws Exception {
        String next = "https://api.github.com/repos/VolkovIlia/Universal-Video-Player/releases?per_page=100&page=2";
        JSONArray first = new JSONArray().put(release("fork-v2.20.0", "Android", true, false, null))
            .put(release("fork-v2.21.0", "Android", false, true, null))
            .put(release("v3.0.0", "Android", false, false, null))
            .put(release("fork-v2.9.9", "Android", false, false, null));
        JSONArray second = new JSONArray().put(release("fork-v2.10.0", "Android", false, false, null))
            .put(release("fork-v2.11.0", "TV", false, false, null))
            .put(release("fork-v2.12.0", "Android", false, false, "https://github.com.example/VolkovIlia/file.apk"))
            .put(release("fork-v2.13.0", "Android", false, false,
                "https://github.com/AnantPlay/android/releases/download/fork-v2.13.0/AnantPlay-Android-v2.13.0.apk"))
            .put(release("fork-v2.14.0", "Android", false, false,
                "https://github.com/VolkovIlia/Universal-Video-Player/releases/download/fork-v2.14.0/wrong.apk"))
            .put(release("fork-v2.15.0", "Android", false, false, null).put("assets", new JSONArray()));
        List<String> paths = new ArrayList<>();
        ForkRelease.Fetch transport = url -> {
            paths.add(url);
            if (url.equals(ForkRelease.API)) return new ForkRelease.Page(first.toString(), "<" + next + ">; rel=\"next\"");
            if (url.equals(next)) return new ForkRelease.Page(second.toString(), null);
            throw new IOException("unexpected request");
        };
        List<ForkRelease> android = ForkRelease.read("android", transport);
        check("numeric maximum crosses pages", android.get(0).version.equals("2.10.0") && android.get(0).code == 21000);
        check("foreign flavor and malformed releases rejected", android.size() == 2 &&
            ForkRelease.read("tv", transport).get(0).version.equals("2.11.0"));
        check("no fetch outside exact repository", paths.size() == 4 && paths.get(1).equals(next));
        List<String> numericPaths = new ArrayList<>();
        ForkRelease.read("android", url -> {
            numericPaths.add(url);
            String link = url.equals(ForkRelease.API)
                ? "<https://api.github.com/repositories/1471860406/releases?per_page=100&page=2>; rel=\"next\""
                : null;
            return new ForkRelease.Page("[]", link);
        });
        check("GitHub repository-ID pagination stays on the trusted fork", numericPaths.size() == 2 &&
            numericPaths.get(1).equals(ForkRelease.API + "&page=2"));
        check("empty valid release list", ForkRelease.read("android", url -> new ForkRelease.Page("[]", null)).isEmpty());
        check("unbounded components rejected", ForkRelease.code("2.100.0") < 0 && ForkRelease.code("999999999.0.0") < 0);
        check("tag grammar reject pre-release text", ForkRelease.code("2.9.0-rc.3") < 0);
        try {
            ForkRelease.read("android", url -> new ForkRelease.Page("[]", "<https://else.test/releases?page=2>; rel=\"next\""));
            throw new AssertionError("unsafe pagination not rejected");
        } catch (IOException expected) { }
        try {
            ForkRelease.read("android", url -> new ForkRelease.Page("[]",
                "<https://api.github.com/repositories/1471860407/releases?per_page=100&page=2>; rel=\"next\""));
            throw new AssertionError("foreign repository-ID pagination not rejected");
        } catch (IOException expected) { }
        try {
            ForkRelease.read("android", url -> { throw new IOException("no connection"); });
            throw new AssertionError("transport failure became empty results");
        } catch (IOException expected) { }
        check("insecure redirects rejected", !ForkRelease.cdn("http://release-assets.githubusercontent.com/file"));
        check("GitHub HTTPS CDN permitted", ForkRelease.cdn("https://release-assets.githubusercontent.com/file"));
        System.out.println("fork release expectations pass");
    }
}
