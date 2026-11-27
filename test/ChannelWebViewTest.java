// javac -nowarn -cp "build/classes:$SDK/platforms/android-34/android.jar" -d /tmp/channelwebview test/ChannelWebViewTest.java && java -cp "/tmp/channelwebview:build/classes:$SDK/platforms/android-34/android.jar" me.champdev.weblock.ChannelWebViewTest
package me.champdev.weblock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/** A slow video page must not be reported as missing just because the search has run for a while. */
public class ChannelWebViewTest {
    static int fails;

    static void check(String name, Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + name + ": got " + got + " want " + want);
        }
    }

    static final class Recorder implements ChannelWebView.Listener {
        int errors;

        @Override public void onLoading(String message) { }
        @Override public void onChannel(ChannelData.Scan scan, ChannelData.Structure structure, boolean append) { }
        @Override public void onStructureChanged() { }
        @Override public void onPaginationLoading() { }
        @Override public void onPaginationEnd() { }
        @Override public void onPaginationError(String message) { }
        @Override public void onVideo(String url, boolean dash, String mime, Map<String, String> headers,
                                      String title, List<String> subtitles, String qualities) { }
        @Override public void onChannelError(String message) { errors++; }
    }

    public static void main(String[] args) throws Exception {
        longSlowPage();
        if (fails != 0) {
            System.out.println(fails + " failed");
            System.exit(1);
        }
        System.out.println("OK");
    }

    static void longSlowPage() throws Exception {
        Recorder out = new Recorder();
        ChannelWebView view = unfinishedView(out, 45);
        Method retry = ChannelWebView.class.getDeclaredMethod("retryVideo");
        retry.setAccessible(true);
        retry.invoke(view);
        check("error after the old 45-poll deadline", out.errors, 0);
    }

    /** A half-built view whose retry cannot reach the WebView, so the test sees only the retry decision. */
    static ChannelWebView unfinishedView(Recorder out, int attempts) throws Exception {
        Field unsafeField = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Class<?> unsafeClass = unsafe.getClass();
        ChannelWebView view = (ChannelWebView) unsafeClass.getMethod("allocateInstance", Class.class)
            .invoke(unsafe, ChannelWebView.class);
        set(view, "listener", out);
        set(view, "videoAttempts", attempts);
        set(view, "captureQueued", true);
        return view;
    }

    static void set(Object target, String name, Object value) throws Exception {
        Field field = ChannelWebView.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
