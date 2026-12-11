package me.champdev.weblock;

import android.webkit.ValueCallback;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A related-action scan may see previously shown cards before reaching the newly added ones. */
public final class SiteVideoReaderTest {
    private static final String ENTRY = "https://site.test/", PAGE = ENTRY + "watch/a";
    private static final String OLD = ENTRY + "watch/b", FRESH = ENTRY + "watch/c";

    public static void main(String[] args) throws Exception {
        Browser browser = allocate(Browser.class);
        List<String> shown = new ArrayList<>();
        SiteVideoReader reader = reader(browser, shown);
        JSONObject oldSlice = slice(OLD, "remaining-old-cursor");
        ChannelDetail old = ChannelDetail.parse(oldSlice.toString(), ENTRY, PAGE);
        set(reader, "next", old.relatedAction);
        Method receive = SiteVideoReader.class.getDeclaredMethod("receive", int.class, ChannelDetail.class, boolean.class);
        receive.setAccessible(true);
        receive.invoke(reader, 0, old, true);

        check(reader.loading() && shown.isEmpty(), "duplicate slice resolved the pending action before it reached new cards");
        reader.more();
        check(browser.drain != null, "duplicate slice did not schedule its continuation");
        browser.reply = JSONObject.quote(slice(FRESH, null).toString());
        browser.drain.run();
        check(!reader.loading() && shown.equals(List.of(FRESH)), "action did not resolve with the new card");
        System.out.println("related action drains duplicate slices before publishing new cards");
    }

    private static JSONObject slice(String url, String cursor) {
        JSONObject locator = new JSONObject().put("candidates", new JSONArray().put(new JSONObject().put("id", "more")));
        JSONObject action = new JSONObject().put("id", "more").put("kind", "PAGINATION")
            .put("interaction", "CLICK").put("locator", locator);
        JSONObject card = new JSONObject().put("title", "Video").put("pageUrl", url).put("itemType", "VIDEO");
        return new JSONObject().put("pageUrl", PAGE).put("relatedAction", action).put("relatedCursor", cursor)
            .put("related", new JSONArray().put(card)).put("links", new JSONArray());
    }

    private static SiteVideoReader reader(Browser browser, List<String> shown) throws Exception {
        SiteVideoReader reader = allocate(SiteVideoReader.class);
        var context = SiteVideoContext.class.getDeclaredConstructor(String.class, String.class, ChannelDetail.class);
        context.setAccessible(true);
        set(reader, "context", context.newInstance(ENTRY, PAGE, null));
        set(reader, "current", PAGE);
        set(reader, "web", browser);
        set(reader, "scripts", allocate(ChannelScripts.class));
        set(reader, "seen", new HashSet<>(Set.of(OLD)));
        set(reader, "visited", new HashSet<String>());
        set(reader, "loading", true);
        set(reader, "advancing", true);
        set(reader, "listener", new SiteVideoReader.Listener() {
            @Override public void received(ChannelDetail detail, boolean more) {
                for (ChannelDetail.Related item : detail.related) shown.add(item.pageUrl);
            }
            @Override public void error() { throw new AssertionError("reader rejected the fixture"); }
        });
        return reader;
    }

    private static final class Browser extends WebView {
        Runnable drain;
        String reply;
        private Browser() { super(null); }
        @Override public boolean postDelayed(Runnable task, long delay) { drain = task; return true; }
        @Override public boolean removeCallbacks(Runnable task) { return true; }
        @Override public void evaluateJavascript(String script, ValueCallback<String> callback) {
            callback.onReceiveValue(reply);
        }
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Field field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        return type.cast(unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, type));
    }

    private static void set(SiteVideoReader reader, String name, Object value) throws Exception {
        Field field = SiteVideoReader.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(reader, value);
    }

    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }
}
