package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

public class ChannelDataTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    static JSONObject evidence(int groupSize, boolean media, boolean video) {
        return evidence(groupSize, media, video, true);
    }

    static JSONObject evidence(int groupSize, boolean media, boolean video, boolean duration) {
        return new JSONObject()
            .put("repeatedInGroup", groupSize >= 3)
            .put("hasPoster", true)
            .put("hasTitle", true)
            .put("hasLink", true)
            .put("videoLikeUrl", video)
            .put("hasMediaMetadata", media)
            .put("hasDuration", duration)
            .put("adLike", false)
            .put("navigationLike", false)
            .put("duplicate", false)
            .put("invalidUrl", false)
            .put("groupSize", groupSize);
    }

    static JSONObject item(String id, String title, String pageUrl, JSONObject evidence) {
        return new JSONObject()
            .put("pageUrl", pageUrl)
            .put("title", title)
            .put("posterUrl", "https://fixture.test/p/" + id + ".jpg")
            .put("durationSeconds", 125)
            .put("categories", new JSONArray().put("Popular"))
            .put("tags", new JSONArray().put("tag-one"))
            .put("evidence", evidence);
    }

    static String scan(JSONObject... items) {
        JSONObject root = new JSONObject().put("url", "https://fixture.test/")
            .put("items", new JSONArray());
        for (JSONObject item : items) root.getJSONArray("items").put(item);
        return JSONObject.quote(root.toString());
    }

    static JSONObject operation(String id, String kind, String interaction, JSONObject locator) {
        return new JSONObject().put("id", id).put("kind", kind)
            .put("interaction", interaction).put("timeoutMs", 90000)
            .put("locator", locator).put("label", id);
    }

    static JSONObject locator(String name) {
        return new JSONObject().put("candidates",
            new JSONArray().put(new JSONObject().put("name", name)));
    }

    public static void main(String[] args) {
        scanTests();
        structureTests();
        System.out.println(fails == 0 ? "all channel data expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    static void scanTests() {
        JSONObject strong = evidence(4, false, true);
        ChannelData.Result<ChannelData.Scan> parsed = ChannelData.parseScan(scan(
            item("a", "First", "https://fixture.test/watch/a", strong),
            item("b", "Second", "https://fixture.test/watch/b", strong),
            item("a", "Duplicate", "https://fixture.test/watch/a", strong)
        ));
        check("scan parses", parsed.ok(), true);
        check("deduplicated count", parsed.value.items.size(), 2);
        check("title", parsed.value.items.get(0).title, "First");
        check("tag", parsed.value.items.get(0).tags.get(0), "tag-one");
        check("local id", parsed.value.items.get(0).localId, "a");
        JSONObject document = new JSONObject().put("url", "https://fixture.test/")
            .put("documentType", "CATALOG").put("items", new JSONArray());
        check("confirmed document with no cards is still a catalogue",
            ChannelData.parseScan(document.toString()).value.documentType, ChannelData.ItemType.CATALOG);
        JSONObject gated = new JSONObject().put("url", "https://fixture.test/").put("unavailable", "AGE")
            .put("items", new JSONArray().put(item("a", "Hidden video", "https://fixture.test/watch/a", strong)));
        ChannelData.Scan blocked = ChannelData.parseScan(gated.toString()).value;
        check("visible gate is exposed", blocked.unavailable, "AGE");
        check("blocked scan does not expose cards", blocked.items.size(), 0);
        check("blocked pages keep their signal", ChannelAccess.barrier("BLOCKED"), "BLOCKED");
        check("unknown gates are dropped", ChannelAccess.barrier("SOMETHING"), null);
        check("HTTP 403 explains access denial", ChannelAccess.httpBlocked(403), true);
        check("ordinary not found is not an access wall", ChannelAccess.httpBlocked(404), false);

        ChannelData.Result<ChannelData.Scan> external = ChannelData.parseScan(scan(
            item("keep", "Keep", "https://fixture.test/watch/keep", strong),
            item("ad", "Ad", "https://ads.test/watch/ad", strong),
            item("self", "Site", "https://fixture.test/", strong)
        ));
        check("external and self items rejected",
            external.ok() && external.value.items.size() == 1, true);
        check("kept own item", external.value.items.get(0).pageUrl,
            "https://fixture.test/watch/keep");

        ChannelData.Result<ChannelData.Scan> duplicates = ChannelData.parseScan(scan(
            item("one", "Same video", "https://fixture.test/watch/one", strong),
            item("two", "Same video", "https://fixture.test/watch/two", strong)
        ));
        check("same title and duration keeps different URLs", duplicates.ok() && duplicates.value.items.size() == 2, true);

        JSONObject first = item("same", "Lower source", "https://fixture.test/item.php?id=1", strong);
        JSONObject rejected = new JSONObject(first.toString());
        rejected.getJSONObject("evidence").put("adLike", true);
        JSONObject better = new JSONObject(first.toString()).put("title", "JSON title")
            .put("fieldSources", new JSONObject().put("title", "JSON_LD"));
        ChannelData.Scan enriched = ChannelData.parseScan(scan(rejected, first, better)).value;
        check("invalid candidate does not reserve canonical key", enriched.items.size(), 1);
        check("best field enriches existing canonical key", enriched.items.get(0).title, "JSON title");
        JSONObject pending = new JSONObject().put("url", "https://fixture.test/")
            .put("items", new JSONArray()).put("nextCursor", "next-opaque-token");
        check("empty portion retains continuation", ChannelData.parseScan(pending.toString()).value.nextCursor,
            "next-opaque-token");

        ChannelData.Result<ChannelData.Scan> weak = ChannelData.parseScan(scan(
            item("weak", "Weak", "https://fixture.test/watch/weak", evidence(1, false, false, false))
        ));
        check("weak item rejected", weak.ok() && weak.value.items.isEmpty(), true);
        ChannelData.Result<ChannelData.Scan> malformed = ChannelData.parseScan(JSONObject.quote("{"));
        check("malformed rejected", malformed.ok(), false);
    }

    static void structureTests() {
        JSONObject structure = new JSONObject()
            .put("url", "https://fixture.test/")
            .put("categories", new JSONArray().put(operation(
                "category:popular", "CATEGORY", "CLICK", locator("Popular"))))
            .put("tags", new JSONArray().put(operation(
                "tag:one", "TAG", "CLICK", locator("tag-one"))))
            .put("filters", new JSONArray().put(operation(
                "filter:hd", "FILTER", "CLICK", locator("hd"))))
            .put("search", operation("search:q", "SEARCH", "TYPE_AND_SUBMIT", locator("q"))
                .put("opener", locator("search-button")))
            .put("pagination", operation("pagination:next", "PAGINATION", "CLICK", locator("next")));
        ChannelData.Result<ChannelData.Structure> shape =
            ChannelData.parseStructure(JSONObject.quote(structure.toString()));
        check("structure parses", shape.ok(), true);
        check("category count", shape.value.categories.size(), 1);
        check("tag count", shape.value.tags.size(), 1);
        check("filter count", shape.value.filters.size(), 1);
        check("search kind", shape.value.search.kind, ChannelData.Kind.SEARCH);
        check("search opener", shape.value.search.opener.candidates.get(0).name, "search-button");
        check("pagination kind", shape.value.pagination.kind, ChannelData.Kind.PAGINATION);

        JSONObject wrongKind = new JSONObject(structure.toString());
        wrongKind.put("tags", new JSONArray().put(operation(
            "category:wrong", "CATEGORY", "CLICK", locator("Popular"))));
        ChannelData.Result<ChannelData.Structure> rejected =
            ChannelData.parseStructure(JSONObject.quote(wrongKind.toString()));
        check("tag array rejects category kind", rejected.ok(), false);
    }
}
