import {execFileSync} from 'node:child_process';
import {mkdtempSync, readFileSync, rmSync} from 'node:fs';
import {createServer} from 'node:http';
import {tmpdir} from 'node:os';
import {join} from 'node:path';

const origin = 'http://127.0.0.1:8765';
const temp = mkdtempSync(join(tmpdir(), 'channel-phone-'));
process.on('exit', () => rmSync(temp, {recursive: true, force: true}));
process.on('SIGINT', () => process.exit());
process.on('SIGTERM', () => process.exit());
const clips = {};
const posters = {};
const encoders = execFileSync('ffmpeg', ['-hide_banner', '-encoders'], {encoding: 'utf8'});
const h264 = /\blibx264\b/.test(encoders) ? 'libx264' : 'libopenh264';
for (const color of ['blue', 'green']) {
    const path = join(temp, `${color}.mp4`);
    execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-f', 'lavfi', '-i',
        `color=c=${color}:s=320x180:d=3`, '-c:v', h264, '-pix_fmt', 'yuv420p',
        '-movflags', '+faststart', path]);
    clips[`/${color}.mp4`] = readFileSync(path);
    const png = join(temp, `${color}.png`);
    execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-f', 'lavfi', '-i',
        `color=c=${color}:s=320x180`, '-frames:v', '1', '-threads', '1', '-update', '1', png]);
    posters[color] = readFileSync(png);
}
const long = join(temp, 'long-blue.mp4');
execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-stream_loop', '12',
    '-i', join(temp, 'blue.mp4'), '-c', 'copy', '-movflags', '+faststart', long]);
clips['/long-blue.mp4'] = readFileSync(long);
const playlist = join(temp, 'stream.m3u8');
execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-i', long, '-c', 'copy',
    '-hls_time', '6', '-hls_playlist_type', 'vod', '-hls_segment_filename', join(temp, 'part-%03d.ts'), playlist]);
const detailPage = readFileSync(new URL('fixtures/channel/detail.html', import.meta.url), 'utf8');
const scripted = detailPage.replace('<video controls src="/blue.mp4"></video>', `<script>
    window.flashvars_fixture = {mediaDefinitions:[
        {videoUrl:'/long-blue.mp4',quality:'720',format:'mp4'},
        {videoUrl:'/green.mp4',quality:'360',format:'mp4'}]};
</script>`);
const pages = Object.fromEntries(['viewkey', 'video-index', 'modal', 'access'].map(name =>
    [`/${name}`, readFileSync(new URL(`fixtures/channel/${name}.html`, import.meta.url))]));
const text = (response, body, status = 200, type = 'text/html; charset=utf-8') => {
    response.writeHead(status, {'Content-Type': type, 'Cache-Control': 'no-store'});
    response.end(body);
};
const html = (title, body) => `<!doctype html><meta charset="utf-8"><title>${title}</title>${body}`;
const poster = `<svg xmlns="http://www.w3.org/2000/svg" width="320" height="180"><rect width="100%" height="100%" fill="#245595"/></svg>`;
const listing = `<main><article><h2><a href="/watch/fern">Fern grove</a></h2></article></main>`;
const view = (title, color) => html(title, `<main><h1>${title}</h1><video controls src="/${color}.mp4"></video></main>`);
const cards = ids => ids.map(id => `<article class="video-card"><h2><a href="/watch/${id}">Clip ${id}</a></h2></article>`).join('');
const large = size => html(`Catalogue ${size}`, '<main><section class="feed">' +
    Array.from({length: size}, (_, index) => {
        const id = index + 1;
        return `<article class="video-card"><a href="/watch/${id}"><img data-src="/poster/${id}.png"></a>
            <h2><a href="/watch/${id}">Clip ${id}</a></h2></article>`;
    }).join('') + '</section></main>');
const pager = page => html(`Paged ${page}`, `<main>${cards(page === 3 ? [3] : [1, 2])}</main>` +
    (page < 3 ? `<footer><nav aria-label="Pagination">
       <a rel="next" href="/paged?page=${page + 1}">Next</a></nav></footer>` : ''));
