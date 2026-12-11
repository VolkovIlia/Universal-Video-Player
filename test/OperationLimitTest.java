package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

/** A site with many categories and filters keeps every operation, not just the first screenful. */
public class OperationLimitTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    static JSONArray operations(String prefix, String kind, int count) throws Exception {
        JSONArray out = new JSONArray();
        for (int i = 0; i < count; i++) {
            JSONArray candidates = new JSONArray().put(new JSONObject().put("name", prefix + i));
            out.put(new JSONObject().put("id", prefix + ":" + i).put("kind", kind)
                .put("interaction", "CLICK").put("timeoutMs", 90000).put("label", prefix + " " + i)
                .put("locator", new JSONObject().put("candidates", candidates)));
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        JSONObject root = new JSONObject().put("url", "https://fixture.test/")
            .put("categories", operations("Category", "CATEGORY", 150))
            .put("tags", operations("Tag", "TAG", 150))
            .put("filters", operations("Filter", "FILTER", 150));
        root.getJSONArray("filters").getJSONObject(0).put("interaction", "SELECT").put("value", "action");
        root.getJSONArray("filters").getJSONObject(1).put("interaction", "SELECT").put("value", "");
        ChannelData.Result<ChannelData.Structure> parsed =
            ChannelData.parseStructure(JSONObject.quote(root.toString()));
        check("structure parses", parsed.ok(), true);
        check("all categories", parsed.ok() ? parsed.value.categories.size() : -1, 150);
        check("all tags", parsed.ok() ? parsed.value.tags.size() : -1, 150);
        check("all filters", parsed.ok() ? parsed.value.filters.size() : -1, 150);
        check("filter value", parsed.ok() ? parsed.value.filters.get(0).value : "missing", "action");
        check("empty option value is not a missing value",
            parsed.ok() ? parsed.value.filters.get(1).value : "missing", "");
        System.out.println(fails == 0 ? "all operation limit expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
