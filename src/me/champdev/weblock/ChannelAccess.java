package me.champdev.weblock;

/** A blocked document is neither an empty query nor a failed card classifier. */
final class ChannelAccess {
    private ChannelAccess() { }

    static String barrier(String signal) {
        if ("AGE".equals(signal)) return "Сайт требует подтверждения возраста";
        if ("REGION".equals(signal)) return "Сайт недоступен в этом регионе";
        if ("LOGIN".equals(signal)) return "Сайт требует входа";
        return null;
    }

    static String http(int status) {
        switch (status) {
            case 401: return "Сайт требует входа (HTTP 401)";
            case 403: return "Сайт запретил доступ (HTTP 403)";
            case 429: return "Сайт ограничил число запросов (HTTP 429)";
            case 451: return "Сайт недоступен по правовым причинам (HTTP 451)";
            default: return null;
        }
    }
}
