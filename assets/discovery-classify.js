{
const core = window.UVDiscoveryCore;
const {AD_PATH, NAV_PATH, PAGE_LINK, SOCIAL_HOST, NAV_TEXT, ACTION_TEXT, canonical, searchUrl,
    sameHost, closest, textOf, displayed, usableTitle, cleanLabel, chromeMenu, siteFooter} = core;
const NAV = 'nav,header,footer,[role=navigation],[role=menubar],[role=tablist]';
const PAGER = '[aria-label*=pagination i],[class*=pagination i],.pager,[data-pagination]';
const FILTER = '[data-filter],[data-sort],[aria-label*=filter i],[aria-label*=sort i],' +
    '.filters,.filter,.listing-filter,.filter-panel,.filter-dropdown,.filter-dropdown-search,.sort,.sort-options';
const TAGS = '[itemprop=keywords],.tags,.tag-list,[aria-label=tags i]';
const SECTION = '[data-category],[data-categories],.categories,.category,.genres,.genre,' +
    '[class*=categories-page i],[class*=genres-page i],[aria-label=sections i]';
const VIDEO_CARDS = '[itemscope][itemtype*=VideoObject],li.pcVideoListItem,.videoblock,.video,' +
    '.cardVideo,.video-card,[data-video-id],[data-video-vkey]';
const NAMED_CARDS = '.feed-item,' + VIDEO_CARDS;
const CARDS = 'article,' + NAMED_CARDS;
const genericArticle = element => element.tagName === 'ARTICLE' && !element.matches(NAMED_CARDS);
const SECONDARY = 'p,[itemprop=description],[itemprop=author],.author,.model-name,.description,' +
    '.more-link,[data-action=favorite],[data-action=comment]';
const LIST = /(^|\/)(categories|category|genres?|tags?|albums?|collections?|channels?|models?|pornstars?|studios?|search|browse|catalog|profiles?|users?|people|playlists?|lists?)(\/|$)/i;
const PROFILE = /(^|\/)(authors?|channels?|models?|pornstars?|studios?|profiles?|users?|people)(\/|$)/i;
const WATCH = /(?:^|\/)(?:watch|play|player|video|videok|episode|ep)\/[^/]|\/view_video\.php$|\.(?:mp4|webm|m3u8|mpd)$|\/post\/[0-9a-f]{8,}/i;
const VIDEO_TITLE = /^(?:video|episode|clip|ролик|серия|эпизод)[\s:–-]|\b(?:episode|эпизод)\s+\d/i;
const SERVICE = /^(?:home|upload|premium|comments?|favorite|favourite|share|поделиться|в избранное|комментарии|меню|menu)$|^(?:open|close|show|hide) .*menu$/i;
const NEXT = /^(?:load more|show more|next(?:\s+page)?|следующая(?:\s+страница)?|далее|показать ещё|загрузить ещё|[>»→]+)(?:\s*[>»→]+)?$/i;
const PROMO_TEXT = /^(?:join|follow|tritt|подпишись|подписывайтесь|вступайте|заходите)\b.*(?:telegram|телеграм|discord|whatsapp|channel|kanal|канал|linktree)/i;
const SORT = /sort|order|сортир|порядок/i;
const FILTER_FIELD = /filter|genre|category|year|quality|resolution|language|duration|фильтр|жанр|год|качество|язык|длитель/i;
const choice = kind => ({kind, strength: 0});
const hasRel = (element, value) => {
    const rel = (element.getAttribute('rel') || '').toLowerCase();
    return rel === value || rel.indexOf(value + ' ') >= 0 || rel.indexOf(' ' + value) >= 0;
};
const urlFor = element => {
    const raw = element.getAttribute('href');
    if (!raw || raw.startsWith('#')) return null;
    const url = canonical(element.href);
    return url ? new URL(url) : null;
};
const tagLink = (element, url, label) => hasRel(element, 'tag') || !!closest(element, TAGS) ||
    (/^#[^\s#]/.test(label) && !PROFILE.test(url.pathname) && !/^\/@/.test(url.pathname)) ||
    /\/tags?(\/|$)|\/topics?(\/|$)|[?&]tags?=/i.test(url.pathname + url.search);
const pageLink = (element, url, label) => {
    if (hasRel(element, 'next') || hasRel(element, 'prev')) return true;
    if (url && PAGE_LINK.test(url.pathname + url.search)) return true;
    const next = NEXT.test(label), number = /^\d+$/.test(label);
    if (!next && !number) return false;
    if (closest(element, PAGER)) return true;
    if (!next) return false;
    const zone = closest(element, 'nav,footer');
    return !!zone && !!zone.querySelector('[aria-current=page],a[href*="page="],a[href*="/page"]');
};
const watchUrl = url => !searchUrl(url) && (WATCH.test(url.pathname) || /[?&](?:viewkey|video_id|video|watch|v)=[^&]+/i.test(url.search));
// A watch thumbnail can contain only its duration; that text is not a navigation action.
const timedThumbnail = (element, card, url, label) => card && url && watchUrl(url) &&
    /^\d{1,3}:\d{2}(?::\d{2})?$/.test(label) && !!element.querySelector('img,picture,video');
const hasVideo = card => card.matches('[itemtype*=VideoObject],[data-video-id],[data-video-vkey]') ||
    !!card.querySelector('video,source[src],[itemprop=contentUrl],[itemprop=embedUrl]');
const catalogCard = (card, label) => card.matches('[data-catalog],[itemtype*=CollectionPage],.playlist,.collection,.album') ||
    /^(?:collection|album|playlist|каталог|альбом|коллекция|подборка)(?:\b|\s|$)/i.test(label) ||
    /\b\d[\d,.]*\s+(?:videos?|clips?|episodes?)\b|\d+\s+(?:видео|роликов|серий)/i.test(textOf(card, 400));
const itemType = (url, card, label) => {
    const video = hasVideo(card) ? 3 : watchUrl(url) ? 2 : VIDEO_TITLE.test(label) ? 1 : 0;
    const catalog = catalogCard(card, label) ? 3 :
        LIST.test(url.pathname) || /^\/@[^/]+\/?$/.test(url.pathname) || searchUrl(url) ||
        /[?&](search|q|genre|category|model|studio)=/i.test(url.search) ? 1 : 0;
    if (video === catalog) return {kind: 'UNKNOWN', strength: video};
    return {kind: video > catalog ? 'VIDEO' : 'CATALOG', strength: Math.max(video, catalog)};
};
const controlKind = (element, label, filter, url) => {
    const identity = `${label} ${element.name || ''} ${element.id || ''} ${url ? url.search : ''}`;
    const type = (element.getAttribute('type') || 'text').toLowerCase();
    const searchArea = closest(element, '[role=search],.search-form');
    const sort = SORT.test(identity) || (filter && SORT.test(filter.getAttribute('aria-label') || ''));
    if ((element.tagName === 'INPUT' || element.tagName === 'TEXTAREA') &&
        ['search', 'text'].includes(type)) {
        if (filter && (!searchArea || filter.contains(searchArea))) return null;
        if (type === 'search' || searchArea || element.getAttribute('role') === 'searchbox' ||
            /^(q|query|search|s|keywords?)$/i.test(element.name || '') ||
            /search|поиск/i.test(element.getAttribute('placeholder') || '')) return 'SEARCH';
        return null;
    }
    if (element.tagName === 'SELECT' || ['range', 'checkbox', 'radio'].includes(type)) {
        if (filter || (!searchArea && (sort || FILTER_FIELD.test(identity)))) return sort ? 'SORT' : 'FILTER';
        return null;
    }
    if (filter && !searchArea) return sort ? 'SORT' : 'FILTER';
    if (/filter|sort|фильтр|сортир/i.test(identity) &&
        (element.hasAttribute('aria-controls') || element.hasAttribute('aria-haspopup') ||
        element.hasAttribute('aria-expanded'))) return sort ? 'SORT' : 'FILTER';
    return null;
};
const classify = (element, context = {}) => {
    const cache = core.classifyCache;
    const memo = context.card || null;
    if (cache && element) {
        const hit = cache.get(element);
        if (hit && hit.card === memo) return hit.result;
    }
    const result = classifyNow(element, context);
    if (cache && element) cache.set(element, {card: memo, result});
    return result;
};
const classifyNow = (element, context = {}) => {
    const url = context.url || urlFor(element);
    const label = textOf(element, 160);
    const card = context.card || closest(element, CARDS);
    if (closest(element, '[data-ad],[data-advertisement],[rel~=sponsored i]') ||
        NAV_TEXT.test(label) || SERVICE.test(label) || PROMO_TEXT.test(label) ||
        (url && (!sameHost(url.hostname) || url.username || url.password || SOCIAL_HOST.test(url.hostname) ||
        AD_PATH.test(url.pathname)))) return null;
    if (element.disabled || element.getAttribute('aria-disabled') === 'true') return null;
    if (pageLink(element, url, label) || (NEXT.test(label) && !card && !closest(element, NAV)) ||
        element.matches('[data-sentinel],[data-infinite],[data-load-more]')) return choice('PAGINATION');
    if (card && closest(element, SECONDARY)) return null;
    if (ACTION_TEXT.test(label) && !timedThumbnail(element, card, url, label)) return null;
    const filter = closest(element, FILTER);
    const control = controlKind(element, label, filter, url);
    if (control) return choice(control);
    if (url && tagLink(element, url, label)) return choice('TAG');
    const nav = closest(element, NAV);
    const menu = chromeMenu(element);
    const menuLink = menu && !siteFooter(element) && url && url.pathname !== '/' &&
        !NAV_PATH.test(url.pathname) && !NAV_PATH.test(url.pathname + url.search);
    if (element.hasAttribute('data-category') || (!card && url && !watchUrl(url) && !searchUrl(url) &&
        !PROFILE.test(url.pathname) && ((menuLink || (nav && url.pathname !== '/' && !NAV_PATH.test(url.pathname))) ||
        closest(element, SECTION)))) return choice('CATEGORY');
    if (!url || nav || canonical(location.href) === url.href) return null;
    return card ? itemType(url, card, label) : choice('UNKNOWN');
};
const permittedCardLink = (element, result) => {
    if (!result || !['VIDEO', 'CATALOG', 'UNKNOWN'].includes(result.kind) || closest(element, SECONDARY)) return false;
    if (result.kind === 'CATALOG' && result.strength <= 1) {
        let target = null;
        try { target = new URL(element.href, document.baseURI); } catch (e) { target = null; }
        // A search-suggestion link is not a catalogue card; an explicit card that leads to a search page stays.
        if (searchUrl(target) && !closest(element, 'article,[itemscope][itemtype*=VideoObject],.video-card,.cardVideo,.videoblock,.video,[data-video-id],[data-video-vkey]')) {
            return false;
        }
    }
    return true;
};
const linkScore = element => {
    if (closest(element, 'h1,h2,h3,h4,h5,h6,[role=heading],[class*=title i]')) return 3;
    if (element.querySelector('img,picture,video')) return 2;
    return usableTitle(textOf(element, 200), 200) ? 1 : 0;
};
const primaryLink = (card, anchor) => {
    if (anchor === card) return anchor;
    const videoCard = card.matches(VIDEO_CARDS);
    let best = null;
    let score = 0;
    const links = card.getElementsByTagName('a');
    for (let index = 0; index < links.length; index++) {
        const link = links[index];
        if (!link.getAttribute('href')) continue;
        const visual = linkScore(link);
        if (!visual || visual + (videoCard ? 3 : 0) <= score || !displayed(link)) continue;
        const type = classify(link, {card});
        if (!permittedCardLink(link, type)) continue;
        // A flag/category image is not the primary target of a confirmed video card.
        const rank = visual + (videoCard && type.kind === 'VIDEO' && type.strength >= 2 ? 3 : 0);
        if (rank <= score) continue;
        best = link;
        score = rank;
        if (score === (videoCard ? 6 : 3)) break;
    }
    return best;
};
const documentType = () => {
    const current = new URL(location.href);
    const type = document.querySelector('meta[property="og:type"]')?.content || '';
    if (/^video/i.test(type) || document.querySelector('meta[property="og:video"],main > video') ||
        Object.keys(window).some(key => /^flashvars_/.test(key) && window[key]?.mediaDefinitions?.length)) return 'VIDEO';
    const entity = document.querySelector('main[itemscope],body[itemscope]');
    if (entity && hasVideo(entity)) return 'VIDEO';
    if (LIST.test(current.pathname) || entity?.matches('[itemtype*=CollectionPage]') ||
        document.querySelector('main > [itemtype*=ItemList],main > [data-catalog]')) return 'CATALOG';
    return 'UNKNOWN';
};
const ageWall = /\bage (?:check|verification|restricted)\b|\b(?:confirm|verify) your age\b|подтвердите (?:свой )?возраст|проверка возраста/i;
const regionWall = /not available (?:in|for) (?:your|this) (?:country|region)|недоступ(?:ен|на|но) в вашем регионе/i;
const loginWall = /^(?:sign[ -]?in|log[ -]?in|вход|авторизация)\b|required to (?:sign in|log in)|войдите.{0,30}продолж/i;
const blockedWall = /^(?:access denied|403 forbidden|just a moment\.{0,3}|checking your browser(?:\s+before accessing)?|attention required!?|ddos-guard|request blocked|доступ запрещ[её]н|доступ ограничен)/i;
const accessBarrier = () => {
    if (blockedWall.test(String(document.title || '').trim())) return 'BLOCKED';
    const heading = document.querySelector('h1');
    if (heading && blockedWall.test(textOf(heading, 300))) return 'BLOCKED';
    const dialogs = document.querySelectorAll('dialog[open],[role=dialog][aria-modal=true],[data-access-gate]');
    const pageTitle = document.querySelector('main > h1,body > h1');
    for (const root of dialogs) {
        if (!displayed(root)) continue;
        const label = (root.getAttribute('aria-label') || root.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 600);
        if (ageWall.test(label)) return 'AGE';
        if (regionWall.test(label)) return 'REGION';
        if (loginWall.test(label) && root.querySelector('input[type=password],form')) return 'LOGIN';
    }
    if (!pageTitle || !displayed(pageTitle)) return null;
    const label = textOf(pageTitle, 300);
    if (regionWall.test(label)) return 'REGION';
    if (ageWall.test(label) && pageTitle.parentElement.querySelector('form,button')) return 'AGE';
    if (loginWall.test(label) && pageTitle.parentElement.querySelector('form input[type=password]')) return 'LOGIN';
    return null;
};
Object.assign(core, {classify, cleanLabel, explicitCard: element => closest(element, CARDS), permittedCardLink,
    genericArticle, primaryLink, documentType, accessBarrier});
}
