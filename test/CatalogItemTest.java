package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

/** Catalogue cards are kept as a separate item type through the strict scan parser. */
public class CatalogItemTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    static JSONObject item(String title, String pageUrl, boolean catalog) {
        return new JSONObject().put("pageUrl", pageUrl).put("title", title)
            .put("posterUrl", "https://fixture.test/" + title + ".jpg").put("durationSeconds", -1)
            .put("catalog", catalog)
            .put("evidence", new JSONObject().put("repeatedInGroup", true).put("hasPoster", true)
                .put("hasTitle", true).put("hasLink", true).put("videoLikeUrl", false)
                .put("hasMediaMetadata", false).put("hasDuration", false)
                .put("adLike", false).put("navigationLike", false).put("duplicate", false)
                .put("invalidUrl", false).put("groupSize", 3));
    }

    public static void main(String[] args) {
        JSONObject root = new JSONObject().put("url", "https://fixture.test/").put("items", new JSONArray()
            .put(item("Model", "https://fixture.test/model/one", true))
            .put(item("Video", "https://fixture.test/watch/two", false)));
        ChannelData.Result<ChannelData.Scan> parsed = ChannelData.parseScan(JSONObject.quote(root.toString()));
        check("scan parses", parsed.ok(), true);
        check("catalogue survives", parsed.ok() ? parsed.value.items.get(0).catalog : false, true);
        check("video stays video", parsed.ok() ? parsed.value.items.get(1).catalog : true, false);
        System.out.println(fails == 0 ? "all catalog item expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
