package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Projection of a validated item for the cache and result store, not a discovery parser. */
final class ChannelItemJson {
    private ChannelItemJson() { }

    static JSONObject write(ChannelData.Item item) throws JSONException {
        return new JSONObject().put("localId", item.localId).put("id", item.id)
            .put("title", item.title).put("pageUrl", item.pageUrl).put("posterUrl", item.posterUrl)
            .put("description", item.description).put("durationSeconds", item.durationSeconds)
            .put("tags", new JSONArray(item.tags)).put("itemType", item.itemType.name())
            .put("ranks", item.fieldRanks).put("typeStrength", item.typeStrength);
    }

    static ChannelData.Item read(JSONObject json, String referer) {
        List<String> tags = new ArrayList<>();
        JSONArray array = json.optJSONArray("tags");
        for (int i = 0; array != null && i < array.length(); i++) tags.add(array.optString(i));
        ChannelData.Item item = new ChannelData.Item(json.optString("localId"), json.optString("id", null),
            json.optString("title"), json.optString("pageUrl"), json.optString("posterUrl", null),
            json.optLong("durationSeconds", -1), tags, ChannelData.ItemType.read(json.optString("itemType")), referer);
        item.description = json.optString("description", null);
        item.fieldRanks = json.optInt("ranks");
        item.typeStrength = json.optInt("typeStrength");
        return item;
    }
}
