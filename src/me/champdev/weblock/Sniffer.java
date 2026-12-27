package me.champdev.weblock;

import android.net.Uri;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Spots the video stream a page starts (HLS/DASH manifest, subtitle files) from the WebView's requests, so it can play natively. */
final class Sniffer {
    static final class Hit {
        final String url;
        final boolean dash;
        boolean master;
        final Map<String, String> headers;
        String audio = "";   // the language the page switched this stream to ("hi"), "" = none asked for
        Map<String, String> audios = Collections.emptyMap();   // a master playlist's sound tracks: name > language

        Hit(String url, boolean dash, Map<String, String> headers) {
            this.url = url;
            this.dash = dash;
            // by the file's name, not the whole address: a show called "MasterChef" in the folder made every quality a "master"
            String p = path(url);
            this.master = !dash && p.substring(p.lastIndexOf('/') + 1).contains("master");
            this.headers = headers == null ? Collections.emptyMap() : new HashMap<>(headers);
        }
    }

    private final List<Hit> manifests = new CopyOnWriteArrayList<>();
    private final List<String> subs = new CopyOnWriteArrayList<>();
    private final Runnable onSeen, onFound;
    private volatile boolean armed = true, pending;
    private volatile String handed = "";   // folder of the stream last given to the player
    private String key = "";
    // The stream being left behind when another episode is picked: its requests must not be mistaken for the new one
    private final List<String> stale = new CopyOnWriteArrayList<>();
    private volatile long staleAt;

    /** @param onSeen runs on the main thread when a stream first shows up; @param onFound runs there shortly after, to hand it over */
    Sniffer(Runnable onSeen, Runnable onFound) {
        this.onSeen = onSeen;
        this.onFound = onFound;
    }

    /**
     * A new page (host or path changed) starts over; the same page keeps what it has. Main thread.
     * After a hand-off the site's player is still alive while the next episode loads, so the stream just watched stays ignored until a different one shows up.
     */
    void page(String url) {
        String k = path(url);
        if (k.equals(key)) return;
        key = k;
        if (handed.isEmpty()) fresh(); else switching();
    }

    /** One dead stream (its signed address expired or was refused): forget just it, so the next one the page fetches is tried instead of this one again. */
    void drop(String url) {
        manifests.removeIf(h -> h.url.equals(url));
        if (last != null && last.url.equals(url)) last = null;
    }

    /** Forget what was seen and watch for the next stream (new page, or another server picked). */
    void fresh() {
        manifests.clear();
        since = 0;
        subs.clear();
        armed = true;
        handed = "";
    }

    /** Another episode is coming: forget the current stream but ignore it (its playlists, its folder) until a different one shows up. */
    void switching() {
        stale.clear();
        for (Hit h : manifests) stale.add(path(h.url));
        if (!handed.isEmpty()) stale.add(handed);
        staleAt = System.currentTimeMillis();
        fresh();
    }

    private boolean isStale(String url) {
        if (stale.isEmpty()) return false;
        if (System.currentTimeMillis() - staleAt > 90000) { stale.clear(); return false; }
        String p = path(url);
        for (String s : stale) {
            if (!s.endsWith("/")) { if (s.equals(p)) return true; }
            // a folder counts only when it is a directory or more below the host (a host root would block every stream there)
            else if (p.startsWith(s) && s.indexOf('/', s.indexOf("//") + 2) < s.length() - 1) return true;
        }
        return false;
    }

    /** This stream went to the player: stay quiet about it (and its own variants) until a different one shows up. */
    void handedOff(Hit h) {
        stale.clear();
        armed = false;
        handed = folder(h.url);
        since = manifests.size();
    }

    // How many streams were seen before the last hand-off: what the page starts after it (another episode picked on the page,
    // often from the same server folder) is what the AnantPlayer button means, not the episode handed over before (issue #39)
    private volatile int since;

    // Same host and one folder inside the other = the same stream's playlists; anything else is another server
    private static boolean related(String a, String b) {
        return a.startsWith(b) || b.startsWith(a);
    }

    static String folder(String url) {
        String p = path(url);
        return p.substring(0, p.lastIndexOf('/') + 1);
    }

    /** Any WebView thread. */
    // A site's own clip before the video (one site's 12 s "/promo/" bumper): never the stream to hand over
    static final java.util.regex.Pattern PROMO = java.util.regex.Pattern.compile("/(promo|promos|preroll|pre-roll|bumper|bumpers)/");

