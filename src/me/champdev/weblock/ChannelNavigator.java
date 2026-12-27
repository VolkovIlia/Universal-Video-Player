package me.champdev.weblock;

import android.os.SystemClock;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.function.BooleanSupplier;

/** A browser navigation or a verified result mutation produces one coherent scan/toolbar pair. */
final class ChannelNavigator {
    interface Loader { void load(String url, BooleanSupplier current); }

    private static final long SETTLE_MS = 180;
    private static final long WORKER_POLL_MS = 120;
    private static final int MAX_EMPTY_RESCANS = 3;
    private final ChannelFeed feed = new ChannelFeed();
    private final WebView web;
    private final ChannelScripts scripts;
    private final ChannelWebView.Listener listener;
    private final Loader loader;
    private ChannelData.Structure structure;
    private String address, origin;
    private Transaction transaction;
    private ChannelRoute route, replay;
    private ChannelRoute.Step afterReplay;
    private int replayAt, emptyRescans;
    private Runnable rescan;

    private static final class Transaction {
        final ChannelFeed.Work work;
        final String destination, input;
        final ChannelData.Operation action;
        final ChannelTiming timing = new ChannelTiming();
        String started, redirected, confirmed, mutation;
        ChannelRoute.Step expected;
        Runnable watchdog;
        long revision, mutationAt, scanProgress;
        int loadProgress;
        boolean reading, openerClicked, submitted;

        Transaction(ChannelFeed.Work work, String destination, ChannelData.Operation action, String input) {
            this.work = work;
            this.destination = destination;
            this.action = action;
            this.input = input;
        }

        boolean probe() { return action != null && "probe".equals(action.value); }
    }

    ChannelNavigator(WebView web, ChannelScripts scripts, ChannelWebView.Listener listener, Loader loader) {
        this.web = web;
        this.scripts = scripts;
        this.listener = listener;
        this.loader = loader;
    }

    void open(String url, String knownOrigin) {
        address = url;
        origin = knownOrigin;
        route = new ChannelRoute(url, knownOrigin);
        replay = null;
        afterReplay = null;
        emptyRescans = 0;
        cancelRescan();
        structure = null;
        web.stopLoading();
        ChannelFeed.Work work = feed.start();
        ChannelCache.Entry cached = ChannelCache.load(url);
        if (cached == null) listener.onLoading(App.t(R.string.channel_loading_site));
        else listener.onChannel(cached.scan, cached.structure, false);
        launch(work, url, null, null);
    }

    ChannelRoute snapshot() { return route == null ? null : route.snapshot(); }

    void restore(ChannelRoute saved) {
        emptyRescans = 0;
        cancelRescan();
        resume(saved, null);
    }

    private void resume(ChannelRoute saved, ChannelRoute.Step following) {
        replay = saved;
        afterReplay = following;
        replayAt = 0;
        route = saved.snapshot();
        address = saved.current;
        origin = saved.origin;
        web.stopLoading();
        launch(feed.start(), saved.restart(), null, null);
    }

    void stop() {
        if (transaction != null) cancelWatchdog(transaction);
        cancelRescan();
        feed.reset();
        transaction = null;
    }

    private void cancelRescan() {
        if (rescan != null) { web.removeCallbacks(rescan); rescan = null; }
    }

    /** A page whose cards are drawn after load: read the same document again shortly instead of showing an empty channel. */
    private void scheduleRescan(Transaction tx, ChannelData.Scan slice) {
        if (tx.work.append || replay != null || slice.preview || !slice.items.isEmpty()) return;
        if (emptyRescans >= MAX_EMPTY_RESCANS || address == null) return;
        cancelRescan();
        final String expected = address;
        final long delay = emptyRescans == 0 ? 900 : 1600;
        rescan = () -> {
            rescan = null;
            if (address == null || !same(expected, address)) return;
            if (feed.state() == ChannelFeed.State.LOADING) return;
            if (transaction != null) cancelWatchdog(transaction);
            emptyRescans++;
            ChannelFeed.Work work = feed.start();
            Transaction next = new Transaction(work, null, null, null);
            transaction = next;
            next.watchdog = () -> timeout(next);
            next.confirmed = web.getUrl();
            beginReading(next);
            shape(next);
        };
        web.postDelayed(rescan, delay);
    }

    void retry() {
        if (replay != null) {
            ChannelRoute original = replay;
            open(original.entry, original.origin);
        } else if (address != null) open(address, origin);
    }

    boolean hasSearch() { return structure != null && structure.search != null; }

