package me.champdev.weblock;

import java.util.List;

/** Direct variant lists keep every quality, reject junk and infer the media type. */
public class QualityOptionTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    public static void main(String[] args) {
        String json = "[{\"label\":\"1080p\",\"url\":\"https://cdn.test/1080/master.m3u8\",\"mime\":\"application/x-mpegURL\"},"
            + "{\"label\":\"720p\",\"url\":\"https://cdn.test/720/master.m3u8\"},"
            + "{\"label\":\"duplicate\",\"url\":\"https://cdn.test/720/master.m3u8\"},"
            + "{\"label\":\"bad\",\"url\":\"javascript:alert(1)\"},"
            + "{\"label\":\"\",\"url\":\"https://cdn.test/video.mp4\",\"mime\":\"\"}]";
        List<QualityOption> list = QualityOption.parse(json);
        check("valid direct qualities", list.size(), 3);
        check("first label", list.get(0).label, "1080p");
        check("inferred HLS mime", list.get(1).mime, "application/x-mpegURL");
        check("inferred MP4 mime", list.get(2).mime, "video/mp4");
        check("fallback label", list.get(2).label, "Quality 3");
        check("empty input", QualityOption.parse("").size(), 0);
        check("broken input", QualityOption.parse("{").size(), 0);
        System.out.println(fails == 0 ? "all quality option expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
