package me.champdev.weblock;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The scripts the app runs inside pages (frame.js, roles.js, spatnav.js, autosearch.js). The app carries none: an added index names
 * the address they live at ({"scripts": "https://.../"}), and they are downloaded at every start and every 6 hours, then cached
 * in filesDir/scripts. Until they have arrived once, pages open without them.
 */
final class Scripts {
    static final String[] NAMES = {"frame.js", "roles.js", "spatnav.js", "autosearch.js"};
    static final long REFRESH = 6L * 3600 * 1000;
    private static long askedAt = -REFRESH;   // when this process last looked (uptime); the first look is at start

    static File file(String name) {
        return new File(new File(App.app.getFilesDir(), "scripts"), name);
    }

    /** A script's text, "" while it has not been downloaded. */
    static String get(String name) {
        return Sources.read(file(name));
    }

    static boolean ready() {
        for (String n : NAMES) if (!file(n).exists()) return false;
        return true;
    }

    /**
     * The address the scripts are kept at (with the closing slash), as the built-in index names it; "" when that index is not added.
     * Only that one: a script runs inside every page with the app's bridge, so an index someone else wrote may list sources, not code.
     */
    static String base() {
        if (!Sources.indexes().contains(Sources.INDEX)) return "";
        try {
            String b = new JSONObject(Sources.read(Sources.indexFile(Sources.INDEX))).optString("scripts").trim();
            return b.matches("(?i)https://.+") ? (b.endsWith("/") ? b : b + "/") : "";
        } catch (JSONException e) {
            return "";
        }
    }

    /** Time to look again: at the app's start, then 6 hours after the last look (5 minutes while some script is still missing). */
    static synchronized boolean due() {
        long t = android.os.SystemClock.uptimeMillis();
        if (t - askedAt < (ready() ? REFRESH : 300_000L)) return false;
        askedAt = t;
        return !base().isEmpty();
    }

    private static final Object refreshing = new Object();   // not the class lock: due() runs on the main thread and must not wait for a download

    /** Downloads every script; true when all of them are on disk after this. A page's error answer never replaces a good copy. Off the main thread. */
    static boolean refresh() {
        synchronized (refreshing) { return download(); }   // one at a time: Home and a page can both ask, and they would share the .tmp files
    }

    private static boolean download() {
        // A scripts/keep file keeps the scripts on disk as they are: a frame.js under test, put there with run-as on a debuggable
        // build, which a normal build installed over it keeps using (it starts much faster). Nothing else ever writes that file.
        // It goes once the published scripts are the same as the kept ones: the test is out, updates come down again
        boolean keep = file("keep").exists(), published = true;
        String base = base();
        if (base.isEmpty()) return keep && ready();
        File dir = file("x").getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        for (String n : NAMES) {
            try {
                String text = Iptv.download(base + n);
                if (keep) { published &= text.equals(get(n)); continue; }
                if (text.trim().isEmpty() || text.trim().startsWith("<") || text.equals(get(n))) continue;
                File tmp = new File(dir, n + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
                tmp.renameTo(file(n));
            } catch (IOException e) {
                published = false;
            }
        }
        if (keep && published) file("keep").delete();
        return ready();
    }
}
