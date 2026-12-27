// node test/discovery.test.mjs
// Runs the real discovery scripts in the Pixel's WebView against synthetic, host-independent pages.
// Forward only the isolated phone QA application's WebView, with its local fixture open.
import fs from 'node:fs';

const port = process.env.CDP_PORT;
if (!port) throw new Error('Set CDP_PORT to the isolated phone QA WebView forward');
const coreSource = ['discovery.js', 'discovery-classify.js'].map(name =>
    fs.readFileSync('assets/' + name, 'utf8')).join('\n') + '\n';
const scanSource = coreSource + ['discovery-metadata.js', 'discovery-jsonld.js', 'discovery-scan.js']
    .map(name => fs.readFileSync('assets/' + name, 'utf8')).join('\n');
const structureSource = coreSource + fs.readFileSync('assets/discovery-structure.js', 'utf8');
const pages = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
const page = pages.find(candidate => candidate.type === 'page' &&
    candidate.url === 'http://127.0.0.1:8765/' && candidate.title === 'Channel QA');
if (!page) throw new Error('The local Channel QA fixture must be open before running DOM tests');
const socket = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve, reject) => { socket.onopen = resolve; socket.onerror = reject; });
let nextId = 0;
const pending = new Map();
socket.onmessage = event => {
    const message = JSON.parse(event.data);
    if (!message.id || !pending.has(message.id)) return;
    const entry = pending.get(message.id);
    pending.delete(message.id);
    if (message.error) entry.reject(new Error(JSON.stringify(message.error)));
    else entry.resolve(message.result);
};
const call = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++nextId;
    pending.set(id, {resolve, reject});
    socket.send(JSON.stringify({id, method, params}));
});
const evaluate = async expression => {
    const response = await call('Runtime.evaluate', {expression, returnByValue: true, awaitPromise: true});
    if (response.exceptionDetails) throw new Error(response.exceptionDetails.exception?.description || response.exceptionDetails.text);
    return response.result.value;
};
const origin = await evaluate('location.origin + "/"');
const host = new URL(origin).hostname;
const alternateHost = /^www\./i.test(host) ? host.slice(4) : 'www.' + host;
const subHost = (alternateHost === host ? 'm.' : 'm.') + (alternateHost === host ? host : alternateHost);
const openPage = async html => {
    await evaluate(`document.open();document.write(${JSON.stringify(html)});document.close();true;`);
    await new Promise(resolve => setTimeout(resolve, 50));
};
const scan = async (html, limit = 48, scope = 'listing') => {
    await openPage(html);
    await evaluate(scanSource + '\n;true');
    const items = new Map();
    const errors = [];
    let cursor = null;
    let result;
    let chunks = 0;
    do {
        const input = JSON.stringify({cursor, limit, scope});
        result = await evaluate(`UVDiscovery.scan(${input})`);
        if (++chunks > 3000) throw new Error('Scan did not reach end');
        if (result.items.length > limit || Buffer.byteLength(JSON.stringify(result)) > 262144) {
            throw new Error('Scan exceeded its per-portion item or byte budget');
        }
        for (const item of result.items) {
            const previous = items.get(item.pageUrl);
            items.set(item.pageUrl, previous ? {
                ...previous, ...Object.fromEntries(Object.entries(item).filter(([, value]) => value != null)),
            } : item);
        }
        errors.push(...result.errors);
        cursor = result.nextCursor;
    } while (cursor != null);
    return {...result, items: [...items.values()], errors, chunks};
};
const structure = async (html, options = {}) => {
    await openPage(html);
    const input = JSON.stringify(JSON.stringify(options));
    const raw = await evaluate(structureSource + `\n;JSON.stringify(UVDiscovery.scanStructure(${input}));`);
    return JSON.parse(raw);
};
let fails = 0;
const check = (name, got, want) => {
    if (String(got) === String(want)) return;
    fails++;
    console.log(`FAIL ${name}: got ${got} want ${want}`);
};
const cards = (prefix, count, href = id => `/title/${id}-item`) =>
    Array.from({length: count}, (_, index) => {
        const id = prefix + (index + 1);
        return `<article class="feed-item"><a href="${href(id)}"><img src="/images/${id}-small.jpg" data-srcset="/images/${id}-small.jpg 320w, /images/${id}-large.jpg 1280w" alt="${prefix} title ${index + 1}"></a><h2><a href="${href(id)}">${prefix} title ${index + 1}</a></h2></article>`;
    }).join('');

const generic = await scan(`<!doctype html><base href="${origin}"><nav><a href="/movies">Movies</a><a href="/shows">Shows</a></nav><main><div class="feed">${cards('Generic', 4)}</div></main>`);
check('generic cards count', generic.items.length, 4);
check('generic scan errors', generic.errors.join(), '');
check('generic titles stay with their own card', generic.items.map(item => item.title).join('|'),
    'Generic title 1|Generic title 2|Generic title 3|Generic title 4');
check('generic cards do not share the first poster', new Set(generic.items.map(item => item.posterUrl)).size, 4);
check('srcset picks the largest image', /large\.jpg$/.test(generic.items[0]?.posterUrl || ''), true);

const wrapped = await scan(`<!doctype html><main><article><h1>Video catalogue</h1><section>
${[1, 2, 3].map(id => `<div><h2><a href="/watch/wrapped-${id}">Wrapped title ${id}</a></h2></div>`).join('')}
</section></article></main>`);
check('outer article does not collapse repeated video cards', wrapped.items.map(item => item.title).join('|'),
    'Wrapped title 1|Wrapped title 2|Wrapped title 3');

