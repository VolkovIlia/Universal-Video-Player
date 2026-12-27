package me.champdev.weblock;

import android.net.Uri;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The channels the viewer has opened, shared by the channel screen and Home. */
final class ChannelSites {
    private static final String RECENTS = "channelRecents";
    private static final String ADULT = "channelAdultHosts";
    private static final String CLEARED = "channelAdultClear";
    // Generic host words that mark an adult site even when it is not in any adult list.
    private static final String ADULT_WORDS = "porn|sex|xxx|fuck|pussy|nude|naked|erotic|hentai|milf|boobs|tits|anal|escort|jav|onlyfans|brazzers|xvideos|xnxx|xhamster|redtube|youporn|spankbang|eporner|chaturbate|stripchat|bongacams|cam4|livejasmin";
    private static final java.util.regex.Pattern ADULT_HOST = java.util.regex.Pattern.compile("(?:^|[.-])(?:" + ADULT_WORDS + ")(?:[.-]|$)|" + ADULT_WORDS);

    private ChannelSites() { }

    private static String hostKey(String url) {
        String normalized = SiteAddress.normalize(url);
        if (normalized == null) return null;
        String host = String.valueOf(Uri.parse(normalized).getHost()).toLowerCase(Locale.ROOT);
        return host.replaceFirst("^www\\.", "");
    }

    /** Every channel opened so far, newest first (18+ ones included). */
    static List<String> recentAll() {
        List<String> values = new ArrayList<>();
        Set<String> hosts = new HashSet<>();
        String saved = App.prefs.getString(RECENTS, "");
        for (String line : saved.split("\n")) {
            String normalized = SiteAddress.normalize(line);
            String host = normalized == null ? null : hostKey(normalized);
            if (host != null && hosts.add(host)) values.add(normalized);
            if (values.size() == 8) break;
        }
        return values;
    }

    /** The channels shown while 18+ is hidden leave out adult sites. */
    static List<String> recent() {
        List<String> values = recentAll();
        if (Iptv.adultShown()) return values;
        values.removeIf(ChannelSites::isAdult);
        return values;
    }

    static void remember(String url) {
        String normalized = SiteAddress.normalize(url);
        if (normalized == null) return;
        if (looksAdult(normalized)) markAdult(normalized);
        String host = hostKey(normalized);
        List<String> values = new ArrayList<>();
        values.add(normalized);
        for (String value : recentAll()) if (!host.equals(hostKey(value))) values.add(value);
        while (values.size() > 8) values.remove(values.size() - 1);
        App.prefs.edit().putString(RECENTS, android.text.TextUtils.join("\n", values)).apply();
    }

    /** Removes a channel from the recent list. */
    static void forget(String url) {
        String normalized = SiteAddress.normalize(url);
        String host = normalized == null ? null : hostKey(normalized);
        if (host == null) return;
        List<String> kept = new ArrayList<>();
        for (String value : recentAll()) if (!host.equals(hostKey(value))) kept.add(value);
        App.prefs.edit().putString(RECENTS, android.text.TextUtils.join("\n", kept)).apply();
    }

    private static Set<String> adultHosts() {
        return new HashSet<>(App.prefs.getStringSet(ADULT, Collections.emptySet()));
    }

    private static Set<String> clearedHosts() {
        return new HashSet<>(App.prefs.getStringSet(CLEARED, Collections.emptySet()));
    }

    /** Marks the channel's host as 18+ (a page's own rating meta or the viewer's choice). */
    static void markAdult(String url) {
        String host = hostKey(url);
        if (host == null) return;
        Set<String> all = adultHosts(), cleared = clearedHosts();
        boolean marked = all.add(host), restored = cleared.remove(host);
        if (marked || restored) {
            android.content.SharedPreferences.Editor editor = App.prefs.edit();
            if (marked) editor.putStringSet(ADULT, all);
            if (restored) editor.putStringSet(CLEARED, cleared);
            editor.apply();
        }
    }

    static void unmarkAdult(String url) {
        String host = hostKey(url);
        if (host == null) return;
        Set<String> all = adultHosts(), cleared = clearedHosts();
        boolean removed = all.remove(host), deferred = cleared.add(host);
        if (removed || deferred) {
            android.content.SharedPreferences.Editor editor = App.prefs.edit();
            if (removed) editor.putStringSet(ADULT, all);
            if (deferred) editor.putStringSet(CLEARED, cleared);
            editor.apply();
        }
    }

    /** Every channel/site the viewer can mark in Settings: recent channels plus any address already marked 18+. */
    static List<String> managedUrls() {
        List<String> values = new ArrayList<>(recentAll());
        Set<String> known = new HashSet<>();
        for (String value : values) {
            String host = hostKey(value);
            if (host != null) known.add(host);
        }
        for (String host : adultHosts()) {
            if (host != null && !host.isEmpty() && known.add(host.toLowerCase(Locale.ROOT))) {
                values.add("https://" + host + "/");
            }
        }
        return values;
    }

    static int markedCount() {
        int count = 0;
        for (String url : managedUrls()) if (isAdult(url)) count++;
        return count;
    }

    private static boolean looksAdult(String url) {
        if (Sites.adultSite(url)) return true;
        String host = hostKey(url);
        if (host == null) return false;
        if (adultHosts().contains(host)) return true;
        if (clearedHosts().contains(host)) return false;
        return ADULT_HOST.matcher(host).find();
    }

    /** Whether this channel address is 18+ content: a known adult site, an adult-sounding host, or marked by its page. */
    static boolean isAdult(String url) {
        return looksAdult(url);
    }
}