const sections = url => {
    const second = url.searchParams.has('page');
    const ids = Array.from({length: 24}, (_, index) => (second ? 25 : 1) + index);
    const reference = second || url.searchParams.has('sparse') ? '' :
        '<article><h2><a href="/reference">Reference</a></h2></article>';
    const next = new URL(url);
    next.searchParams.set('page', '2');
    const pager = second ? '' : `<footer><a rel="next" href="${next.href.replaceAll('&', '&amp;')}">Next</a></footer>`;
    const collection = second ? 'Second collection' : 'Family collection';
    return html('Mixed sections', `<main>${cards(ids)}
        <article><h2><a href="/collections/${second ? 'second' : 'family'}">${collection}</a></h2></article>
        ${reference}${pager}</main>`);
};
const ajax = html('AJAX feed', `<main><section class="feed" data-results>
    ${cards([10, 11])}<button id="load">Load more</button></section></main>
    <script>
      let page = 1;
      document.getElementById('load').onclick = () => {
        fetch('/ajax-log?page=' + ++page);
        setTimeout(() => {
          const el = document.querySelector('.video-card:nth-child(2) a');
          el.href = '/watch/' + (10 + page);
          el.textContent = 'Clip ' + (10 + page);
          if (page === 3) document.getElementById('load').disabled = true;
        }, 120);
      };
    </script>`);
const backFeed = html('Back feed', `<nav><a href="/categories/branch">Branch</a></nav>
<main><section class="feed" data-results>${cards(Array.from({length: 24}, (_, i) => i + 1))}
  <button id="advance">Load more</button></section></main>
<script>
  let page = 1;
  document.getElementById('advance').onclick = event => {
    const button = event.currentTarget;
    fetch('/back-log?page=' + ++page);
    for (let i = (page - 1) * 24 + 1; i <= page * 24; i++) {
      const row = document.createElement('article');
      const heading = document.createElement('h2');
      const link = document.createElement('a');
      const scenario = new URLSearchParams(location.search).get('scenario');
      link.href = i === 25 && (scenario === 'renew' || scenario === 'slow')
        ? '/watch/' + scenario : '/watch/' + i;
      link.textContent = 'Clip ' + i;
      heading.append(link);
      row.append(heading);
      button.before(row);
    }
    if (page === 3) button.disabled = true;
  };
</script>`);
const scrollFeed = named => html('Scrolling feed', `<style>#scroll-feed article { height:96px }</style><main>
<section id="scroll-feed" class="feed" data-scroll-container style="height:140px;overflow:auto">
${cards([701, 702, 703])}
<div id="edge" ${named ? 'data-sentinel' : ''} style="height:1px"></div>
</section></main>
<script>
  const list = document.getElementById('scroll-feed');
  let done = false;
  list.addEventListener('scroll', () => {
    if (done || list.scrollTop < 10) return;
    done = true;
    fetch('/scroll-log?mode=${named ? 'named' : 'probe'}');
    const end = document.getElementById('edge');
    end.insertAdjacentHTML('beforebegin', ${JSON.stringify(cards([704]))});
    end.remove();
  });
</script>`);
// The live page keeps its viewport at the pre-append offset as new sections push the sentinel down.
const windowFeed = html('Window scroll', `<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html { overflow-anchor:none } .dynamic-video-section article { height:360px }</style><main>
<section class="dynamic-video-section"><div>${cards([711,712,713])}</div></section>
<div class="home-infinite-scroll-loader" hidden></div>
<div class="home-feed-videos-wrapper"><div id="scrollTrigger"></div></div></main>
<footer style="height:150vh">Other sections</footer>
<script>
  const section = document.querySelector('.dynamic-video-section > div');
  const trigger = document.getElementById('scrollTrigger');
  let next = 714;
  new IntersectionObserver(entries => {
    if (next > 715 || !entries.some(entry => entry.isIntersecting)) return;
    fetch('/scroll-log?mode=window&card=' + next);
    const card = document.createElement('article');
    const heading = document.createElement('h2');
    const link = document.createElement('a');
    link.href = '/watch/' + next;
    link.textContent = 'Clip ' + next++;
    heading.append(link);
    card.append(heading);
    section.append(card);
    if (next > 715) trigger.remove();
  }, {rootMargin:'100px', threshold:0.1}).observe(trigger);
</script>`);
let failedPages = 0;
let renewals = 0;
const retryPage = html('Retry first', `<main>${cards([801])}<nav aria-label="Pagination">
    <a rel="next" href="/retry-page?page=2">Next</a></nav></main>`);