const posters = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article><a href="/p/one"><img class="logo" src="/logo.png" width="32" height="32"><video poster="/video-poster.jpg"></video></a><h2>Poster one</h2></article>
<article><a href="/p/two"><picture><source srcset="/small-source.jpg 100w, /large-source.jpg 900w"><img src="/fallback.jpg" width="600" height="900"></picture></a><h2>Poster two</h2></article>
<article><a href="/p/three"><img class="logo" src="/logo.png" width="32" height="32"><img class="poster" src="/real-poster.jpg" width="600" height="900"></a><h2>Poster three</h2></article>
<article><a href="/p/four"><img src="/blank.gif" data-src="/lazy-real.jpg" width="600" height="900"></a><h2>Poster four</h2></article>
</div></main>`);
check('video poster wins over a logo', /video-poster\.jpg$/.test(posters.items[0]?.posterUrl || ''), true);
check('picture source wins over its fallback image', /large-source\.jpg$/.test(posters.items[1]?.posterUrl || ''), true);
check('a large poster wins over a logo image', /real-poster\.jpg$/.test(posters.items[2]?.posterUrl || ''), true);
check('a blank lazy placeholder is skipped', /lazy-real\.jpg$/.test(posters.items[3]?.posterUrl || ''), true);

const posterTargets = await scan(fs.readFileSync('test/fixtures/channel/posters.html', 'utf8'));
for (const [page, poster] of [
    ['/watch/lantern', '/covers/lantern.jpg'], ['/watch/cloud', '/covers/cloud.jpg'],
    ['/watch/stone', null], ['/model/river', '/covers/river.jpg'], ['/watch/rain', '/covers/rain.jpg'],
    ['/watch/legacy-bg', '/covers/legacy-bg.jpg'], ['/watch/legacy-background', '/covers/legacy-background.jpg'],
    ['/watch/legacy-background-image', '/covers/legacy-background-image.jpg'], ['/watch/wide-cover', '/covers/wide-cover.jpg'],
    ['/watch/lazy-unknown', '/covers/lazy-unknown.jpg'], ['/watch/small-only', '/covers/small-only.jpg'],
    ['/model/maple', '/covers/maple.jpg'],
]) {
    const item = posterTargets.items.find(candidate => new URL(candidate.pageUrl).pathname === page);
    check(`poster for ${page}`, item?.posterUrl ? new URL(item.posterUrl).pathname : item?.posterUrl, poster);
}

const cssPoster = await scan(`<!doctype html><base href="${origin}"><main><div class="grid"><article><a href="/video/css">
<div data-background="linear-gradient(black, white)" style="background-image:-webkit-linear-gradient(top, rgb(67, 73, 88), rgb(25, 27, 33))"><span>CSS card</span></div>
</a><h2><a href="/video/css">CSS card</a></h2></article></div></main>`);
check('a CSS gradient is not a poster', cssPoster.items[0]?.posterUrl, 'null');

const classified = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article><a href="/model/one"><img src="/one.jpg" alt="Model"></a><h2><a href="/model/one">Model page</a></h2></article>
<article><a href="/watch/two"><img src="/two.jpg" alt="Video"></a><h2><a href="/watch/two">A video</a></h2></article>
<article><a href="/search?q=three"><img src="/three.jpg" alt="Search"></a><h2><a href="/search?q=three">Search page</a></h2></article>
<article><a href="/category/four"><img src="/four.jpg" alt="Category"></a><h2><a href="/category/four">Category page</a></h2></article>
</div></main>`);
check('catalogue cards are marked', classified.items.map(item => item.itemType).join('|'), 'CATALOG|VIDEO|CATALOG|CATALOG');

const mix = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article><a href="/video-a.html"><img src="/a.jpg" alt="Video A"></a><h2><a href="/video-a.html">Video A</a></h2></article>
<article><a href="/video-b.html"><img src="/b.jpg" alt="Video B"></a><h2><a href="/video-b.html">Video B</a></h2></article>
<article><a href="/video-c.html"><img src="/c.jpg" alt="Video C"></a><h2><a href="/video-c.html">Video C</a></h2></article>
<article><a href="/shorties"><span>Shorties</span></a><h2><a href="/shorties">Shorties</a></h2></article>
</div></main>`);
check('a posterless route beside real posters stays ambiguous', mix.items.find(item => item.pageUrl.endsWith('/shorties'))?.itemType, 'UNKNOWN');

const textOnly = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article><a href="/episode-one.html"><span>Episode one</span></a><h2><a href="/episode-one.html">Episode one</a></h2></article>
<article><a href="/episode-two.html"><span>Episode two</span></a><h2><a href="/episode-two.html">Episode two</a></h2></article>
<article><a href="/episode-three.html"><span>Episode three</span></a><h2><a href="/episode-three.html">Episode three</a></h2></article>
</div></main>`);
check('an all-text video channel stays videos', textOnly.items.map(item => item.itemType).join('|'), 'VIDEO|VIDEO|VIDEO');

const merged = await scan(`<!doctype html><base href="${origin}"><script type="application/ld+json">{"@type":"ItemList","itemListElement":[{"@type":"ListItem","item":{"@type":"VideoObject","name":"Metadata one","url":"/title/Generic1-item"}},{"@type":"ListItem","item":{"@type":"VideoObject","name":"Metadata two","url":"/title/Generic2-item"}}]}</script><main><div class="grid">${cards('Generic', 4)}</div></main>`);
check('structural cards are not dropped when JSON-LD lists only some', merged.items.length, 4);
check('JSON-LD continues to supply a known card', merged.items.find(item => item.pageUrl.endsWith('/Generic1-item'))?.title, 'Metadata one');