    void request(String url, Map<String, String> headers) {
        String p = path(url);
        boolean hls = p.endsWith(".m3u8"), dash = p.endsWith(".mpd"), flv = p.endsWith(".flv");   // FLV: live sports pages (mpegts.js)
        if (hls || dash || flv) manifest(url, dash, headers);
        else if (maybeMovie(p, headers) && probed.add(url)) App.io.execute(() -> { if (wholeMovie(url, headers)) manifest(url, false, headers); });
        else if ((p.endsWith(".vtt") || p.endsWith(".srt")) && subs.size() < 12 && !subs.contains(url)) subs.add(url);
    }

    /**
     * What a browser adds to a page's own request for a stream and the WebView does not report: where it comes from, seen from the
     * server. Some stream servers refuse (403) a request without it.
     */
    static Map<String, String> asPage(String url, Map<String, String> headers) {
        Map<String, String> out = new HashMap<>();
        if (headers != null) out.putAll(headers);
        String from = null;
        for (Map.Entry<String, String> h : out.entrySet())
            if (h.getKey().equalsIgnoreCase("Origin") || from == null && h.getKey().equalsIgnoreCase("Referer")) from = h.getValue();
        String a = from == null ? null : Uri.parse(from).getHost(), b = Uri.parse(url).getHost();
        if (a == null || b == null) return out;
        out.put("Sec-Fetch-Site", a.equals(b) ? "same-origin" : site(a).equals(site(b)) ? "same-site" : "cross-site");
        out.put("Sec-Fetch-Mode", "cors");
        out.put("Sec-Fetch-Dest", "empty");
        return out;
    }

    private static String site(String host) {
        String[] p = host.split("\\.");
        return p.length < 2 ? host : p[p.length - 2] + "." + p[p.length - 1];
    }

    static final java.util.regex.Pattern PICTURE = java.util.regex.Pattern.compile("(?i)\\.(png|jpe?g|gif|webp)$");

    /** An .mp4, or a whole film named like a picture (one site's ".png"): a page's video player asks for it in byte ranges, a picture never. */
    static boolean maybeMovie(String path, Map<String, String> headers) {
        if (path.endsWith(".mp4")) return true;
        if (headers == null || !PICTURE.matcher(path).find()) return false;
        for (String k : headers.keySet()) if ("range".equalsIgnoreCase(k)) return true;
        return false;
    }

