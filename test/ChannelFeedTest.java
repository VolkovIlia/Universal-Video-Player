package me.champdev.weblock;

import java.util.Collections;

public final class ChannelFeedTest {
    private static void check(String why, boolean pass) {
        if (!pass) throw new AssertionError(why);
    }

    private static ChannelData.Operation page(String url) {
        return new ChannelData.Operation("next", ChannelData.Kind.PAGINATION, null, url,
            ChannelData.Interaction.CLICK, 1000, "Next", null, null);
    }

    private static ChannelData.Scan slice(String url, String cursor) {
        return new ChannelData.Scan(url, Collections.emptyList(), ChannelData.ItemType.UNKNOWN,
            null, cursor, Collections.emptyList());
    }

    public static void main(String[] args) {
        ChannelFeed feed = new ChannelFeed();
        String one = "https://site.test/feed?page=1", two = "https://site.test/feed?page=2";
        String three = "https://site.test/feed?page=3";
        ChannelFeed.Work initial = feed.start();
        check("initial load is single flight", feed.more(false) == null);
        check("first document accepted", feed.commit(initial, slice(one, "next-part"), page(two)));
        ChannelFeed.Work cursor = feed.more(false);
        check("document portion takes priority", cursor.operation == null && "next-part".equals(cursor.cursor));
        check("a second request cannot steal the cursor", feed.more(false) == null);
        feed.commit(cursor, slice(one, null), page(two));
        ChannelFeed.Work next = feed.more(false);
        check("site's exact destination", two.equals(next.operation.url));
        check("failed action remains retryable", feed.fail(next, "timeout") && feed.state() == ChannelFeed.State.ERROR);
        check("failed action does not retry automatically", feed.more(false) == null);
        ChannelFeed.Work retry = feed.more(true);
        check("manual retry is that same transition", retry.operation == next.operation && !feed.current(next));
        feed.commit(retry, slice(two, null), page(three));
        ChannelFeed.Work third = feed.more(false);
        check("empty or duplicate page does not hide fresh next", three.equals(third.operation.url));
        feed.commit(third, slice(three, null), page(one));
        check("loop does not revisit prior URL", feed.more(false) == null && feed.state() == ChannelFeed.State.ERROR);
        ChannelFeed.Work replaced = feed.start();
        ChannelFeed.Work query = feed.start();
        check("new search invalidates old generation", !feed.commit(replaced, slice(one, null), page(two)));
        check("finished static document is end", feed.commit(query, slice(one, null), null)
            && feed.state() == ChannelFeed.State.END && feed.more(true) == null);
        check("hash routes are not card normalization", !ChannelFeed.routeKey(one + "#first").equals(
            ChannelFeed.routeKey(one + "#other")));
        ChannelRoute route = new ChannelRoute(one, "https://site.test");
        route.confirm(two, two, page(two), null, null);
        check("URL restore does not reload earlier pages", route.restart().equals(two));
        ChannelData.Operation load = new ChannelData.Operation("load", ChannelData.Kind.PAGINATION, null, null,
            ChannelData.Interaction.CLICK, 1000, "Load more", null, null);
        route.confirm(two, null, load, null, "changed-tail");
        check("AJAX restore begins from the entry", route.restart().equals(one));
        ChannelRoute.Step replay = route.steps.get(1);
        ChannelData.Structure visible = new ChannelData.Structure(two, Collections.emptyList(),
            Collections.emptyList(), Collections.emptyList(), null, load);
        check("replay uses a control on the current document", replay.resolve(visible) == load);
        check("changed result revision is not the saved edge", !replay.matches(two, "changed-other"));
        check("country subdomain can be the landing on the same route", ChannelFeed.sameLanding(
            "https://site.test/feed?page=2", "https://de.site.test/feed?page=2"));
        check("a stale page is not a landing alias", !ChannelFeed.sameLanding(
            "https://site.test/feed?page=2", "https://de.site.test/feed?page=1"));
        check("an unrelated domain cannot be a landing alias", !ChannelFeed.sameLanding(
            "https://site.test/feed", "https://site.test.example/feed"));
        checkTiming();
        System.out.println("channel feed expectations pass");
    }

    private static void checkTiming() {
        ChannelTiming timing = new ChannelTiming();
        timing.opening(0);
        timing.progress(55_000);
        check("a progressing page survives beyond its initial limit", timing.remaining(70_000) > 0);
        timing.acting(0, 90_000, false);
        check("a slow search survives the previous eight-second cutoff", timing.remaining(11_000) > 0);
        check("site's declared operation allowance is respected", timing.remaining(90_000) == 0);
        timing.reading(100_000);
        timing.progress(125_000);
        check("an advancing parser is independent of the action clock", timing.remaining(145_000) > 0);
        check("a parser with no new progress still times out", timing.remaining(155_000) == 0);
    }
}