const queryRace = html('Query race', `<form role="search" action="/find">
    <input type="search" name="q" placeholder="Search videos"><button>Go</button></form>
    <main>${cards([900])}<nav aria-label="Pagination">
    <a rel="next" href="/query-race?page=2">Next</a></nav></main>`);
const slowSearch = html('Slow search', `<form role="search">
    <input type="search" name="q" placeholder="Search videos"><button>Go</button></form>
    <main class="results">${cards([910])}</main>
    <script>
      document.querySelector('form').addEventListener('submit', event => {
        event.preventDefault();
        const q = new URLSearchParams(new FormData(event.currentTarget)).toString();
        fetch('/slow-search-result?' + q).then(response => response.text()).then(markup => {
          document.querySelector('main').innerHTML = markup;
        });
      });
    </script>`);
const media = (request, response, data) => {
    const range = /^bytes=(\d+)-(\d*)$/.exec(request.headers.range || '');
    if (!range) {
        response.writeHead(200, {'Content-Type': 'video/mp4', 'Accept-Ranges': 'bytes', 'Content-Length': data.length});
        response.end(data);
        return;
    }
    const start = Number(range[1]);
    const end = range[2] ? Math.min(Number(range[2]), data.length - 1) : data.length - 1;
    if (start > end) {
        response.writeHead(416, {'Content-Range': `bytes */${data.length}`}).end();
        return;
    }
    response.writeHead(206, {'Content-Type': 'video/mp4', 'Accept-Ranges': 'bytes',
        'Content-Range': `bytes ${start}-${end}/${data.length}`, 'Content-Length': end - start + 1});
    response.end(data.subarray(start, end + 1));
};
const qaVersion = process.env.PHONE_QA_VERSION;
const qaAsset = qaVersion ? `AnantPlay-Android-v${qaVersion}.apk` : null;
const qaApk = process.env.PHONE_QA_APK && qaAsset ? readFileSync(process.env.PHONE_QA_APK) : null;
const fork = 'VolkovIlia/Universal-Video-Player';
const qaReleases = () => {
    if (!qaApk) return [];
    const tag = `fork-v${qaVersion}`;
    return [{tag_name: tag, draft: false, prerelease: false, body: 'Phone QA update',
        assets: [{name: qaAsset, state: 'uploaded', size: qaApk.length,
            browser_download_url: `https://github.com/${fork}/releases/download/${tag}/${qaAsset}`}]}];
};
const searches = new Map();
const catalog = (url, response) => {
    const [, type, extra] = /^\/catalog\/(movie|series)\/top\/(.*)\.json$/.exec(url.pathname) || [];
    if (!type) return false;
    const args = new URLSearchParams(extra);
    const query = args.get('search');
    const skip = Number(args.get('skip') || 0);
    const key = `${query}:${type}:${skip}`;
    const request = (searches.get(key) || 0) + 1;
    searches.set(key, request);
    console.log(JSON.stringify({query, type, skip, request}));
    if (query === 'independent' && type === 'movie' && request === 1) {
        text(response, '{}', 503, 'application/json');
        return true;
    }
    const short = query === 'short' || type === 'series';
    const start = skip === 0 || query === 'repeat' ? 1 : short ? 4 : 27;
    const count = skip === 0 || query === 'repeat' ? (short ? 3 : 27) : skip === (short ? 3 : 27) ? (short ? 2 : 8) : 0;
    const ids = Array.from({length: count}, (_, i) => start + i);
    text(response, JSON.stringify({metas: ids.map(id => ({
        id: 'tt9000' + id, type, name: `${type === 'movie' ? 'Film' : 'Series'} ${id}`, year: '2020',
        poster: `${origin}/poster/${id}.png`
    }))}), 200, 'application/json');
    return true;
};
createServer((request, response) => {
    const url = new URL(request.url, origin);
    const path = url.pathname;
    console.log(JSON.stringify({method: request.method, path, query: url.search}));
    if (path.startsWith('/catalog/') && catalog(url, response)) return;
    if (path === '/qa-index.json') return text(response, JSON.stringify({sources: [
        {id: 'qa-neutral', name: 'QA neutral sites', type: 'sites', url: `${origin}/qa-sites.json`},
        {id: 'qa-iptv', name: 'QA channels', type: 'playlist', url: `${origin}/qa-channels.m3u`}
    ]}), 200, 'application/json');
    if (path === '/qa-channels.m3u') return text(response, '#EXTM3U\n' +
        '#EXTINF:-1 tvg-id="qa-one" group-title="QA",QA Channel One\n' +
        `${origin}/hls/stream.m3u8?channel=1\n` +
        '#EXTINF:-1 tvg-id="qa-two" group-title="QA",QA Channel Two\n' +
        `${origin}/hls/stream.m3u8?channel=2\n`, 200, 'application/vnd.apple.mpegurl');
    if (path === '/qa-sites.json') return text(response, JSON.stringify({rows: {movies: [
        {name: 'Neutral page links', url: `${origin}/paged`},
        {name: 'Neutral live list', url: `${origin}/ajax`}
    ]}}), 200, 'application/json');
    if (path === '/qa-releases') return text(response, JSON.stringify(qaReleases()),
        process.env.PHONE_QA_UPDATE_OFFLINE ? 503 : 200, 'application/json');
    if (qaApk && path === `/qa-apk/${qaAsset}`) return text(response, qaApk, 200, 'application/vnd.android.package-archive');
    if (pages[path]) return text(response, pages[path]);
    if (clips[path]) return media(request, response, clips[path]);
    if (path === '/') return text(response, html('Channel QA', '<main>Channel QA</main>'));
    if (/^\/images\/[^/]+\.svg$/.test(path)) return text(response, poster, 200, 'image/svg+xml');
    if (/^\/http\/(401|403|429|451)$/.test(path)) return text(response, html('Blocked', listing), Number(path.slice(-3)));
    if (path === '/view_video.php') {
        const blue = url.searchParams.get('viewkey') === 'alpha';
        return text(response, view(blue ? 'Blue hour' : 'Green hill', blue ? 'blue' : 'green'));
    }
    if (path === '/detail-feed') return text(response, html('Detail feed', `<form role="search" action="/find">
        <input type="search" name="q" placeholder="Search videos"><button>Go</button></form>
        <main><article><h2><a href="/watch/detail">Night walk</a></h2></article></main>`));
    if (path === '/watch/detail') return text(response, detailPage.replace('/blue.mp4', '/long-blue.mp4'));
    if (path === '/watch/detail-slow') return text(response, detailPage.replace('/blue.mp4', '/long-blue.mp4')
        .replace("document.getElementById('next-clips').hidden=false",
            "setTimeout(() => document.getElementById('next-clips').hidden=false, 5000)"));
    if (path === '/detail-feed-slow') return text(response, html('Slow related shelf',
        '<main><article><h2><a href="/watch/detail-slow">Night walk</a></h2></article></main>'));
    if (path === '/watch/renew') {
        if (++renewals === 1) return text(response, html('Renew fixture',
            '<meta property="og:video:url" content="/expired.mp4"><main><h1>Renew fixture</h1></main>'));
        return text(response, view('Renewed fixture', 'green'));
    }
    if (path === '/expired.mp4') return text(response, 'expired', 403, 'text/plain');
    if (path === '/watch/slow') {
        setTimeout(() => text(response, view('Slow fixture', 'green')), 4000);
        return;
    }
    if (path === '/watch/declared') return text(response, scripted);
    if (path === '/watch/sniff') return text(response, detailPage.replace('<video controls src="/blue.mp4"></video>',
        '<script>fetch("/hls/stream.m3u8");</script>'));
    if (path === '/hls/stream.m3u8') return text(response, readFileSync(playlist), 200, 'application/vnd.apple.mpegurl');
    if (/^\/hls\/part-\d{3}\.ts$/.test(path)) {
        return text(response, readFileSync(join(temp, path.slice(path.lastIndexOf('/') + 1))), 200, 'video/mp2t');
    }
    if (path === '/actors/anna') {
        const second = url.searchParams.has('page');
        return text(response, html('Anna', `<main>${cards(second ? [302] : [301])}</main>${second ? '' :
            '<nav aria-label="Pagination"><a rel="next" href="?page=2">Next</a></nav>'}`));
    }
    if (path === '/tags/night') return text(response, html('Night tag', `<main>${cards([401])}</main>`));
    if (path === '/tags/blue-night') return text(response, html('Blue tag', `<main>${cards([402])}</main>`));
    if (path === '/search') {
        const twilight = url.searchParams.get('topic') === 'twilight' && url.searchParams.get('sort') === 'new';
        return text(response, html('Night walks', `<main>${cards(twilight ? [933] : [501])}</main>`));
    }
    if (path === '/find') return text(response, html('Director search', `<main>${cards([601])}</main>`));
    if (path === '/watch/fern') return text(response, view('Fern grove', 'green'));
    if (path === '/video/stream' || path === '/watch/stream') return text(response, view('River walk', 'blue'));
    if (/^\/large\/(120|1200)$/.test(path)) return text(response, large(Number(path.split('/').pop())));
    if (/^\/poster\/\d+\.png$/.test(path)) {
        return text(response, posters[Number(path.match(/\d+/)[0]) % 2 === 0 ? 'blue' : 'green'], 200, 'image/png');
    }
    if (path === '/paged') return text(response, pager(Number(url.searchParams.get('page')) || 1));
    if (path === '/sections') return text(response, sections(url));
    if (path === '/ajax') return text(response, ajax);
    if (path === '/back-feed') return text(response, backFeed);
    if (path === '/scroll-named' || path === '/scroll-probe') return text(response, scrollFeed(path.endsWith('named')));
    if (path === '/scroll-window') return text(response, windowFeed);
    if (path === '/scroll-log') return text(response, 'OK', 200, 'text/plain');
    if (path === '/slow-art') return text(response, html('Catalogue with slow decoration',
        '<img src="/slow-catalog-decoration" width="32" height="32" alt="">' +
        `<main>${cards([931])}</main>`));
    if (path === '/slow-catalog-decoration') {
        setTimeout(() => text(response, poster, 200, 'image/svg+xml'), 6000);
        return;
    }
    if (path === '/media-ready') return text(response, html('Catalogue initialized by image',
        `<main id="media-items"></main><img src="/media-ready-image" alt="">` +
        `<script>document.querySelector('img').addEventListener('load', () => {
            document.getElementById('media-items').innerHTML = ${JSON.stringify(cards([934]))};
        });</script>`));
    if (path === '/media-ready-image') return text(response, poster, 200, 'image/svg+xml');
    if (path === '/slow-redirect') {
        response.writeHead(302, {Location: '/slow-document'}).end();
        return;
    }
    if (path === '/slow-document') {
        setTimeout(() => text(response, html('Slow document', `<main>${cards([911])}</main>`)), 17000);
        return;
    }
    if (path === '/slow-search') return text(response, slowSearch);
    if (path === '/keyup-search') return text(response, html('Keyup search', `
        <div role="search"><input id="query" type="search" aria-label="Search"></div>
        <main>${cards([910])}</main><script>
        document.addEventListener('keyup', async e => {
            if (e.target.id !== 'query' || e.key !== 'Enter') return;
            location.hash = 'search=' + encodeURIComponent(e.target.value);
            const response = await fetch('/slow-search-result?q=' + encodeURIComponent(e.target.value));
            document.querySelector('main').innerHTML = await response.text();
        });
        </script>`));
    if (path === '/slow-search-result') {
        setTimeout(() => text(response, cards([912])), 11000);
        return;
    }
    if (path === '/query-race') {
        if (!url.searchParams.has('page')) return text(response, queryRace);
        setTimeout(() => text(response, html('Old page', `<main>${cards([990])}</main>`)), 12000);
        return;
    }
    if (path === '/retry-page') {
        if (!url.searchParams.has('page')) return text(response, retryPage);
        const status = ++failedPages === 1 ? 500 : 200;
        return text(response, html('Retry second', `<main>${cards([802])}</main>`), status);
    }
    if (path === '/ajax-log' || path === '/back-log') return text(response, 'OK', 200, 'text/plain');
    if (path === '/repeat') return text(response, html('Loop', `<link rel="next" href="/repeat"><main>${cards([5])}</main>`));
    if (path === '/timeout') return text(response, html('Timeout', `<main>${cards([9])}<button>Load more</button></main>`));
    if (/^\/watch\/\d+$/.test(path)) return text(response, view('Clip ' + path.split('/').pop(), 'blue'));
    if (/^\/(?:find|category\/|genres?\/|categories\/|collections\/|videos\/|tags\/|topic\/|gallery|album\/)/.test(path)) {
        return text(response, html('Listing fixture', listing));
    }
    text(response, html('Not found', '<h1>Not found</h1>'), 404);
}).listen(8765, '127.0.0.1', () => console.log('Channel QA ready'));