const relatedBase = /^[\d.]+$/.test(host) ? `http://${host}:9999/` : `https://${subHost}/`;
const related = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">${cards('Related', 4, id => `${relatedBase}title/${id}-item`)}</div></main>`);
check('subdomain links stay on the same channel', related.items.length, 4);

const mixed = await scan(`<!doctype html><base href="${origin}"><nav><a href="/genre/action">Action</a></nav><main><div class="grid">${cards('Mixed', 3)}</div><aside><a href="https://social.example/profile">Follow</a></aside></main>`);
check('navigation links are not channel cards', mixed.items.length, 3);
check('external navigation is not a card', mixed.items.some(item => item.pageUrl.includes('social.example')), false);
check('a card keeps its title without site-specific classes', mixed.items[0]?.title, 'Mixed title 1');

const header = await scan(`<!doctype html><base href="${origin}"><header><a href="/promo/featured"><img src="/featured.jpg" alt="Featured"></a></header><main><div class="grid">${cards('Body', 3)}</div></main>`);
check('a header promo is not a catalog card', header.items.length, 3);
check('body cards survive the header link', header.items[0]?.title, 'Body title 1');

const homeLink = await scan(`<!doctype html><base href="${origin}"><div id="top"><a href="/" title="Back to home page">Back to home page</a></div><main><div class="grid">${cards('HomeNav', 3)}</div></main>`);
check('a back-to-home link is excluded', homeLink.items.some(item => item.title === 'Back to home page'), false);

const titled = await scan(`<!doctype html><base href="${origin}"><main><div class="grid"><article><a href="/item/one"><img src="/one.jpg" alt="One"></a><div class="card-title"><a href="/item/one">The real title</a><div class="meta">2026 · 8.4 · 1 234 views</div></div></article><article><a href="/item/two"><img src="/two.jpg" alt="Two"></a><div class="card-title"><a href="/item/two">Second title</a><div class="meta">2025 · 7.1 · 42 views</div></div></article><article><a href="/item/three"><img src="/three.jpg" alt="Three"></a><div class="card-title"><a href="/item/three">Third title</a><div class="meta">2024 · 6.2</div></div></article></div></main>`);
check('title region does not absorb metadata', titled.items[0]?.title, 'The real title');
check('every card keeps a concise title', titled.items.map(item => item.title).join('|'), 'The real title|Second title|Third title');

const explicit = await scan(`<!doctype html><base href="${origin}"><main><div class="list"><div><a href="/item/explicit" title="Explicit name"><img src="/explicit.jpg" alt="Poster">Yesterday 17:25 series 7-8 season 9</a><h2>Explicit name</h2><p>Genre, cast, country, year, long metadata</p></div><div><a href="/item/next" title="Next name"><img src="/next.jpg" alt="Poster">Yesterday 16:50 series 1 season</a><h2>Next name</h2><p>Genre, cast, country, year</p></div><div><a href="/item/last" title="Last name"><img src="/last.jpg" alt="Poster">Yesterday 15:40 series 2 season</a><h2>Last name</h2><p>Genre, cast, country, year</p></div></div></main>`);
check('the anchor title beats surrounding metadata', explicit.items[0]?.title, 'Explicit name');
check('a whole episode feed is not one card', explicit.items.map(item => item.title).join('|'), 'Explicit name|Next name|Last name');

const queries = await scan(`<!doctype html><base href="${origin}"><main><div class="grid"><a href="/?page_id=1"><img src="/one.jpg" alt="Channel one">Channel one</a><a href="/?page_id=2"><img src="/two.jpg" alt="Channel two">Channel two</a><a href="/?page_id=3"><img src="/three.jpg" alt="Channel three">Channel three</a></div></main>`);
check('query-addressed cards are not navigation', queries.items.every(item => item.evidence.navigationLike === false), true);
check('query-addressed cards are kept', queries.items.length, 3);

const pager = await scan(`<!doctype html><base href="${origin}"><main><div class="shorts"><a href="/watch.html?id=1"><img src="/one.jpg" alt="One">1 / 5</a><a href="/watch.html?id=2"><img src="/two.jpg" alt="Two">2 / 5</a><a href="/watch.html?id=3"><img src="/three.jpg" alt="Three">3 / 5</a></div></main>`);
check('pagination labels are excluded', pager.items.length, 0);

const nav = await structure(`<!doctype html><base href="${origin}"><header><button>Ещё</button></header><nav aria-label="Sections"><a href="/movies">Movies</a><a href="/series">Series</a></nav><main><article><a href="/release/one">One release</a></article><a href="/tag/action">#Action</a><form role="search"><input type="search" name="q" placeholder="Search"><button type="submit">Search</button></form><select aria-label="Genre"><option value="">All</option><option value="action">Action</option><option value="drama">Drama</option></select><a rel="next" href="/page/2">Next</a></main>`);
check('generic categories found', nav.categories.map(item => item.label).sort().join('|'), 'Movies|Series');
check('a content card is not a category chip', nav.categories.some(item => item.label === 'One release'), false);
check('generic tags found', nav.tags.map(item => item.label).join('|'), 'Action');
check('generic search found', !!nav.search, true);
check('a header menu button is not load-more', nav.pagination?.url.endsWith('/page/2'), true);
check('generic filter found', nav.filters.some(item => (item.label || '').startsWith('Genre')), true);
check('every select option is selectable', nav.filters.filter(item => (item.label || '').startsWith('Genre ·')).length, 3);
check('select values are carried', nav.filters.find(item => (item.label || '').includes('Action'))?.value, 'action');

