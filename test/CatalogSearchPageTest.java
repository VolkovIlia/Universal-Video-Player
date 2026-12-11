package me.champdev.weblock;

import org.json.JSONArray;
import org.json.JSONObject;

public final class CatalogSearchPageTest {
    private static void check(String why, boolean pass) {
        if (!pass) throw new AssertionError(why);
    }

    private static CatalogSearchPage page(String type, int first, int count) {
        JSONArray metas = new JSONArray();
        for (int id = first; id < first + count; id++) {
            metas.put(new JSONObject().put("id", "tt" + id).put("name", "Title " + id));
        }
        return CatalogSearchPage.parse(new JSONObject().put("metas", metas).toString(), type);
    }

    private static void repeatedPagesIgnoreObjectFieldOrder() {
        // Aa and BB collide in org.json's JVM map, so reversing those keys changes its serialization.
        String first = "{\"metas\":[{\"id\":\"tt1\",\"name\":\"One\",\"Aa\":{\"Aa\":[1,2],\"BB\":true},\"BB\":null},"
            + "{\"id\":\"tt2\",\"name\":\"Two\"}]}";
        String reversed = "{\"metas\":[{\"name\":\"One\",\"id\":\"tt1\",\"BB\":null,\"Aa\":{\"BB\":true,\"Aa\":[1,2]}},"
            + "{\"name\":\"Two\",\"id\":\"tt2\"}]}";
        CatalogSearchPage.Results films = new CatalogSearchPage.Results("movie", "");
        films.accept(CatalogSearchPage.parse(first, "movie"));
        films.accept(CatalogSearchPage.parse(reversed, "movie"));
        check("object field order cannot disguise a repeated page",
            films.end && films.offset == 2 && films.titles.size() == 2);

        CatalogSearchPage.Results changed = new CatalogSearchPage.Results("movie", "");
        changed.accept(CatalogSearchPage.parse(first, "movie"));
        changed.accept(CatalogSearchPage.parse(reversed.replace("[1,2]", "[2,1]"), "movie"));
        check("an array order change is not an exact repeat", !changed.end && changed.offset == 4);
        changed.accept(CatalogSearchPage.parse(reversed.replace("\"Two\"", "\"Updated\""), "movie"));
        check("changed values with the same IDs are not an exact repeat", !changed.end && changed.offset == 6);
    }

    public static void main(String[] args) {
        CatalogSearchPage.Results films = new CatalogSearchPage.Results("movie", "Title");
        CatalogSearchPage.Results series = new CatalogSearchPage.Results("series", "Title");
        films.accept(page("movie", 1, 27));
        series.accept(CatalogSearchPage.parse(null, "series"));
        check("failure is independent of the movie offset", series.error != null && films.offset == 27);
        films.accept(page("movie", 27, 8));
        check("overlap does not reduce raw offset", films.offset == 35 && films.titles.size() == 34);
        check("last record retained", films.titles.get(33).id.equals("tt34"));
        films.accept(page("movie", 27, 8));
        check("a repeated page ends requests without dropping results", films.end && films.titles.size() == 34);
        series.accept(page("series", 1, 3));
        check("short first page doesn't imply end", !series.end && series.titles.size() == 3 && series.error == null);
        series.accept(CatalogSearchPage.parse("{\"metas\":[false,{}, {\"name\":\"Shown\",\"id\":\"tt4\"}]}", "series"));
        check("non-records still count in source offset", series.offset == 6 && series.titles.size() == 4);
        series.accept(CatalogSearchPage.parse("{\"metas\":{}}", "series"));
        check("broken metas can be retried at same position", series.error != null && series.offset == 6 && !series.end);
        series.accept(page("series", 100, 0));
        check("explicit empty page ends results", series.end && series.titles.get(3).series());
        check("query and Stremio extras stay separated", CatalogSearchPage.path("movie", "а & б", 27)
            .equals("/catalog/movie/top/search=%D0%B0%20%26%20%D0%B1&skip=27.json"));
        repeatedPagesIgnoreObjectFieldOrder();
        System.out.println("catalogue search pagination expectations pass");
    }
}