    private final java.util.Set<String> probed = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    /**
     * Some servers give the page's player a plain MP4 (".../video.mp4"), so no playlist goes by to hand over. A whole movie
     * (over 100 MB, by the size its server reports) goes to the player; a short ad does not.
     */
    static boolean wholeMovie(String url, Map<String, String> headers) {
        try {
            java.net.HttpURLConnection c = Warp.connect(url, Warp.proxyFor(Uri.parse(url).getHost()), 8000, 8000);
            for (Map.Entry<String, String> h : asPage(url, headers).entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
            c.setRequestProperty("Range", "bytes=0-0");
            String range = c.getHeaderField("Content-Range");   // "bytes 0-0/1234567890"
            long size = range != null && range.contains("/") ? Long.parseLong(range.substring(range.lastIndexOf('/') + 1).trim()) : c.getContentLengthLong();
            c.disconnect();
            return size > 100_000_000L;
        } catch (Exception e) {
            return false;
        }
    }

    /** What the page calls its subtitle files ("English"), by address: the player names them so and reads their language from it. */
    final Map<String, String> subLabels = new java.util.concurrent.ConcurrentHashMap<>();

    /** A subtitle file the page's player has but did not download (frame.js reads it off the page). Any thread. */
    void subtitle(String url, String label) {
        if (!label.isEmpty()) subLabels.put(url, label);
        if (subs.size() < 12 && !subs.contains(url)) subs.add(url);
    }

    /**
     * A playlist that is one clip over and over (every piece the same address, not byte ranges of one file): what a site serves
     * stream grabbers instead of the film (an hour of "come to our site"). Never handed over.
     */
    static boolean decoy(String playlist) {
        if (!playlist.contains("#EXTINF") || playlist.contains("#EXT-X-BYTERANGE")) return false;
        java.util.Set<String> pieces = new java.util.HashSet<>();
        int n = 0;
        for (String line : playlist.split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            n++;
            pieces.add(line);
        }
        return n >= 3 && pieces.size() == 1;
    }

    private final Map<String, Boolean> decoys = new java.util.concurrent.ConcurrentHashMap<>();   // playlists read once each (live ones are asked for again every few seconds)

    // ---- a stream in pieces: one playlist per sound track and per picture size, listed in a master playlist ----

    /** A playlist that is only a piece of `whole`: a language's sound (`audio` its language), or a size's picture, often without sound (null). */
    static final class Part {
        final Hit whole;
        final String audio;
        volatile boolean asked;

        Part(Hit whole, String audio) { this.whole = whole; this.audio = audio; }
    }

    private final Map<String, Part> parts = new java.util.concurrent.ConcurrentHashMap<>();   // a piece's address > what it is a piece of
    private final Map<String, Hit> wholes = new java.util.concurrent.ConcurrentHashMap<>();   // a master playlist's address > it, with its sound tracks

    private static final java.util.regex.Pattern ATTR = java.util.regex.Pattern.compile("([A-Z0-9-]+)=(?:\"([^\"]*)\"|([^,]*))");

    /**
     * A master playlist was read: its pieces are known from here on. A page whose player changes language or quality asks only for the
     * new piece; handed over as it is, that played sound over a black picture, or a picture without sound.
     */
    void learn(String url, String base, String playlist, Map<String, String> headers) {
        if (!playlist.contains("#EXT-X-STREAM-INF")) return;
        if (parts.size() > 1000) { parts.clear(); wholes.clear(); }
        Hit whole = new Hit(url, false, headers);
        whole.master = true;
        whole.audios = new java.util.LinkedHashMap<>();
        boolean variant = false;
        for (String line : playlist.split("\n")) {
            line = line.trim();
            if (line.startsWith("#EXT-X-MEDIA:")) {
                Map<String, String> a = new HashMap<>();
                java.util.regex.Matcher m = ATTR.matcher(line.substring(line.indexOf(':') + 1));
                while (m.find()) a.put(m.group(1), m.group(2) != null ? m.group(2) : m.group(3));
                boolean sound = "AUDIO".equals(a.get("TYPE"));
                String lang = a.getOrDefault("LANGUAGE", "");
                if (sound && !lang.isEmpty()) whole.audios.put(a.getOrDefault("NAME", lang), lang);
                if (a.containsKey("URI")) part(base, a.get("URI"), new Part(whole, sound ? lang : null));
            } else if (line.startsWith("#EXT-X-STREAM-INF")) variant = true;
            else if (variant && !line.isEmpty() && !line.startsWith("#")) { variant = false; part(base, line, new Part(whole, null)); }
        }
        wholes.put(url, whole);
        manifests.removeIf(h -> parts.containsKey(h.url));   // a piece seen before its master was read
    }

    private void part(String base, String uri, Part p) {
        try { parts.put(new java.net.URL(new java.net.URL(base), uri).toString(), p); } catch (java.net.MalformedURLException ignored) { }
    }

    /** The language of the stream's own sound track the page calls `label` ("Hindi"), null when it has none: no need to press the page's button for it. */
    static String trackFor(Hit h, String label) {
        if (h != null) for (Map.Entry<String, String> a : h.audios.entrySet()) if (a.getKey().equalsIgnoreCase(label)) return a.getValue();
        return null;
    }

    /** Reads the start of a playlist the way the player would; false when it cannot be read (the player then finds out itself). */
    private boolean decoyAt(String url, Map<String, String> headers) {
        Boolean known = decoys.get(url);
        if (known != null) return known;
        boolean d = false;
        try {
            java.net.HttpURLConnection c = Warp.connect(url, Warp.proxyFor(Uri.parse(url).getHost()), 8000, 8000);
            for (Map.Entry<String, String> h : asPage(url, headers).entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
            byte[] buf = new byte[65536];
            int len = 0, r;
            try (java.io.InputStream in = c.getInputStream()) {
                while (len < buf.length && (r = in.read(buf, len, buf.length - len)) > 0) len += r;
            }
            String text = new String(buf, 0, len, java.nio.charset.StandardCharsets.UTF_8);
            d = decoy(text);
            if (!d) learn(url, c.getURL().toString(), text, headers);
        } catch (Exception ignored) { }
        decoys.put(url, d);
        return d;
    }

    /** A playlist the page downloaded under a URL with no .m3u8 in it (found by its first bytes). Any thread. */
    void manifest(String url, boolean dash, Map<String, String> headers) {
        if (PROMO.matcher(path(url)).find()) return;
        if (!dash && !decoys.containsKey(url)) {   // read it first, off the WebView's threads
            App.io.execute(() -> { if (!decoyAt(url, headers)) manifest(url, false, headers); else android.util.Log.i("sniffer", "decoy playlist skipped: " + url); });
            return;
        }
        if (Boolean.TRUE.equals(decoys.get(url))) return;
        String host = Uri.parse(url).getHost();
        if (host == null || AdBlock.blocked(host) || manifests.size() >= 20) return;
        Part part = parts.get(url);
        if (part == null) { offer(wholes.containsKey(url) ? wholes.get(url) : new Hit(url, dash, headers), false); return; }
        boolean switched = part.audio != null && !part.asked;   // a language not asked for until now: the page changed to it
        part.asked = true;
        Hit whole = new Hit(part.whole.url, false, part.whole.headers);
        whole.master = true;
        whole.audios = part.whole.audios;
        if (part.audio != null) whole.audio = part.audio;
        offer(whole, switched);
    }

    /** `switched`: the stream on now in another language, so it counts although the page is leaving it. */
    private void offer(Hit hit, boolean switched) {
        for (Hit h : manifests) if (h.url.equals(hit.url)) {
            if (switched && !armed) h.audio = hit.audio;   // changed on the page after the player had it (its own first language is not a pick)
            return;
        }
        last = hit;
        if (isStale(hit.url) && !switched) return;
        // After Back, a stream from somewhere else (the user picked another server on the page) goes native again
        if (!armed && !handed.isEmpty() && !related(handed, folder(hit.url))) fresh();
        manifests.add(hit);
        // Wait a moment: a master playlist usually follows the variant that was asked for first
        if (armed && !pending) {
            pending = true;
            App.main.post(onSeen);
            App.main.postDelayed(() -> {
                pending = false;
                if (armed) onFound.run();
            }, 700);
        }
    }

    boolean has() {
        return !manifests.isEmpty();
    }

    private volatile Hit last;   // the newest stream the page asked for, even one held back as the old one

    /** What the page plays right now, also when it was held back (a switch that did not happen): for the AnantPlayer button. */
    Hit lastSeen() {
        Hit b = best();
        return b != null ? b : last;
    }

    /** A switch that did not happen: the stream the page still plays is the one to hand over again. */
    void unswitch() {
        stale.clear();
        Hit h = last;
        fresh();
        if (h != null) offer(h, false);
    }

    /** HLS before DASH; among HLS the newest master playlist, else the first one asked for. */
    Hit best() {
        Hit first = null, master = null, dash = null;
        Hit[] all = manifests.toArray(new Hit[0]);   // a copy: the WebView's threads add to the list meanwhile
        for (int i = since < all.length ? since : 0; i < all.length; i++) {
            Hit h = all[i];
            if (h.dash) { if (dash == null) dash = h; continue; }
            if (first == null) first = h;
            if (h.master) master = h;
        }
        return master != null ? master : first != null ? first : dash;
    }

    List<String> subtitles() {
        return subs;
    }

    // A proxy carries the real address in its query (/proxy/hls?url=https%3A%2F%2Fcdn/.../master.m3u8): that address is the stream
    static final java.util.regex.Pattern CARRIED = java.util.regex.Pattern.compile("[?&][^=&]+=(https?(?::|%3A)[^&]+)", java.util.regex.Pattern.CASE_INSENSITIVE);

    static final java.util.regex.Pattern MEDIA = java.util.regex.Pattern.compile("(?i)\\.(m3u8|mpd|flv|vtt|srt)$");

    /** The MIME the native player needs: a DASH manifest, a live FLV, or an HLS playlist. */
    static String mediaMime(Hit hit) {
        if (hit.dash) return "application/dash+xml";
        return path(hit.url).endsWith(".flv") ? "video/x-flv" : "application/x-mpegURL";
    }

    static String path(String url) {
        java.util.regex.Matcher m = CARRIED.matcher(url);
        // not when the address itself is the stream (master.m3u8?ref=https://site): that query only says where it was asked from
        if (!MEDIA.matcher(plain(url)).find() && m.find()) {
            try {
                String inner = java.net.URLDecoder.decode(m.group(1), "UTF-8");
                if (inner.startsWith("http")) url = inner;
            } catch (Exception ignored) { }
        }
        return plain(url).toLowerCase(java.util.Locale.ROOT);
    }

    /** The address without its query and fragment. */
    static String plain(String url) {
        int q = url.length();
        for (char c : new char[]{'?', '#'}) {
            int i = url.indexOf(c);
            if (i >= 0 && i < q) q = i;
        }
        return url.substring(0, q);
    }
}
