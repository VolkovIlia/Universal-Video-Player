package me.champdev.weblock;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;

/** This transport accepts GitHub's HTTPS release CDN redirects, not arbitrary download origins. */
final class ForkReleaseTransport {
    private ForkReleaseTransport() { }

    static ForkRelease.Page fetch(String url) throws IOException {
        String endpoint = App.app.getString(R.string.qa_endpoint);
        String target = endpoint.isEmpty() ? url : endpoint + "/qa-releases?" + URI.create(url).getRawQuery();
        try { return fetchPage(target, Proxy.NO_PROXY); }
        catch (IOException direct) {
            Proxy proxy = Warp.appProxy();
            if (!endpoint.isEmpty() || proxy == Proxy.NO_PROXY) throw direct;
            return fetchPage(target, proxy);
        }
    }

    private static ForkRelease.Page fetchPage(String target, Proxy proxy) throws IOException {
        HttpURLConnection connection = connect(target, proxy, 20000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            requireSuccess(connection);
            return new ForkRelease.Page(Sites.readAll(connection.getInputStream()), connection.getHeaderField("Link"));
        } finally { connection.disconnect(); }
    }

    static HttpURLConnection download(ForkRelease release) throws IOException {
        String endpoint = App.app.getString(R.string.qa_endpoint);
        String url = release.url;
        if (!endpoint.isEmpty()) {
            int slash = url.lastIndexOf('/');
            HttpURLConnection fixture = connect(endpoint + "/qa-apk" + url.substring(slash), Proxy.NO_PROXY, 60000);
            try { requireSuccess(fixture); return fixture; }
            catch (IOException error) { fixture.disconnect(); throw error; }
        }
        Proxy proxy = Warp.appProxy();
        for (int attempt = 0; attempt < 6; attempt++) {
            if (!ForkRelease.cdn(url)) throw new IOException("Untrusted GitHub download redirect");
            HttpURLConnection connection = connect(url, proxy, 60000);
            try {
                int status = connection.getResponseCode();
                if (status == HttpURLConnection.HTTP_OK) return connection;
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                    throw new IOException("HTTP " + status);
                }
                String location = connection.getHeaderField("Location");
                if (location == null) throw new IOException("GitHub redirect has no destination");
                url = URI.create(url).resolve(location).toString();
            } catch (IOException | RuntimeException error) {
                connection.disconnect();
                throw error;
            }
            connection.disconnect();
        }
        throw new IOException("Too many GitHub download redirects");
    }

    private static HttpURLConnection connect(String url, Proxy proxy, int timeout) throws IOException {
        HttpURLConnection connection = Warp.connect(url, proxy, 6000, timeout);
        connection.setInstanceFollowRedirects(false);
        return connection;
    }

    private static void requireSuccess(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + status);
    }
}