const combined = `<!doctype html><base href="${origin}">
<nav><a href="/genre/drama">Драма</a><a href="/genre/comedy">Драма</a>
<a rel="tag" href="/topic/night">Ночь</a><a href="/genre/drama">Повтор</a></nav>
<main><section class="listing-filter" aria-label="Фильтр видео">
<select id="genre" aria-label="Жанр"><option value="all">Все</option><option value="drama">Драма</option></select>
<a href="/results?sort=new">Новое</a></section>
<form role="search" action="/search"><input id="query" type="search" name="q"><button>Go</button></form>
<section class="feed">
<article itemscope itemtype="https://schema.org/VideoObject">
<h2><a href="/show.php?id=1">Первое видео</a></h2>
<a class="author" href="/model/name">Автор</a><p><a href="/details/extra">Notes</a></p></article>
<article><h2><a href="/show.php?id=2"><img src="/cover.svg">Коллекция автора</a></h2>
<span>18 videos</span></article>
<article><h2><a href="/shorties">Shorties</a></h2></article>
<article data-ad><h2><a href="/watch/banner">Banner</a></h2></article>
</section>
<nav aria-label="Pagination"><a rel="next" href="?page=2">Next</a></nav>
<section role="group"><a href="/junk?genre=no">Not a result filter</a></section>
</main>`;
const combinedScan = await scan(combined);
const combinedOps = await structure(combined);
const pathOf = url => url && new URL(url).pathname + new URL(url).search;
const sorted = values => values.slice().sort().join('|');
check('mixed cards by type and exact destination', sorted(combinedScan.items.map(
    item => `${item.itemType}:${pathOf(item.pageUrl)}`)), 'CATALOG:/show.php?id=2|UNKNOWN:/shorties|VIDEO:/show.php?id=1');
check('mixed categories', sorted(combinedOps.categories.map(op => pathOf(op.url))), '/genre/comedy|/genre/drama');
check('distinct categories with equal labels have distinct IDs', new Set(combinedOps.categories.map(op => op.id)).size, 2);
check('mixed tags', sorted(combinedOps.tags.map(op => pathOf(op.url))), '/topic/night');
check('mixed filters and sort', sorted(combinedOps.filters.map(
    op => `${op.kind}:${op.url ? pathOf(op.url) : op.value}`)), 'FILTER:all|FILTER:drama|SORT:/results?sort=new');
check('mixed search target', combinedOps.search?.locator.candidates[0].id, 'query');
check('mixed next target', pathOf(combinedOps.pagination?.url), '/?page=2');
const destination = operation => operation.locator.candidates[0];
const executed = await evaluate(`(() => {
    const find = candidate => candidate.id ? document.getElementById(candidate.id) :
        candidate.href ? [...document.links].find(el => el.href === candidate.href) :
            document.querySelector(candidate.selector);
    const targets = ${JSON.stringify([
        combinedOps.categories[0], combinedOps.tags[0], combinedOps.filters.find(op => op.kind === 'SORT'),
        combinedOps.pagination
    ].map(destination))};
    const clicks = [];
    document.addEventListener('click', event => {
        clicks.push(event.target.closest('a').href);
        event.preventDefault();
    });
    for (const candidate of targets) find(candidate).click();
    const filter = ${JSON.stringify(combinedOps.filters.find(op => op.value === 'drama'))};
    const select = find(filter.locator.candidates[0]);
    select.value = filter.value;
    select.dispatchEvent(new Event('change', {bubbles:true}));
    const input = find(${JSON.stringify(destination(combinedOps.search))});
    input.value = 'night';
    let submitted;
    input.form.addEventListener('submit', event => {
        event.preventDefault();
        submitted = new FormData(input.form).get('q');
    });
    input.form.requestSubmit();
    return {clicks, selected: select.value, submitted};
})()`);
check('classified links click their actual targets', executed.clicks.map(pathOf).join('|'),
    '/genre/drama|/topic/night|/results?sort=new|/?page=2');
check('filter changes actual select state', executed.selected, 'drama');
check('search submits actual field', executed.submitted, 'night');

const fixture = name => fs.readFileSync(`test/fixtures/channel/${name}.html`, 'utf8');
const siteFixtures = [
    ['viewkey', 'CATALOG:/collections/winter|CATALOG:/pornstar/sample|VIDEO:/view_video.php?viewkey=alpha|VIDEO:/view_video.php?viewkey=beta',
        '/categories/documentary', '/tags/night', ''],
    ['video-index', 'CATALOG:/videos/rivers|VIDEO:/video/stream', '/genres/history', '/tags/river', 'hd'],
    ['modal', 'CATALOG:/album/woods|CATALOG:/channel/woods|VIDEO:/watch/fern|VIDEO:/watch/water', '/category/nature', '/topic/green', '/gallery?sort=new']
];
for (const [name, cards, categories, tags, filters] of siteFixtures) {
    const data = await scan(fixture(name));
    const ops = await structure(fixture(name));
    check(`${name}: card groups`, sorted(data.items.map(item => `${item.itemType}:${pathOf(item.pageUrl)}`)), cards);
    check(`${name}: categories`, sorted(ops.categories.map(op => pathOf(op.url))), categories);
    check(`${name}: tags`, sorted(ops.tags.map(op => pathOf(op.url))), tags);
    check(`${name}: filters`, sorted(ops.filters.map(op => op.url ? pathOf(op.url) : op.value)), filters);
    if (name === 'viewkey') {
        check('viewkey uses the declared lazy poster', pathOf(data.items.find(
            item => item.pageUrl.includes('viewkey=alpha'))?.posterUrl), '/images/alpha.svg');
    } else if (name === 'modal') {
        const water = data.items.find(item => pathOf(item.pageUrl) === '/watch/water');
        check('timed thumbnail opens the video, not its category', water?.title, 'Waterfall walk');
        check('timed thumbnail carries the video duration', water?.durationSeconds, 425);
        const open = ops.search?.opener?.candidates[0];
        check('modal uses real opener and correct input', !!open && ops.search.locator.candidates[0].id === 'video-query', true);
        if (open) check('opener makes the actual searchbox visible', await evaluate(`(() => {
            const c = ${JSON.stringify(open)};
            const el = c.id ? document.getElementById(c.id) : document.querySelector(c.selector);
            el.click();
            return !!document.getElementById('video-query').getClientRects().length;
        })()`), true);
    }
}
const gated = await scan(fixture('access'));
check('visible age barrier is not an empty catalogue', gated.unavailable, 'AGE');
check('cards behind a visible gate never render', gated.items.length, 0);
const hiddenGate = await scan(fixture('access').replace('.showModal()', '.close()'));
check('a closed dialog is not a barrier', hiddenGate.unavailable ?? null, null);
check('a closed dialog does not hide otherwise discoverable cards', hiddenGate.items.length, 1);

