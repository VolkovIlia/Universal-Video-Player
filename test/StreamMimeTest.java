package me.champdev.weblock;

/** The player receives the media type actually sniffed, including live FLV. */
public class StreamMimeTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    public static void main(String[] args) {
        check("HLS", Sniffer.mediaMime(new Sniffer.Hit("https://cdn.test/live/master.m3u8", false, null)),
            "application/x-mpegURL");
        check("DASH", Sniffer.mediaMime(new Sniffer.Hit("https://cdn.test/live/manifest.mpd", true, null)),
            "application/dash+xml");
        check("FLV", Sniffer.mediaMime(new Sniffer.Hit("https://cdn.test/live/channel.flv", false, null)),
            "video/x-flv");
        System.out.println(fails == 0 ? "all stream MIME expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
