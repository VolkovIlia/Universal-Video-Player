package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

/** Generic catalogs: two cards and links on a site's own subdomain are still channel items. */
public class GenericChannelDataTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    static JSONObject item(String title, String pageUrl, int groupSize) {
        return new JSONObject().put("pageUrl", pageUrl).put("title", title)
            .put("posterUrl", "https://fixture.test/poster/" + title + ".jpg")
            .put("durationSeconds", -1)
            .put("evidence", new JSONObject()
                .put("repeatedInGroup", groupSize >= 2).put("hasPoster", true)
                .put("hasTitle", true).put("hasLink", true).put("videoLikeUrl", false)
                .put("hasMediaMetadata", false).put("hasDuration", false)
                .put("adLike", false).put("navigationLike", false)
                .put("duplicate", false).put("invalidUrl", false)
                .put("groupSize", groupSize));
    }

    static String scan(String document, JSONObject... items) {
        JSONObject root = new JSONObject().put("url", document).put("items", new JSONArray());
        for (JSONObject item : items) root.getJSONArray("items").put(item);
        return JSONObject.quote(root.toString());
    }

    public static void main(String[] args) {
        ChannelData.Result<ChannelData.Scan> pair = ChannelData.parseScan(scan("https://fixture.test/",
            item("First", "https://fixture.test/t/one", 2),
            item("Second", "https://fixture.test/t/two", 2)));
        check("two generic cards are accepted", pair.ok() ? pair.value.items.size() : -1, 2);
        check("generic records without type evidence stay unknown", pair.value.items.get(0).itemType,
            ChannelData.ItemType.UNKNOWN);

        ChannelData.Result<ChannelData.Scan> subdomain = ChannelData.parseScan(scan("https://fixture.test/",
            item("Own subdomain", "https://media.fixture.test/t/one", 3)));
        check("own subdomain is accepted", subdomain.ok() ? subdomain.value.items.size() : -1, 1);

        ChannelData.Result<ChannelData.Scan> foreign = ChannelData.parseScan(scan("https://fixture.test/",
            item("Another site", "https://fixture.test.example/t/one", 3)));
        check("lookalike host is rejected", foreign.ok() && foreign.value.items.isEmpty(), true);

        JSONObject actionItem = item("1 / 5", "https://fixture.test/watch.html?id=1", 3);
        actionItem.getJSONObject("evidence").put("actionLike", true);
        ChannelData.Result<ChannelData.Scan> action = ChannelData.parseScan(scan("https://fixture.test/",
            actionItem, item("Real title", "https://fixture.test/t/two", 3)));
        check("a pager label is not a card", action.ok() ? action.value.items.size() : -1, 1);
        check("the real card remains", action.ok() ? action.value.items.get(0).title : "missing", "Real title");

        System.out.println(fails == 0 ? "all generic channel expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