const idFor = url => new URL(url).pathname.split('/').pop();
const listIds = (prefix, length) => Array.from({length}, (_, index) => prefix + (index + 1));
const videoCards = length => listIds('dom-', length).map(id => `<article class="video-card">
<h2><a href="/watch/${id}">Identical title</a></h2><span>3:00</span></article>`).join('');
const plainList = count => `<!doctype html><main><section>${videoCards(count)}</section></main>`;
const sixtyOne = await scan(plainList(61));
check('same group retains all 61 cards', sixtyOne.items.map(item => idFor(item.pageUrl)).join(), listIds('dom-', 61).join());
check('scan actually uses multiple portions', sixtyOne.chunks > 1, true);
check('discovery reports actual cursor progress', sixtyOne.progress >= 61, true);
const jsonVideo = id => ({'@type': 'VideoObject', name: id, url: `/watch/${id}`, duration: 'PT3M',
    thumbnailUrl: `/images/${id}.svg`, description: 'description text '.repeat(100)});
const records = [...listIds('dom-', 5), ...listIds('json-', 325)].map(id => ({
    '@type': 'ListItem', item: jsonVideo(id),
}));
const richList = plainList(301) + `<script type="application/ld+json">${JSON.stringify({
    '@graph': [{'@type': 'CollectionPage', mainEntity: {'@type': 'ItemList', itemListElement: records}}],
})}</script>`;
const expected = [...listIds('dom-', 301), ...listIds('json-', 325)].join();
const rich = await scan(richList);
check('overlap, same title/length distinct IDs and tail', rich.items.map(item => idFor(item.pageUrl)).join(), expected);
check('later metadata fills earlier card poster', pathOf(rich.items[0]?.posterUrl), '/images/dom-1.svg');
check('large JSON-LD script has no source error', rich.errors.length, 0);
const smallRich = await scan(richList, 7);
check('forced small portions retain exact order', smallRich.items.map(item => idFor(item.pageUrl)).join(), expected);
const micro = await scan('<!doctype html><main>' + listIds('micro-', 120).map(id =>
    `<div itemscope itemtype="https://schema.org/VideoObject">
     <meta itemprop="url" content="/watch/${id}"><span itemprop="name">${id}</span></div>`).join('') + '</main>');
check('microdata-only tail retained', micro.items.map(item => idFor(item.pageUrl)).join(), listIds('micro-', 120).join());
const navTail = '<nav>' + listIds('menu-', 5100).map(id => `<a href="/genre/${id}">Menu ${id}</a>`).join('') + '</nav>';
const tail = await scan(`<!doctype html>${navTail}${plainList(1)}`);
check('last card after 5000 navigation anchors', tail.items.map(item => idFor(item.pageUrl)).join(), 'dom-1');
const relatedScope = await scan(`<!doctype html>${plainList(2)}
<section aria-label="Related videos"><h2>Related videos</h2><article><h3><a href="/watch/last">Related clip</a></h3></article></section>`,
48, 'related');
check('related scope only traverses confirmed block', relatedScope.items.map(item => idFor(item.pageUrl)).join(), 'last');

