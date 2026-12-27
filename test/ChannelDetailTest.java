package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

public final class ChannelDetailTest {
    private static void check(String why, boolean pass) {
        if (!pass) throw new AssertionError(why);
    }

    private static JSONObject link(String role, String label, String url) {
        return new JSONObject().put("role", role).put("label", label)
            .put("url", url == null ? JSONObject.NULL : url);
    }

    public static void main(String[] args) {
        String entry = "https://site.test/", page = entry + "watch/a?from=tag";
        JSONObject document = new JSONObject().put("pageUrl", page).put("title", "Main title")
            .put("description", "Text only")
            .put("links", new JSONArray()
                .put(link("ACTOR", "Анна", entry + "actor/1"))
                .put(link("DIRECTOR", "Анна", null))
                .put(link("TAG", "Ночь", entry + "tag/1"))
                .put(link("TAG", "Ночь", entry + "tag/2?q=blue&sort=new#results"))
                .put(link("CATALOG", "Unknown host", "https://site.test.example/actor/1"))
                .put(link("ACTOR", "Credentials", "https://a@site.test/actor/1"))
                .put(link("CATALOG", "No invented section URL", null)))
            .put("related", new JSONArray().put(video("This one", page))
                .put(video("Same page without query", entry + "watch/a"))
                .put(video("Other", entry + "watch/b")).put(video("Duplicate", entry + "watch/b"))
                .put(video("Another query", entry + "watch/b?view=2"))
                .put(video("Ad", "https://outside.test/watch/c")))
            .put("relatedMore", true);
        ChannelDetail result = ChannelDetail.parse(document.toString(), entry, page);
        check("valid page matches source", result != null && result.pageUrl.equals(page));
        check("same label can have two roles and two actual targets", result.links.size() == 4 &&
            result.links.get(0).role == ChannelDetail.Role.ACTOR && result.links.get(1).role == ChannelDetail.Role.DIRECTOR &&
            result.links.get(1).url == null && !result.links.get(2).url.equals(result.links.get(3).url));
        check("no confirmed site search leaves unlinked metadata as text",
            SiteVideoContext.metadataAction(result, result.links.get(1)) == null);
        check("a tag href is a native browse action with its exact query and fragment",
            SiteVideoContext.metadataAction(result, result.links.get(3)) == SiteVideoContext.Action.BROWSE &&
            (entry + "tag/2?q=blue&sort=new#results").equals(result.links.get(3).url));
        ChannelDetail searchable = ChannelDetail.parse(document.put("canSearch", true).toString(), entry, page);
        check("only a confirmed search enables searching unlinked metadata",
            SiteVideoContext.metadataAction(searchable, searchable.links.get(1)) == SiteVideoContext.Action.SEARCH);
        check("a real href still wins when site search is available",
            SiteVideoContext.metadataAction(searchable, searchable.links.get(3)) == SiteVideoContext.Action.BROWSE);
        check("related skips itself, its query-less form, external and duplicates", result.related.size() == 2 &&
            result.related.get(0).pageUrl.equals(entry + "watch/b") &&
            result.related.get(1).pageUrl.equals(entry + "watch/b?view=2") && result.relatedMore);
        check("snapshot belongs to this video", ChannelDetail.parse(document.toString(), entry, entry + "watch/c") == null);
        check("invalid document is not a successful no-related result", ChannelDetail.parse("{}", entry, page) == null);
        System.out.println("channel detail expectations pass");
    }

    private static JSONObject video(String title, String url) {
        return new JSONObject().put("title", title).put("pageUrl", url).put("itemType", "VIDEO");
    }
}
