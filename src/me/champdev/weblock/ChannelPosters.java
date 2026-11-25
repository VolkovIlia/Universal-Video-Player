package me.champdev.weblock;

import android.net.Uri;
import android.view.View;
import android.widget.ImageView;

/** Poster fetches for channel cards: the site's cookies and referer are required by several CDNs. */
final class ChannelPosters {
    private ChannelPosters() { }

    static void load(ImageView image, View placeholder, String url, int width, String referer) {
        if (url == null || url.isEmpty()) return;
        String key = url + "@" + width;
        image.setTag(key);
        android.graphics.Bitmap cached = Home.images.get(key);
        if (cached != null) {
            image.setImageBitmap(cached);
            placeholder.setVisibility(View.GONE);
            return;
        }
        Home.imagePool.execute(() -> {
            android.graphics.Bitmap bitmap = fetch(url, width, referer);
            if (bitmap == null) return;
            Home.images.put(key, bitmap);
            App.main.post(() -> {
                if (!key.equals(image.getTag())) return;
                image.setImageBitmap(bitmap);
                placeholder.setVisibility(View.GONE);
            });
        });
    }

    private static android.graphics.Bitmap fetch(String url, int width, String referer) {
        java.net.HttpURLConnection connection = null;
        try {
            connection = Warp.open(url);
            connection.setRequestProperty("Referer", referer == null ? url : referer);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
            String cookie = android.webkit.CookieManager.getInstance().getCookie(url);
            if (cookie != null) connection.setRequestProperty("Cookie", cookie);
            byte[] bytes;
            try (java.io.InputStream in = connection.getInputStream();
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int read; (read = in.read(buffer)) >= 0; ) out.write(buffer, 0, read);
                bytes = out.toByteArray();
            }
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int sample = 1;
            while (bounds.outWidth > 0 && bounds.outWidth / (sample * 2) >= width) sample *= 2;
            android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
            options.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
