package me.champdev.weblock;

/** A blocked document is neither an empty query nor a failed card classifier. */
final class ChannelAccess {
    private ChannelAccess() { }

    /** Keeps only the signals the page scanner can raise: AGE, REGION, LOGIN, BLOCKED. */
    static String barrier(String signal) {
        if ("AGE".equals(signal) || "REGION".equals(signal) || "LOGIN".equals(signal) || "BLOCKED".equals(signal)) return signal;
        return null;
    }

    /** The words shown for a barrier signal. */
    static String message(String signal) {
        if ("AGE".equals(signal)) return App.t(R.string.channel_blocked_age);
        if ("REGION".equals(signal)) return App.t(R.string.channel_blocked_region);
        if ("LOGIN".equals(signal)) return App.t(R.string.channel_blocked_login);
        if ("BLOCKED".equals(signal)) return App.t(R.string.channel_blocked_wall);
        return null;
    }

    static boolean httpBlocked(int status) {
        return status == 401 || status == 403 || status == 429 || status == 451;
    }

    static String http(int status) {
        switch (status) {
            case 401: return App.t(R.string.channel_http_401);
            case 403: return App.t(R.string.channel_http_403);
            case 429: return App.t(R.string.channel_http_429);
            case 451: return App.t(R.string.channel_http_451);
            default: return null;
        }
    }
}