const paging = await structure(`<!doctype html><main><article><h2><a href="/watch/one">One</a></h2></article></main>
<footer><nav aria-label="Pagination"><span aria-current="page">2</span><a href="/page/1">1</a>
<a href="/page/3">3</a><a href="/page/4">4</a></nav></footer>`);
check('page navigation follows selected position', pathOf(paging.pagination?.url), '/page/3');
const dynamicModal = `<!doctype html>
<button type="button" aria-controls="dynamic-search"
onclick="const d=document.getElementById('dynamic-search');d.innerHTML='<form class=search-form><input type=search name=q></form>';d.showModal()">Search videos</button>
<dialog id="dynamic-search"></dialog>`;
const checkModalSearch = async (label, html) => {
    const {search} = await structure(html);
    check(`${label} enables metadata search before opening`, await evaluate('UVDiscovery.hasSearchControl()'), true);
    check(`${label} keeps the real opener`, !!search?.opener, true);
    if (search?.opener) check(`${label} locates the newly created search field`, await evaluate(`(() => {
        const a = ${JSON.stringify(search.opener.candidates[0])};
        const i = ${JSON.stringify(search.locator.candidates[0])};
        document.querySelector(a.selector).click();
        return document.querySelector(i.selector)?.name;
    })()`), 'q');
};
await checkModalSearch('controlled modal', dynamicModal);
await checkModalSearch('recognizable modal', dynamicModal.replace('aria-controls="dynamic-search"', 'class="open-search-modal"'));
const declarativeNext = await structure(`<!doctype html><head><link rel="next" href="/page/4"></head>
<body><main><a href="/watch/one">One</a></main></body>`);
check('head rel next', pathOf(declarativeNext.pagination?.url), '/page/4');
const boundedControls = await structure(`<!doctype html><main>
<section>${videoCards(40)}</section>
<nav aria-label="Categories"><a href="/genre/action">Action</a></nav>
<form role="search"><input id="late-q" type="search" name="q"></form>
<select name="genre"><option value="Action">Action</option></select>
<a href="/tag/comedy" rel="tag">Comedy</a>
</main>`, {maxElements: 1});
check('bounded heuristics still leave the search actionable', boundedControls.search?.locator.candidates[0].id, 'late-q');
check('bounded heuristics still retain the explicit category', pathOf(boundedControls.categories[0]?.url), '/genre/action');
check('bounded heuristics still retain the genre filter', boundedControls.filters.length, 1);
check('bounded heuristics still retain the explicit tag', pathOf(boundedControls.tags[0]?.url), '/tag/comedy');
const clickNext = await structure(`<!doctype html><main><section class="feed">
<article><h2><a href="/watch/one">One</a></h2></article>
<button type="button" disabled>Load more</button><a rel="next" href="#next">Next</a></section></main>`);
check('anchor action is not a navigation URL', clickNext.pagination?.url, null);
check('anchor action is a real click', clickNext.pagination?.interaction, 'CLICK');
const exactOps = await structure(`<!doctype html><main><div class="tags">
<a href="/tag/topic?return=/search/#first">First</a><a href="/tag/topic?return=/search/#second">Second</a>
<a href="/tag/raw?return=/search/">Raw</a></div>
<a rel="next" href="/page/2/?return=/search/#results">Next</a></main>`);
check('distinct fragment destinations remain distinct operations', exactOps.tags.map(op => op.url).join('|'),
    ['tag/topic?return=/search/#first', 'tag/topic?return=/search/#second', 'tag/raw?return=/search/']
        .map(path => origin + path).join('|'));
check('action locator keeps the real destination', exactOps.tags[0]?.locator.candidates[0].href,
    origin + 'tag/topic?return=/search/#first');
check('pagination keeps path, query and fragment', exactOps.pagination?.url, origin + 'page/2/?return=/search/#results');
const sameNext = await structure(`<!doctype html><main><a rel="next" href="${origin}">Next</a></main>`);
check('current document pagination still uses a click', sameNext.pagination?.url, null);
const sentinel = await structure(`<!doctype html><main><section class="feed" style="height:100px;overflow:auto">
<article style="height:400px"><h2><a href="/watch/one">One</a></h2></article>
<div data-sentinel style="height:1px"></div></section></main>`);
check('nested sentinel is a scroll action', sentinel.pagination?.interaction, 'SCROLL');
const windowListing = `<!doctype html><main><div class="dynamic-video-section">
<div>${videoCards(4)}</div></div><div class="home-infinite-scroll-loader" hidden></div>
<div class="home-feed-videos-wrapper"><div id="scrollTrigger"></div></div></main>
<footer style="height:300vh">Other sections</footer>`;
await openPage(windowListing);
await evaluate(structureSource + '\n;true');
const windowProbe = await evaluate(`(() => {
    const next = UVDiscovery.scanStructure({probe:true}).pagination;
    return {action: next?.interaction, target: next?.locator.candidates[0]?.id};
})()`);
check('site-owned window loader allows a scroll probe', windowProbe.action, 'SCROLL');
check('window pagination targets the site sentinel, not the document edge', windowProbe.target, 'scrollTrigger');
await openPage(windowListing.replace('<div id="scrollTrigger"></div>', ''));
const staticWindow = await evaluate(structureSource + '\n;UVDiscovery.scanStructure({probe:true}).pagination;');
check('a spinner without a next control or sentinel does not page', staticWindow, null);
await openPage(`<!doctype html><main><section class="feed">${videoCards(205)}</section></main>`);
const observation = fs.readFileSync('assets/interaction.js', 'utf8');
await evaluate(coreSource + '\n' + observation + '\nUVInteraction.start();');
await evaluate(`(() => {
    const card = document.querySelector('.video-card');
    const title = card.querySelector('a');
    title.firstChild.data = 'Searching…';
    title.replaceChildren(Object.assign(document.createElement('span'), {textContent:'Still searching…'}));
    card.insertAdjacentHTML('beforeend', '<a class="model-name" href="/model/new">New profile</a>');
})()`);
check('text and secondary link updates do not commit old video URLs', (await evaluate('UVInteraction.state()')).revision, 0);
await evaluate(`document.querySelector('.video-card h2').innerHTML = '<a href="/watch/dom-1">Redrawn title</a>'; true;`);
check('redrawing a title link at the same destination does not commit', (await evaluate('UVInteraction.state()')).revision, 0);
await evaluate(`document.querySelector('.model-name').href = '/model/revised'; true;`);
check('replacing a secondary href does not commit', (await evaluate('UVInteraction.state()')).revision, 0);
await evaluate(`document.querySelector('[href="/watch/dom-204"]').href = '/watch/reused'; true;`);
const changedTail = await evaluate('UVInteraction.state()');
check('tail href replacement changes revision', changedTail.revision > 0, true);
await evaluate(`document.querySelector('main').insertAdjacentHTML('beforebegin','<nav><a href="/genre/new">New</a></nav>'); true;`);
check('unrelated navigation cannot commit a feed', (await evaluate('UVInteraction.state()')).revision, changedTail.revision);
await evaluate(`document.querySelector('.feed').insertAdjacentHTML('beforeend',
    '<article class="video-card"><h2><a href="/watch/added">Added clip</a></h2></article>'); true;`);
