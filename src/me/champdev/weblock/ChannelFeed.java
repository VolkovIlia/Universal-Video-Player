package me.champdev.weblock;

import java.util.HashSet;
import java.util.Set;

/** Owns the sole in-flight operation and commits only its confirmed document or result mutation. */
final class ChannelFeed {
    enum State { IDLE, LOADING, END, ERROR }

    static final class Work {
        final long generation;
        final boolean append;
        final String cursor;
        final ChannelData.Operation operation;

        Work(long generation, boolean append, String cursor, ChannelData.Operation operation) {
            this.generation = generation;
            this.append = append;
            this.cursor = cursor;
            this.operation = operation;
        }
    }

    private final Set<String> visited = new HashSet<>(), transitions = new HashSet<>();
    private long generation;
    private State state = State.END;
    private Work pending, failed;
    private String cursor, error;
    private ChannelData.Operation next;

    Work start() {
        reset();
        return begin(false, null, null);
    }

    void reset() {
        generation++;
        pending = failed = null;
        next = null;
        cursor = error = null;
        visited.clear();
        transitions.clear();
        state = State.END;
    }

    Work more(boolean manual) {
        if (state == State.LOADING || state == State.END) return null;
        if (state == State.ERROR) {
            if (!manual || failed == null) return null;
            return begin(failed.append, failed.cursor, failed.operation);
        }
        if (cursor != null) return begin(true, cursor, null);
        if (next != null && next.url != null && visited.contains(routeKey(next.url))) {
            state = State.ERROR;
            error = "Сайт повторяет уже открытую страницу";
            return null;
        }
        return next == null ? null : begin(true, null, next);
    }

    private Work begin(boolean append, String token, ChannelData.Operation action) {
        state = State.LOADING;
        error = null;
        pending = new Work(++generation, append, token, action);
        return pending;
    }

    boolean current(Work work) { return pending == work && work != null; }
    State state() { return state; }
    String error() { return error; }
    boolean visited(String url) { return visited.contains(routeKey(url)); }

    void rememberVisited(ChannelRoute route) {
        visited.add(routeKey(route.entry));
        for (ChannelRoute.Step step : route.steps) visited.add(routeKey(step.document));
    }

    boolean commit(Work work, ChannelData.Scan slice, ChannelData.Operation nextAction) {
        if (!current(work)) return false;
        visited.add(routeKey(slice.documentUrl));
        cursor = slice.nextCursor;
        next = nextAction;
        pending = failed = null;
        state = cursor != null || next != null ? State.IDLE : State.END;
        return true;
    }

    boolean markTransition(Work work, String resultKey) {
        return current(work) && transitions.add(work.operation.id + "\n" + resultKey);
    }

    boolean fail(Work work, String message) {
        if (!current(work)) return false;
        pending = null;
        failed = work;
        error = message;
        state = State.ERROR;
        return true;
    }

    boolean end(Work work) {
        if (!current(work)) return false;
        pending = failed = null;
        next = null;
        cursor = null;
        state = State.END;
        return true;
    }

    /** Host aliases and scheme upgrades can land directly, but not on an older page or query. */
    static boolean sameLanding(String from, String to) {
        String origin = SiteAddress.origin(from);
        String target = SiteAddress.origin(to);
        return origin != null && target != null && ChannelData.sameSite(from, to) &&
            routeKey(from).substring(origin.length()).equals(routeKey(to).substring(target.length()));
    }

    static String routeKey(String raw) {
        String base = SiteAddress.normalize(raw);
        if (base == null) return raw;
        int index = raw.indexOf('#');
        return index < 0 ? base : base + raw.substring(index);
    }
}