    void search(String query, String fallback) {
        if (structure == null || structure.search == null) { listener.onChannelError(fallback); return; }
        String value = query == null ? "" : query.trim();
        if (value.isEmpty()) { listener.onChannelError(App.t(R.string.channel_search_empty)); return; }
        operation(structure.search, value);
    }

    void operation(ChannelData.Operation action, String input) {
        if (action == null) return;
        if (action.url != null) { open(action.url, origin); return; }
        cancelRescan();
        emptyRescans = 0;
        if (transaction != null && current(transaction) && transaction.work.append && route != null) {
            listener.onLoading(App.t(R.string.channel_loading_search));
            resume(route.snapshot(), new ChannelRoute.Step(address, null, null, action, input, null));
            return;
        }
        if (route == null || !route.replayActions) route = new ChannelRoute(address, origin);
        ChannelFeed.Work work = feed.start();
        listener.onLoading(App.t(action.kind == ChannelData.Kind.SEARCH
            ? R.string.channel_loading_searching : R.string.channel_loading_filter));
        launch(work, null, action, input);
    }

    void more(boolean manual) {
        if (manual && replay != null && feed.state() == ChannelFeed.State.ERROR) {
            listener.onPaginationLoading();
            resume(replay, afterReplay);
            return;
        }
        ChannelFeed.Work work = feed.more(manual);
        if (work == null) {
            if (feed.state() == ChannelFeed.State.ERROR && feed.error() != null) {
                listener.onPaginationError("repeat".equals(feed.error())
                    ? App.t(R.string.channel_page_repeat) : feed.error());
            }
            return;
        }
        listener.onPaginationLoading();
        if (work.cursor != null) launch(work, null, null, null);
        else if (work.operation != null) launch(work, work.operation.url, work.operation, null);
    }

    private void launch(ChannelFeed.Work work, String url, ChannelData.Operation action, String input) {
        launch(new Transaction(work, url, action, input));
    }

