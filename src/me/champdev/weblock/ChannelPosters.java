package me.champdev.weblock;

import android.view.View;
import android.widget.ImageView;

import java.net.Proxy;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Poster fetches for channel cards: the site's cookies and referer are required by several CDNs. */
final class ChannelPosters {
    private static final Map<String, Long> failed = new ConcurrentHashMap<>();
    private static final long RETRY_MS = 5 * 60 * 1000L;

    private ChannelPosters() { }

    static void load(ImageView image, View placeholder, String url, int width, String referer) {
        if (url == null || url.isEmpty()) {
            image.setTag(null);
            image.setImageDrawable(null);
            placeholder.setVisibility(View.VISIBLE);
            return;
        }
        String key = url + "@" + width;
        if (key.equals(image.getTag())) return;
        image.setTag(key);
        image.setImageDrawable(null);
        placeholder.setVisibility(View.VISIBLE);
        android.graphics.Bitmap cached = Home.images.get(key);
        if (cached != null) {
            image.setImageBitmap(cached);
            placeholder.setVisibility(View.GONE);
            return;
        }
        Long failedAt = failed.get(url);
        if (failedAt != null && System.currentTimeMillis() - failedAt < RETRY_MS) return;
        Home.imagePool.execute(() -> {
            android.graphics.Bitmap bitmap = fetch(url, width, referer);
            if (bitmap == null) {
                failed.put(url, System.currentTimeMillis());
                return;
            }
            failed.remove(url);
            Home.images.put(key, bitmap);
            App.main.post(() -> {
                if (!key.equals(image.getTag())) return;
                image.setImageBitmap(bitmap);
                placeholder.setVisibility(View.GONE);
            });
        });
    }

    private static android.graphics.Bitmap fetch(String url, int width, String referer) {
        byte[] bytes = download(url, referer, false);
        if (bytes == null && Warp.state == Warp.State.ON) bytes = download(url, referer, true);
        if (bytes == null || bytes.length == 0) return null;
        android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int sample = 1;
        while (bounds.outWidth > 0 && bounds.outWidth / (sample * 2) >= width) sample *= 2;
        android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
        options.inSampleSize = sample;
        return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private static byte[] download(String url, String referer, boolean throughWarp) {
        java.net.HttpURLConnection connection = null;
        try {
            connection = throughWarp ? Warp.open(url)
                : Warp.connect(url, Proxy.NO_PROXY, 12000, 25000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Referer", referer == null ? url : referer);
            connection.setRequestProperty("Accept", "image/webp,image/*,*/*;q=0.8");
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
            String pageOrigin = SiteAddress.origin(referer == null ? url : referer), imageOrigin = SiteAddress.origin(url);
            if (pageOrigin != null && imageOrigin != null && !pageOrigin.equals(imageOrigin))
                connection.setRequestProperty("Origin", pageOrigin);
            String cookie = android.webkit.CookieManager.getInstance().getCookie(url);
            if (cookie != null) connection.setRequestProperty("Cookie", cookie);
            try (java.io.InputStream in = connection.getInputStream();
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int read; (read = in.read(buffer)) >= 0; ) out.write(buffer, 0, read);
                return out.toByteArray();
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
