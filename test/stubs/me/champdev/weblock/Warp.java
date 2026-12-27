package me.champdev.weblock;

final class Warp {
    static void whenSettled(Runnable r) { }

    static java.net.HttpURLConnection open(String url) throws java.io.IOException {
        throw new java.io.IOException("no network in tests");
    }

    static java.net.Proxy proxyFor(String host) { return java.net.Proxy.NO_PROXY; }

    static java.net.HttpURLConnection connect(String url, java.net.Proxy p, int connectMs, int readMs) throws java.io.IOException {
        throw new java.io.IOException("no network in tests");
    }
}