check('a genuinely added card changes the revision', (await evaluate('UVInteraction.state()')).revision > changedTail.revision, true);
const beforeEmpty = await evaluate('UVInteraction.state()');
await evaluate(`document.querySelector('.feed').innerHTML = '<p role="status">Searching…</p>'; true;`);
check('a loading message does not commit', (await evaluate('UVInteraction.state()')).revision, beforeEmpty.revision);
await evaluate(`document.querySelector('[role=status]').firstChild.data = 'No results found'; true;`);
const emptySearch = await evaluate('UVInteraction.state()');
check('an explicit no-results message confirms the empty search', emptySearch.empty && emptySearch.revision > beforeEmpty.revision, true);

const details = await structure(`<!doctype html><base href="${origin}"><main><a href="/doc/privacy">Подробнее</a><a href="/doc/rules">Подробнее</a></main>`);
check('a details link is not load-more', details.pagination, null);

const manyCategories = await structure(`<!doctype html><base href="${origin}"><nav>${Array.from({length: 130}, (_, i) => `<a href="/catalog/section${i}">Section ${i}</a>`).join('')}</nav><main></main>`);
check('all categories are exposed', manyCategories.categories.length, 130);
const manyTags = await structure(`<!doctype html><base href="${origin}"><main>${Array.from({length: 130}, (_, i) => `<a href="/tag/topic${i}">#Topic${i}</a>`).join('')}</main>`);
check('all tags are exposed', manyTags.tags.length, 130);
const manyFilters = await structure(`<!doctype html><base href="${origin}"><main>${Array.from({length: 130}, (_, i) => `<select aria-label="Filter ${i}"><option>All</option></select>`).join('')}</main>`);
check('all filters are exposed', manyFilters.filters.length, 130);

const detailSource = [scanSource, structureSource, fs.readFileSync('assets/discovery-detail.js', 'utf8')].join('\n');
await openPage(fixture('detail'));
await evaluate(detailSource + '\ntrue');
const detail = await evaluate('UVDiscovery.scanDetail()');
check('details come from the current mainEntity', detail.title, 'Night walk');
check('details have a plain description', detail.description, 'A walk at night.');
check('metadata keeps roles, real targets, and order', detail.links.map(link =>
    `${link.role}:${link.label}:${link.url ? pathOf(link.url) + new URL(link.url).hash : '-'}`).join('|'),
    'ACTOR:Анна:/actors/anna|DIRECTOR:Анна:-|TAG:Ночь:/tags/night|CATALOG:Night walks:/search?q=night|TAG:Ночь:/tags/blue-night' +
    '|TAG:Forest:/#/tags/forest|TAG:Twilight:/search?topic=twilight&sort=new#results');
check('disabled and decorative search controls do not enable fallback', detail.canSearch, false);
check('disabled fields and fake or disabled openers are not listing search', await evaluate('UVDiscovery.scanStructure().search'), null);
check('enabled site search supports fallback', await evaluate(`(() => {
    const input = document.querySelector('form[role=search] input');
    input.disabled = false;
    const available = UVDiscovery.scanDetail().canSearch;
    input.disabled = true;
    return available;
})()`), true);
check('hidden related panel has a site action', detail.relatedAction?.value, 'related-open');
check('hidden related candidates do not render', detail.related.length, 0);
await evaluate(`document.querySelector('[aria-controls="next-clips"]').click(); true;`);
const recs = new Set();
let relatedCursor = null;
do {
    const current = await evaluate(`UVDiscovery.scanDetail({cursor:${JSON.stringify(relatedCursor)}})`);
    current.related.forEach(card => recs.add(pathOf(card.pageUrl)));
    relatedCursor = current.relatedCursor;
} while (relatedCursor);
check('actual related tab reveals only its own cards', [...recs].join('|'), '/watch/fern|/watch/stream');
await evaluate(`document.getElementById('next-clips').remove(); document.querySelector('[aria-controls="next-clips"]').remove();
    history.replaceState(null, '', '/?fresh-detail=1'); true;`);
const freshDetail = await evaluate('UVDiscovery.scanDetail()');
check('detail records the current SPA page', pathOf(freshDetail.pageUrl), '/?fresh-detail=1');
check('no related signal is not a generic shelf', freshDetail.related.length === 0 && !freshDetail.relatedAction, true);
await evaluate(`history.replaceState(null, '', '/'); true;`);

await openPage(`<!doctype html><main><article><div class="video"><h1>Forest path</h1>
<span itemprop="director">Sam</span></div><div itemprop="description"><a href="/collections/woods">Woods</a></div>
<a itemprop="actor" href="/actors/lee">Lee</a><article class="video-card"><span itemprop="actor">Other</span></article>
</article></main>`);
const wrappedDetail = await evaluate(detailSource + '\nUVDiscovery.scanDetail();');
check('heading wrapper does not hide sibling article metadata or admit another card', wrappedDetail.links.map(link =>
    `${link.role}:${link.label}:${pathOf(link.url) || '-'}`).join('|'),
    'DIRECTOR:Sam:-|ACTOR:Lee:/actors/lee|CATALOG:Woods:/collections/woods');

const searchGrid = await scan(`<!doctype html><base href="${origin}"><main><div class="search_results">
<a href="/post/aaaaaaaa"><img src="/one.jpg"><span>First clip</span></a>
<a href="/post/bbbbbbbb"><img src="/two.jpg"><span>Second clip</span></a>
<a href="/post/cccccccc"><img src="/three.jpg"><span>Third clip</span></a></div></main>`);
check('search result grid is content, not page chrome', searchGrid.items.map(item => pathOf(item.pageUrl)).join('|'),
    '/post/aaaaaaaa|/post/bbbbbbbb|/post/cccccccc');

const filterBar = await structure(`<!doctype html><base href="${origin}"><main>
<div class="blog_sort_div"><strong>Show:</strong><a href="/list?fl=top"><span class="bs_sel">Top</span></a><a href="/list?fl=all">All</a></div>
<div class="blog_sort_div"><strong>Sort by:</strong><a href="/list?so=new">New</a><a href="/list?so=top"><span class="bs_sel">Top</span></a></div>
<div class="vocontainer_div"><label class="vocontainer">Vids Only<input type="checkbox" style="width:0;height:0;opacity:0"><span class="checkmark"></span></label></div>
</main>`);
const byKindGroup = (kind, group) => filterBar.filters.filter(op => op.kind === kind && op.group === group);
const showOps = byKindGroup('FILTER', 'Show'), sortOps = byKindGroup('SORT', 'Sort by');
check('show links become one filter choice group', showOps.map(op => `${op.control}:${op.option}:${op.active}`).join('|'),
    'OPTIONS:Top:true|OPTIONS:All:false');
check('sort links keep their sort kind and active value', sortOps.map(op => `${op.control}:${op.option}:${op.active}`).join('|'),
    'OPTIONS:New:false|OPTIONS:Top:true');
const vidsOnly = filterBar.filters.find(op => op.label === 'Vids Only');
check('hidden checkbox is a toggle filter with a visible label target',
    `${vidsOnly?.kind}:${vidsOnly?.control}:${vidsOnly?.interaction}:${!!vidsOnly?.locator?.candidates?.[0]?.selector}`, 'FILTER:TOGGLE:TOGGLE:true');
check('toggle filter clicks the visible label and flips its input', await evaluate(`(() => {
    const op = ${JSON.stringify(vidsOnly)};
    const label = document.querySelector(op.locator.candidates[0].selector);
    const input = label.querySelector('input');
    label.click();
    return input.checked;
})()`), true);

const catalogLinks = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article data-video-id="1"><a href="/view_video.php?viewkey=a"><img src="/a.jpg" alt="A"></a>
<h2><a href="/view_video.php?viewkey=a">Clip A</a></h2><a class="uploaderLink" href="/model/ann">Ann</a></article>
<article><a href="/view_video.php?viewkey=b"><img src="/b.jpg" alt="B"></a>
<h2><a href="/view_video.php?viewkey=b">Clip B</a></h2><a href="/pornstar/bob">Bob</a></article>
<div class="block_header"><div class="splitter_block_header"><span>Top PornStars</span></div>
<a href="/Lana-Rhoades">Lana Rhoades7929</a><a href="/Riley-Reid">Riley Reid6678</a></div>
</div></main>`);
check('modules inside cards and model lists become catalogues', sorted(catalogLinks.items.map(
    item => `${item.itemType}:${pathOf(item.pageUrl)}`)),
    'CATALOG:/Lana-Rhoades|CATALOG:/Riley-Reid|CATALOG:/model/ann|CATALOG:/pornstar/bob|' +
    'VIDEO:/view_video.php?viewkey=a|VIDEO:/view_video.php?viewkey=b');
check('model catalogue title drops its glued counter', catalogLinks.items.find(
    item => pathOf(item.pageUrl) === '/Lana-Rhoades')?.title, 'Lana Rhoades');

const ads = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<a href="/watch/real1"><img src="/r1.jpg">Real one</a>
<a href="/watch/real2"><img src="/r2.jpg">Real two</a>
<a class="ad-slot" href="/watch/ad1"><img src="/a1.jpg">Advert one</a>
<article><a href="/watch/ad2"><img src="/a2.jpg">Promoted clip</a><span>Sponsored</span></article>
</div></main>`);
check('advert cards are left out of the listing', ads.items.map(item => pathOf(item.pageUrl)).join('|'),
    '/watch/real1|/watch/real2');

