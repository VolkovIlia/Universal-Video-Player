package me.champdev.weblock;

/** Learned catalogue routes are stable across ids and page addresses. */
public class CatalogRouteTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    public static void main(String[] args) {
        check("model route", ChannelCatalogTypes.route("https://site.test/model/one"),
            "https://site.test|model|one");
        check("numeric id folded", ChannelCatalogTypes.route("https://site.test/genres/42/titles"),
            "https://site.test|genres|*");
        check("root has no route", ChannelCatalogTypes.route("https://site.test/"), null);
        System.out.println(fails == 0 ? "all catalog route expectations pass" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
