package me.champdev.weblock;

public class SiteAddressTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    public static void main(String[] args) {
        check("bare pornhub host", SiteAddress.normalize("pornhub.com"), "https://pornhub.com/");
        check("bare sxyprn host", SiteAddress.normalize(" sxyprn.net "), "https://sxyprn.net/");
        check("existing https", SiteAddress.normalize("HTTPS://Pornhub.com"), "https://pornhub.com/");
        check("deep link", SiteAddress.normalize("sxyprn.net/post/abcdef12/?x=1#top"),
            "https://sxyprn.net/post/abcdef12/?x=1");
        check("http retained", SiteAddress.normalize("http://example.com:8080/a"),
            "http://example.com:8080/a");
        check("origin", SiteAddress.origin("https://example.com:8443/a?q=1"),
            "https://example.com:8443");
        check("blank rejected", SiteAddress.normalize(" "), null);
        check("script rejected", SiteAddress.normalize("javascript:alert(1)"), null);
        check("credentials rejected", SiteAddress.normalize("https://u:p@example.com"), null);
        check("spaces rejected", SiteAddress.normalize("not a site"), null);
        check("missing host rejected", SiteAddress.normalize("https:///path"), null);
        System.out.println(fails == 0 ? "all site address expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
