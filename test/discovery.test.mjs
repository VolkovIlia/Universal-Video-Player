// node test/discovery.test.mjs
// Runs the real discovery scripts in the Pixel's WebView against synthetic, host-independent pages.
// The app must have one channel open (its WebView is the only CDP page target).
import fs from 'node:fs';
import {execFileSync} from 'node:child_process';

const adb = process.env.ADB || `${process.env.HOME}/Android/Sdk/platform-tools/adb`;
if (!process.env.CDP_PORT) {
    const pid = execFileSync(adb, ['shell', 'pidof', 'me.champdev.weblock'], {encoding: 'utf8'}).trim();
    if (!pid) throw new Error('Open any channel in AnantPlay first: the app is not running');
    try { execFileSync(adb, ['forward', '--remove', 'tcp:9222'], {stdio: 'ignore'}); } catch (error) { /* no old tunnel */ }
    execFileSync(adb, ['forward', 'tcp:9222', `localabstract:webview_devtools_remote_${pid}`]);
}
const port = process.env.CDP_PORT || '9222';
const scanSource = fs.readFileSync('assets/discovery.js', 'utf8') + '\n' +
    fs.readFileSync('assets/discovery-metadata.js', 'utf8');
const structureSource = fs.readFileSync('assets/discovery.js', 'utf8') + '\n' +
    fs.readFileSync('assets/discovery-structure.js', 'utf8');
const pages = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
const page = pages.find(candidate => candidate.type === 'page');
if (!page) throw new Error('Open any channel in AnantPlay first: no WebView page target found');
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
const scan = async html => {
    await openPage(html);
    const raw = await evaluate(scanSource + '\n;JSON.stringify(UVDiscovery.scan({}));');
    return JSON.parse(raw);
};
const structure = async html => {
    await openPage(html);
    const raw = await evaluate(structureSource + '\n;JSON.stringify(UVDiscovery.scanStructure({}));');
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
check('generic titles stay with their own card', generic.items.map(item => item.title).join('|'),
    'Generic title 1|Generic title 2|Generic title 3|Generic title 4');
check('generic cards do not share the first poster', new Set(generic.items.map(item => item.posterUrl)).size, 4);
check('srcset picks the largest image', /large\.jpg$/.test(generic.items[0]?.posterUrl || ''), true);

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

const cssPoster = await scan(`<!doctype html><base href="${origin}"><main><div class="grid"><article><a href="/video/css"><div style="background-image:-webkit-linear-gradient(top, rgb(67, 73, 88), rgb(25, 27, 33))"><span>CSS card</span></div></a><h2><a href="/video/css">CSS card</a></h2></article></div></main>`);
check('a CSS gradient is not a poster', cssPoster.items[0]?.posterUrl, 'null');

const classified = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article><a href="/model/one"><img src="/one.jpg" alt="Model"></a><h2><a href="/model/one">Model page</a></h2></article>
<article><a href="/watch/two"><img src="/two.jpg" alt="Video"></a><h2><a href="/watch/two">A video</a></h2></article>
<article><a href="/search?q=three"><img src="/three.jpg" alt="Search"></a><h2><a href="/search?q=three">Search page</a></h2></article>
<article><a href="/category/four"><img src="/four.jpg" alt="Category"></a><h2><a href="/category/four">Category page</a></h2></article>
</div></main>`);
check('catalogue cards are marked', classified.items.map(item => item.catalog ? 'c' : 'v').join(''), 'cvcc');

const mix = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article><a href="/video-a.html"><img src="/a.jpg" alt="Video A"></a><h2><a href="/video-a.html">Video A</a></h2></article>
<article><a href="/video-b.html"><img src="/b.jpg" alt="Video B"></a><h2><a href="/video-b.html">Video B</a></h2></article>
<article><a href="/video-c.html"><img src="/c.jpg" alt="Video C"></a><h2><a href="/video-c.html">Video C</a></h2></article>
<article><a href="/shorties"><span>Shorties</span></a><h2><a href="/shorties">Shorties</a></h2></article>
</div></main>`);
check('a posterless route beside real posters is a catalogue', mix.items.find(item => item.pageUrl.endsWith('/shorties'))?.catalog, true);

const textOnly = await scan(`<!doctype html><base href="${origin}"><main><div class="grid">
<article><a href="/episode-one.html"><span>Episode one</span></a><h2><a href="/episode-one.html">Episode one</a></h2></article>
<article><a href="/episode-two.html"><span>Episode two</span></a><h2><a href="/episode-two.html">Episode two</a></h2></article>
<article><a href="/episode-three.html"><span>Episode three</span></a><h2><a href="/episode-three.html">Episode three</a></h2></article>
</div></main>`);
check('an all-text video channel stays videos', textOnly.items.every(item => !item.catalog), true);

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
check('a back-to-home link is marked navigation', homeLink.items.find(item => item.title === 'Back to home page')?.evidence.navigationLike, true);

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
check('pagination labels are excluded', pager.items.every(item => item.evidence.actionLike === true), true);

const nav = await structure(`<!doctype html><base href="${origin}"><header><button>Ещё</button></header><nav aria-label="Sections"><a href="/movies">Movies</a><a href="/series">Series</a></nav><main><article><a href="/release/one">One release</a></article><a href="/tag/action">#Action</a><form role="search"><input type="search" name="q" placeholder="Search"><button type="submit">Search</button></form><select aria-label="Genre"><option value="">All</option><option value="action">Action</option><option value="drama">Drama</option></select><a rel="next" href="/page/2">Next</a></main>`);
check('generic categories found', nav.categories.map(item => item.label).sort().join('|'), 'Movies|Series');
check('a content card is not a category chip', nav.categories.some(item => item.label === 'One release'), false);
check('generic tags found', nav.tags.map(item => item.label).join('|'), 'Action');
check('generic search found', !!nav.search, true);
check('a header menu button is not load-more', nav.pagination?.url.endsWith('/page/2'), true);
check('generic filter found', nav.filters.some(item => (item.label || '').startsWith('Genre')), true);
check('every select option is selectable', nav.filters.filter(item => (item.label || '').startsWith('Genre ·')).length, 3);
check('select values are carried', nav.filters.find(item => (item.label || '').includes('Action'))?.value, 'action');

const details = await structure(`<!doctype html><base href="${origin}"><main><a href="/doc/privacy">Подробнее</a><a href="/doc/rules">Подробнее</a></main>`);
check('a details link is not load-more', details.pagination, null);

const manyCategories = await structure(`<!doctype html><base href="${origin}"><nav>${Array.from({length: 130}, (_, i) => `<a href="/catalog/section${i}">Section ${i}</a>`).join('')}</nav><main></main>`);
check('all categories are exposed', manyCategories.categories.length, 130);
const manyTags = await structure(`<!doctype html><base href="${origin}"><main>${Array.from({length: 130}, (_, i) => `<a href="/tag/topic${i}">#Topic${i}</a>`).join('')}</main>`);
check('all tags are exposed', manyTags.tags.length, 130);
const manyFilters = await structure(`<!doctype html><base href="${origin}"><main>${Array.from({length: 130}, (_, i) => `<select aria-label="Filter ${i}"><option>All</option></select>`).join('')}</main>`);
check('all filters are exposed', manyFilters.filters.length, 130);

console.log(fails ? `\n${fails} FAILED` : '\nall discovery expectations pass');
socket.close();
process.exit(fails ? 1 : 0);
