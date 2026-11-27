package me.champdev.weblock;

import java.util.HashMap;
import java.util.Map;

/** The native player gets the page as Referer and, for cross-origin CDNs, the page's Origin. */
public class StreamHeadersTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    public static void main(String[] args) {
        Map<String, String> observed = new HashMap<>();
        observed.put("REFERER", "https://site.test/watch/1");
        Map<String, String> h = StreamHeaders.of("UA", observed,
            "https://cdn.other.test/master.m3u8", "https://site.test/fallback");
        check("observed referer wins", h.get("Referer"), "https://site.test/watch/1");
        check("cross-origin Origin", h.get("Origin"), "https://site.test");
        check("user agent", h.get("User-Agent"), "UA");
        Map<String, String> same = StreamHeaders.of("UA", null,
            "https://site.test/master.m3u8", "https://site.test/page");
        check("page referer fallback", same.get("Referer"), "https://site.test/page");
        check("same site has no Origin", same.get("Origin"), null);
        System.out.println(fails == 0 ? "all stream header expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