await openPage(`<!doctype html><base href="${origin}"><main><article><h1>Main clip</h1><video src="/a.mp4"></video></article>
<div id="related"><ul id="relatedVideos">
<li><a href="/view_video.php?viewkey=one"><img src="/one.jpg"></a><div class="title"><a href="/view_video.php?viewkey=one">Clip One</a></div></li>
<li><a href="/view_video.php?viewkey=two"><img src="/two.jpg"></a><div class="title"><a href="/view_video.php?viewkey=two">Clip Two</a></div></li>
</ul></div></main>`);
await evaluate(detailSource + '\ntrue');
const nestedRelated = await evaluate('UVDiscovery.scanDetail()');
check('related block is found by its id and class even without a heading',
    nestedRelated.related.map(card => pathOf(card.pageUrl)).join('|'),
    '/view_video.php?viewkey=one|/view_video.php?viewkey=two');

await openPage(`<!doctype html><base href="${origin}"><main><article><h1>Main clip</h1><video src="/a.mp4"></video></article>
<a href="/post/aaaaaaaa"><img src="/one.jpg" alt="Rel one">Rel one</a>
<a href="/post/bbbbbbbb"><img src="/two.jpg" alt="Rel two">Rel two</a></main>`);
await evaluate(detailSource + '\ntrue');
const fallbackRelated = await evaluate('UVDiscovery.scanDetail()');
check('pages without a related block fall back to other visible cards',
    fallbackRelated.related.map(card => pathOf(card.pageUrl)).join('|'), '/post/aaaaaaaa|/post/bbbbbbbb');

console.log(fails ? `\n${fails} FAILED` : '\nall discovery expectations pass');
socket.close();
process.exit(fails ? 1 : 0);