    private void launch(Transaction tx) {
        if (transaction != null) cancelWatchdog(transaction);
        cancelRescan();
        transaction = tx;
        tx.watchdog = () -> timeout(tx);
        ChannelFeed.Work work = tx.work;
        String url = tx.destination;
        if (work.cursor != null) {
            tx.confirmed = web.getUrl();
            beginReading(tx);
            read(tx, work.cursor);
            return;
        }
        if (url == null) tx.timing.acting(now(), tx.action.timeoutMs, tx.probe());
        else tx.timing.opening(now());
        scheduleWatchdog(tx);
        if (url != null) loader.load(url, () -> current(tx));
        else web.evaluateJavascript(scripts.observeStart(), result -> {
            if (current(tx)) dispatch(tx);
        });
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    private void scheduleWatchdog(Transaction tx) {
        cancelWatchdog(tx);
        web.postDelayed(tx.watchdog, Math.max(0, tx.timing.remaining(now())));
    }

    private void cancelWatchdog(Transaction tx) { web.removeCallbacks(tx.watchdog); }

    private boolean current(Transaction tx) { return transaction == tx && feed.current(tx.work); }

    void redirected(String url) {
        Transaction tx = transaction;
        if (tx == null || !current(tx) || tx.reading) return;
        String from = tx.started != null ? tx.started : tx.destination != null ? tx.destination : address;
        // A site may answer on a new address (gifts -> team, apex -> country mirror): the page we asked for moved.
        boolean movedSite = tx.destination != null && tx.action == null;
        if (!ChannelData.sameSite(from, url) && !movedSite) return;
        tx.redirected = url;
        adoptOrigin(url);
    }

    private void adoptOrigin(String url) {
        String landed = SiteAddress.origin(url);
        if (landed != null) origin = landed;
    }

    private static boolean landing(Transaction tx, String url) {
        String expected = tx.started != null ? tx.started : tx.destination;
        return same(expected, url) || same(tx.redirected, url) || ChannelFeed.sameLanding(expected, url);
    }

    void started(String url) {
        Transaction tx = transaction;
        if (tx == null || !current(tx) || tx.work.cursor != null || tx.reading) return;
        if ((tx.started != null || tx.destination != null) && !landing(tx, url)) return;
        tx.started = url;
        tx.loadProgress = 0;
        tx.timing.opening(now());
        scheduleWatchdog(tx);
    }

    void loadProgress(String url, int value) {
        Transaction tx = transaction;
        if (tx == null || !current(tx) || tx.started == null || tx.reading ||
            value <= tx.loadProgress || !landing(tx, url)) return;
        tx.loadProgress = value;
        tx.timing.progress(now());
    }

    void finished(String url) {
        Transaction tx = transaction;
        if (tx == null || !current(tx) || tx.work.cursor != null || tx.reading) return;
        if (!landing(tx, url)) {
            // Redirects WebView follows without a URL callback (HTTP 302, meta refresh) still finish on the real page.
            if (tx.destination == null || tx.action != null || tx.submitted || SiteAddress.normalize(url) == null) return;
            tx.redirected = url;
            tx.started = url;
            adoptOrigin(url);
        }
        if (tx.work.append && feed.visited(url)) {
            fail(tx, App.t(R.string.channel_page_repeat), null);
            return;
        }
        tx.confirmed = url;
        shape(tx);
    }

    void failed(String url, String message, boolean unavailable) {
        Transaction tx = transaction;
        if (tx == null || !current(tx)) return;
        if (!landing(tx, url) && !same(url, web.getUrl())) return;
        fail(tx, message, unavailable ? url : null);
    }

    private void dispatch(Transaction tx) {
        String script = scripts.action(tx.action, tx.input);
        if (script == null) { fail(tx, App.t(R.string.channel_control_missing), null); return; }
        submit(tx, script);
    }

    private void submit(Transaction tx, String script) {
        web.evaluateJavascript(script, output -> {
            if (!current(tx) || tx.reading) return;
            if (found(output)) {
                tx.submitted = true;
                tx.timing.progress(now());
                observe(tx);
                return;
            }
            if (tx.openerClicked) {
                web.postDelayed(() -> { if (current(tx) && !tx.reading) submit(tx, script); }, 80);
            } else if (tx.action.opener != null && tx.action.kind == ChannelData.Kind.SEARCH) {
                openSearch(tx, script);
            } else if (tx.work.append) {
                unavailableAction(tx);
            } else fail(tx, App.t(R.string.channel_page_changed), null);
        });
    }

    private void openSearch(Transaction tx, String script) {
        ChannelData.Operation action = tx.action;
        ChannelData.Operation opener = new ChannelData.Operation(action.id, action.kind, action.opener, null,
            ChannelData.Interaction.CLICK, action.timeoutMs, action.label, null, null);
        String click = scripts.action(opener, null);
        if (click == null) { fail(tx, App.t(R.string.channel_search_unavailable), null); return; }
        web.evaluateJavascript(click, result -> {
            if (!current(tx) || tx.reading) return;
            if (!found(result)) { fail(tx, App.t(R.string.channel_search_unavailable), null); return; }
            tx.openerClicked = true;
            tx.timing.progress(now());
            submit(tx, script);
        });
    }

    private void observe(Transaction tx) {
        if (!current(tx) || tx.reading) return;
        web.evaluateJavascript(scripts.observeState(), output -> {
            if (!current(tx) || tx.reading) return;
            JSONObject event = json(output);
            if (tx.started == null && event != null && confirmedMutation(tx, event)) return;
            web.postDelayed(() -> observe(tx), 120);
        });
    }

    private boolean confirmedMutation(Transaction tx, JSONObject event) {
        long revision = event.optLong("revision");
        if (revision <= 0) return false;
        long time = now();
        if (revision != tx.revision) {
            tx.revision = revision;
            tx.mutationAt = time;
            tx.timing.progress(time);
            return false;
        }
        if (time - tx.mutationAt < SETTLE_MS) return false;
        String url = event.optString("url", web.getUrl());
        tx.mutation = event.optString("key");
        if (tx.work.append && !feed.markTransition(tx.work, url + "\n" + event.optString("key"))) {
            fail(tx, App.t(R.string.channel_results_repeat), null);
            return true;
        }
        tx.confirmed = url;
        web.evaluateJavascript("window.UVInteraction&&UVInteraction.stop()", null);
        shape(tx);
        return true;
    }

    private void beginReading(Transaction tx) {
        tx.reading = true;
        tx.timing.reading(now());
        scheduleWatchdog(tx);
        listener.onReading(tx.work.append || replay != null);
    }

    private void shape(Transaction tx) {
        beginReading(tx);
        boolean probeAllowed = tx.action == null || tx.probe() || tx.action.kind != ChannelData.Kind.PAGINATION;
        web.evaluateJavascript(scripts.structure(probeAllowed), output -> {
            if (!current(tx)) return;
            ChannelData.Result<ChannelData.Structure> parsed = ChannelData.parseStructure(JsonWire.unwrap(output));
            if (!parsed.ok()) { fail(tx, App.t(R.string.channel_parsing_structure_failed), null); return; }
            structure = parsed.value;
            tx.timing.progress(now());
            read(tx, null);
        });
    }

    private void read(Transaction tx, String cursor) {
        tx.reading = true;
        web.evaluateJavascript(scripts.scan(cursor), output -> {
            if (!current(tx)) return;
            ChannelData.Result<ChannelData.Scan> parsed = ChannelData.parseScan(JsonWire.unwrap(output));
            if (!parsed.ok() || !same(tx.confirmed, parsed.value.documentUrl)) {
                fail(tx, App.t(R.string.channel_parsing_results_failed), null);
                return;
            }
            portion(tx, parsed.value);
        });
    }

    private void portion(Transaction tx, ChannelData.Scan slice) {
        if (slice.unavailable != null) {
            String message = ChannelAccess.message(slice.unavailable);
            fail(tx, message == null ? slice.unavailable : message, slice.documentUrl);
            return;
        }
        if (slice.progress > tx.scanProgress) {
            tx.scanProgress = slice.progress;
            tx.timing.progress(now());
        }
        if (slice.items.isEmpty() && slice.nextCursor != null && slice.errors.isEmpty()) {
            if (slice.waiting) {
                web.postDelayed(() -> { if (current(tx)) read(tx, slice.nextCursor); }, WORKER_POLL_MS);
            } else read(tx, slice.nextCursor);
            return;
        }
        if (slice.items.isEmpty() && slice.nextCursor == null && !slice.errors.isEmpty()) {
            fail(tx, slice.errors.get(0), null);
            return;
        }
        if (retryWithImages(tx, slice)) return;
        if (replay != null && continueReplay(tx, slice)) return;
        publish(tx, slice);
    }

    private boolean retryWithImages(Transaction tx, ChannelData.Scan slice) {
        if (tx.work.append || tx.destination == null || replay != null ||
            !slice.items.isEmpty() || slice.nextCursor != null || !web.getSettings().getBlockNetworkImage()) return false;
        // Some catalogues populate their first cards only after a page image loads.
        web.stopLoading();
        web.getSettings().setBlockNetworkImage(false);
        launch(tx.work, tx.destination, tx.action, tx.input);
        return true;
    }

    private void publish(Transaction tx, ChannelData.Scan slice) {
        boolean restored = replay != null;
        if (!listener.onChannel(slice, structure, tx.work.append || restored)) {
            feed.fail(tx.work, App.t(R.string.channel_save_failed));
            cancelWatchdog(tx);
            return;
        }
        ChannelData.Operation next = structure == null ? null : structure.pagination;
        if (!feed.commit(tx.work, slice, next)) return;
        cancelWatchdog(tx);
        address = slice.documentUrl;
        adoptOrigin(address);
        if (restored) {
            feed.rememberVisited(replay);
            replay = null;
        } else {
            route.confirm(address, tx.destination, tx.action, tx.input, tx.mutation);
        }
        if (!tx.work.append && !restored) {
            ChannelCache.save(slice, structure);
            if (slice.items.isEmpty() && tx.destination != null && tx.action == null) scheduleRescan(tx, slice);
        }
        if (!slice.errors.isEmpty()) listener.onPaginationError(slice.errors.get(0));
    }

    private boolean continueReplay(Transaction tx, ChannelData.Scan slice) {
        String document = slice.documentUrl;
        if (tx.expected != null && !tx.expected.matches(document, tx.mutation)) {
            changed(tx);
            return true;
        }
        if (!replay.replayActions || replayAt == replay.steps.size()) {
            if (!same(document, replay.current)) { changed(tx); return true; }
            if (afterReplay == null) return false;
            ChannelRoute.Step following = afterReplay;
            ChannelData.Operation action = following.resolve(structure);
            if (action == null) { changed(tx); return true; }
            replay = null;
            afterReplay = null;
            operation(action, following.input);
            return true;
        }
        ChannelRoute.Step step = replay.steps.get(replayAt++);
        ChannelData.Operation action = step.resolve(structure);
        if (!same(step.from, document) || (step.destination == null && action == null)) {
            changed(tx);
            return true;
        }
        Transaction next = new Transaction(feed.start(), step.destination, action, step.input);
        next.expected = step;
        launch(next);
        return true;
    }

    private void changed(Transaction tx) {
        String message = App.t(R.string.channel_site_changed);
        if (!feed.fail(tx.work, message)) return;
        cancelWatchdog(tx);
        listener.onChannelError(message);
    }

    private void timeout(Transaction tx) {
        if (!current(tx)) return;
        long remaining = tx.timing.remaining(now());
        if (remaining > 0) { web.postDelayed(tx.watchdog, remaining); return; }
        if (tx.probe() && tx.submitted && !tx.reading) { end(tx); return; }
        if (tx.work.append && tx.destination == null && !tx.reading && tx.submitted) {
            unavailableAction(tx);
            return;
        }
        String message = tx.reading ? App.t(R.string.channel_parse_stopped) :
            tx.timing.phase() == ChannelTiming.Phase.PAGE ? App.t(R.string.channel_site_slow)
                : App.t(R.string.channel_no_confirmed_results);
        fail(tx, message, null);
    }

    /** Some sites draw their search box and labels after the page finished loading; read the controls again. */
    void recheckStructure() {
        if (structure == null || navigating()) return;
        final String document = web.getUrl();
        if (document == null) return;
        web.evaluateJavascript(scripts.structure(false), output -> {
            if (navigating()) return;
            ChannelData.Result<ChannelData.Structure> parsed = ChannelData.parseStructure(JsonWire.unwrap(output));
            if (!parsed.ok() || !same(parsed.value.documentUrl, document) || !same(parsed.value.documentUrl, web.getUrl())) return;
            ChannelData.Structure fresh = parsed.value;
            if (shapeKey(fresh).equals(shapeKey(structure))) return;
            structure = fresh;
            listener.onStructure(fresh);
        });
    }

    private boolean navigating() { return transaction != null && feed.current(transaction.work); }

    private static String shapeKey(ChannelData.Structure shape) {
        StringBuilder out = new StringBuilder();
        opsKey(out, shape.categories);
        opsKey(out, shape.tags);
        opsKey(out, shape.filters);
        out.append('|');
        opKey(out, shape.search);
        out.append('|');
        opKey(out, shape.pagination);
        return out.toString();
    }

    private static void opsKey(StringBuilder out, java.util.List<ChannelData.Operation> operations) {
        for (ChannelData.Operation operation : operations) opKey(out, operation);
        out.append(';');
    }

    private static void opKey(StringBuilder out, ChannelData.Operation operation) {
        if (operation == null) { out.append('-'); return; }
        out.append(operation.kind).append(':').append(operation.id).append(':').append(operation.label)
            .append(':').append(operation.url).append(':').append(operation.value).append(':')
            .append(operation.group).append(':').append(operation.control).append(':').append(operation.option)
            .append(':').append(operation.active).append(':')
            .append(operation.interaction).append(':').append(locatorKey(operation.locator)).append(':')
            .append(locatorKey(operation.opener)).append(';');
    }

    private static String locatorKey(ChannelData.Locator locator) {
        if (locator == null || locator.candidates.isEmpty()) return "";
        ChannelData.Candidate candidate = locator.candidates.get(0);
        return candidate.id + "|" + candidate.name + "|" + candidate.href + "|" + candidate.selector;
    }

    private void unavailableAction(Transaction tx) {
        beginReading(tx);
        web.evaluateJavascript(scripts.structure(false), output -> {
            if (!current(tx)) return;
            ChannelData.Result<ChannelData.Structure> parsed = ChannelData.parseStructure(JsonWire.unwrap(output));
            if (parsed.ok() && parsed.value.pagination == null) end(tx);
            else fail(tx, App.t(R.string.channel_no_confirmed_results), null);
        });
    }

    private void end(Transaction tx) {
        if (!feed.end(tx.work)) return;
        cancelWatchdog(tx);
        listener.onPaginationEnd();
    }

    private void fail(Transaction tx, String message, String blocked) {
        if (!feed.fail(tx.work, message)) return;
        cancelWatchdog(tx);
        if (blocked != null) listener.onUnavailable(blocked, message, tx.work.append || replay != null);
        else if (tx.work.append || replay != null) listener.onPaginationError(message);
        else listener.onChannelError(message);
    }

    private static boolean same(String left, String right) {
        String a = ChannelFeed.routeKey(left);
        return a != null && a.equals(ChannelFeed.routeKey(right));
    }

    private static boolean found(String output) {
        JSONObject json = json(output);
        return json != null && json.optBoolean("found");
    }

    private static JSONObject json(String output) {
        try { return new JSONObject(JsonWire.unwrap(output)); }
        catch (Exception malformed) { return null; }
    }
}
