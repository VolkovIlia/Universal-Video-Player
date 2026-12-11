package me.champdev.weblock;

import android.content.Intent;

import java.nio.charset.StandardCharsets;

final class SiteVideoContext {
    enum Action { PLAY, BROWSE, SEARCH }

    final String entry, item;
    final ChannelDetail detail;

    private SiteVideoContext(String entry, String item, ChannelDetail detail) {
        this.entry = entry; this.item = item; this.detail = detail;
    }

    static SiteVideoContext read(Intent intent) {
        String entry = SiteAddress.normalize(intent.getStringExtra("siteEntryUrl"));
        String item = ChannelDetail.trusted(intent.getStringExtra("siteItemUrl"), entry);
        if (entry == null || item == null) return null;
        return new SiteVideoContext(entry, item, ChannelDetail.parse(intent.getStringExtra("siteDetail"), entry, item));
    }

    static Intent attach(Intent target, String entry, String item, String snapshot) {
        String page = ChannelDetail.trusted(item, entry);
        if (page == null) return target;
        target.putExtra("siteEntryUrl", entry).putExtra("siteItemUrl", page);
        if (snapshot != null && snapshot.getBytes(StandardCharsets.UTF_8).length <= ChannelDetail.MAX_BYTES &&
            ChannelDetail.parse(snapshot, entry, page) != null) target.putExtra("siteDetail", snapshot);
        return target;
    }

    static Action metadataAction(ChannelDetail detail, ChannelDetail.Link link) {
        if (link.url != null) return Action.BROWSE;
        return detail.canSearch ? Action.SEARCH : null;
    }

    static final class Choice {
        final Action action;
        final String label, url;
        Choice(Action action, String label, String url) { this.action = action; this.label = label; this.url = url; }
    }

    static Choice choice(Intent data, String entry, String original) {
        if (data == null || original == null || !original.equals(ChannelItems.key(data.getStringExtra("siteItemUrl")))) return null;
        String action = data.getStringExtra("siteAction");
        String label = data.getStringExtra("label");
        if (label == null || label.trim().isEmpty() || label.length() > 300) return null;
        if (Action.SEARCH.name().equals(action) && !data.hasExtra("url")) return new Choice(Action.SEARCH, label, null);
        String url = ChannelDetail.trustedAction(data.getStringExtra("url"), entry);
        if (url == null) return null;
        if (Action.PLAY.name().equals(action) && !url.equals(original)) return new Choice(Action.PLAY, label, url);
        if (Action.BROWSE.name().equals(action)) return new Choice(Action.BROWSE, label, url);
        return null;
    }

    Intent result(Action action, String label, String url) {
        Intent result = new Intent().putExtra("siteAction", action.name()).putExtra("siteItemUrl", item).putExtra("label", label);
        return url == null ? result : result.putExtra("url", url);
    }
}
