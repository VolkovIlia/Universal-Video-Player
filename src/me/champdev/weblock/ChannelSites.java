package me.champdev.weblock;

import java.util.ArrayList;
import java.util.List;

/** The channels the viewer has opened, shared by the channel screen and Home. */
final class ChannelSites {
    private static final String RECENTS = "channelRecents";

    private ChannelSites() { }

    static List<String> recent() {
        List<String> values = new ArrayList<>();
        String saved = App.prefs.getString(RECENTS, "");
        for (String line : saved.split("\n")) {
            String normalized = SiteAddress.normalize(line);
            if (normalized != null && !values.contains(normalized)) values.add(normalized);
            if (values.size() == 8) break;
        }
        if (values.isEmpty()) {
            values.add("https://pornhub.com/");
            values.add("https://sxyprn.net/");
        }
        return values;
    }

    static void remember(String url) {
        String normalized = SiteAddress.normalize(url);
        if (normalized == null) return;
        List<String> values = new ArrayList<>();
        values.add(normalized);
        for (String value : recent()) if (!value.equals(normalized)) values.add(value);
        while (values.size() > 8) values.remove(values.size() - 1);
        App.prefs.edit().putString(RECENTS, android.text.TextUtils.join("\n", values)).apply();
    }
}
