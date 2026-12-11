package me.champdev.weblock;

/** A confirmed type applies only to the same URL, including its identity query. */
public class CatalogRouteTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    public static void main(String[] args) {
        check("normalized exact URL", ChannelCatalogTypes.route("https://SITE.test/item.php?id=42#top"),
            "https://site.test/item.php?id=42");
        check("other query is independent", ChannelCatalogTypes.route("https://site.test/item.php?id=43"),
            "https://site.test/item.php?id=43");
        check("full numeric path is kept", ChannelCatalogTypes.route("https://site.test/genres/42/titles"),
            "https://site.test/genres/42/titles");
        check("non-web URL rejected", ChannelCatalogTypes.route("file:///site/test"), null);
        System.out.println(fails == 0 ? "all catalog route expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
