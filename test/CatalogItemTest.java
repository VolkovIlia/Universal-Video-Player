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

    static JSONObject item(String title, String pageUrl, String itemType) {
        return new JSONObject().put("pageUrl", pageUrl).put("title", title)
            .put("posterUrl", "https://fixture.test/" + title + ".jpg").put("durationSeconds", -1)
            .put("itemType", itemType)
            .put("evidence", new JSONObject().put("repeatedInGroup", true).put("hasPoster", true)
                .put("hasTitle", true).put("hasLink", true).put("videoLikeUrl", false)
                .put("hasMediaMetadata", false).put("hasDuration", false)
                .put("adLike", false).put("navigationLike", false).put("duplicate", false)
                .put("invalidUrl", false).put("groupSize", 3));
    }

    public static void main(String[] args) {
        JSONObject root = new JSONObject().put("url", "https://fixture.test/").put("items", new JSONArray()
            .put(item("Model", "https://fixture.test/show.php?id=1", "CATALOG"))
            .put(item("Video", "https://fixture.test/show.php?id=2", "VIDEO"))
            .put(item("Other", "https://fixture.test/shorties", "UNKNOWN")));
        ChannelData.Result<ChannelData.Scan> parsed = ChannelData.parseScan(JSONObject.quote(root.toString()));
        check("scan parses", parsed.ok(), true);
        check("catalogue survives", parsed.ok() ? parsed.value.items.get(0).itemType : null, "CATALOG");
        check("video stays video", parsed.ok() ? parsed.value.items.get(1).itemType : null, "VIDEO");
        check("ambiguous link is kept", parsed.ok() ? parsed.value.items.get(2).itemType : null, "UNKNOWN");
        System.out.println(fails == 0 ? "all catalog item expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
