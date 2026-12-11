package me.champdev.weblock;

/** A declared page player's URL, external fallback and direct quality list. */
public class ChannelMediaTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    public static void main(String[] args) {
        ChannelMedia many = ChannelMedia.parse("{\"url\":\"https://cdn.test/720/master.m3u8\","
            + "\"mime\":\"application/x-mpegURL\",\"qualities\":["
            + "{\"label\":\"1080p\",\"url\":\"https://cdn.test/1080/master.m3u8\"},"
            + "{\"label\":\"720p\",\"url\":\"https://cdn.test/720/master.m3u8\"}]}");
        check("declared URL", many != null ? many.url : "null", "https://cdn.test/720/master.m3u8");
        check("multiple qualities", many != null && many.multipleQualities(), true);
        ChannelMedia external = ChannelMedia.parse("{\"external\":\"https://player.test/embed/1\"}");
        check("external page", external != null ? external.external : "null", "https://player.test/embed/1");
        check("invalid URL", ChannelMedia.parse("{\"url\":\"javascript:alert(1)\"}"), null);
        check("broken JSON", ChannelMedia.parse("{"), null);
        System.out.println(fails == 0 ? "all channel media expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
