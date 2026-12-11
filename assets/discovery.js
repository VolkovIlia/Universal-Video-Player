{
const LIMITS = {maxElements: 5000, maxDepth: 32, maxGroups: 200, budgetMs: 500, maxText: 300};
const AD_PATH = /(^|\/)(ad|ads|advert|adverts|banner|banners|promo|promos|sponsor|sponsored|partner|partners|out|click|redirect)(\/|$)/i;
const NAV_PATH = /(^|\/)(article|articles|news|posts?|about|contact|privacy|terms|login|signin|sign-in|register|account|help|faq|search|searches|keywords?)(\/|$)/i;
const VIDEO_PATH = /(^|\/)(watch|w|video|videos|videok|play|player|movie|movies|film|films|serial|serials|series|episode|episodes|ep|media|vod|post|releases?|titles?)(\/|$)/i;
const PAGE_LINK = /(^|\/)page\/?\d+(\/|$)|[?&]page=/i;
const POST_ID_PATH = /^\/post\/[0-9a-f]{8,}\/?$/i;
const SOCIAL_HOST = /(^|\.)(facebook|twitter|x|instagram|telegram|tiktok|vk|whatsapp|pinterest|linkedin|reddit|threads|youtube)\./i;
const NAV_TEXT = /^(about|contact|privacy|terms|login|sign in|register|help|faq|о проекте|контакты|вход|регистрация|back(?:\s+to)?\s+home(?:\s+page)?|go\s+back|return(?:\s+to)?\s+home(?:\s+page)?|home\s+page|назад|главная|на\s+главную|вернуться(?:\s+на\s+главную)?)$/i;
const ACTION_TEXT = /^(?:show|see|view|load|watch)\s+(?:all|more)\b|^(?:показать|загрузить|смотреть)\s+все\b|^\d{1,3}\s*[\/:]\s*\d{1,3}$|^\d+\.\d+$|[?&](?:do|action|cmd)=(?:login|logout|register|signin|signup|recover|password)(?:[=&]|$)/i;
const TITLE_PLACEHOLDER = /^(?:thum?b(?:nail)?|image|photo|poster|preview|video|watch|play|new|hot|hd|4k|full|смотреть|превью|фото)$/i;
const SKIP_TAGS = {SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEMPLATE: 1, HEAD: 1, META: 1, LINK: 1};
const clock = () => { try { return performance.now(); } catch (e) { return Date.now(); } };
const readOptions = (raw) => {
    let supplied = {};
    try { supplied = JSON.parse(typeof raw === 'string' ? raw : '{}') || {}; } catch (e) { supplied = {}; }
    const clamp = (value, fallback, max) => {
        let number = Number(value);
        if (!isFinite(number) || number < 1) number = fallback;
        return Math.min(Math.floor(number), max);
    };
    return {maxElements: clamp(supplied.maxElements, LIMITS.maxElements, LIMITS.maxElements),
        maxDepth: clamp(supplied.maxDepth, LIMITS.maxDepth, LIMITS.maxDepth),
        maxGroups: clamp(supplied.maxGroups, LIMITS.maxGroups, LIMITS.maxGroups),
        budgetMs: clamp(supplied.budgetMs, LIMITS.budgetMs, LIMITS.budgetMs)};
};
const resolve = (value) => {
    if (typeof value !== 'string' || !value || value.length > 8192) return null;
    try {
        const url = new URL(value, document.baseURI);
        return url.protocol === 'http:' || url.protocol === 'https:' ? url.href : null;
    } catch (e) { return null; }
};
const canonical = (value) => {
    const href = resolve(value);
    if (!href) return null;
    const url = new URL(href);
    url.hash = '';
    let text = url.href;
    if (text.length > 1 && text.endsWith('/') && url.pathname !== '/') text = text.slice(0, -1);
    return text;
};
const videoLike = (url) => !!url && (VIDEO_PATH.test(url.pathname) || POST_ID_PATH.test(url.pathname) ||
    /\.(m3u8|mp4|webm|mpd)$/i.test(url.pathname) || /[?&](v|video|watch|viewkey)=/i.test(url.search));
const textOf = (element, max) => {
    if (!element) return '';
    const raw = element.getAttribute && (element.getAttribute('aria-label') || element.getAttribute('title')) ||
        element.textContent || '';
    const text = String(raw).replace(/\s+/g, ' ').trim();
    return text.length > max ? text.slice(0, max) : text;
};
const closest = (element, selector) => {
    if (!element || !element.closest) return null;
    try { return element.closest(selector); } catch (e) { return null; }
};
const displayed = (element) => {
    if (!element || element.nodeType !== 1) return false;
    let node = element;
    for (let hop = 0; node && node.nodeType === 1 && hop < 6; hop++) {
        if (node.hidden || (node.getAttribute && (node.getAttribute('hidden') !== null ||
            node.getAttribute('aria-hidden') === 'true'))) return false;
        node = node.parentElement;
    }
    let style = null;
    try { style = window.getComputedStyle(element); } catch (e) { style = null; }
    return !!element.getClientRects().length &&
        !(style && (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0'));
};
const srcsetUrl = (value) => {
    const parts = String(value).split(',');
    if (!parts.some((part) => /^\s*\S+\s+\d+(?:\.\d+)?[wx]\s*$/i.test(part))) return String(value).trim();
    let best = null;
    let score = -1;
    parts.forEach((part) => {
        const fields = part.trim().split(/\s+/);
        const descriptor = fields[1] || '';
        let next = 1;
        if (/^\d+(?:\.\d+)?w$/i.test(descriptor)) next = parseFloat(descriptor);
        else if (/^\d+(?:\.\d+)?x$/i.test(descriptor)) next = parseFloat(descriptor) * 1000;
        if (fields[0] && next > score) { best = fields[0]; score = next; }
    });
    return best;
};
const imageUrl = (value) => {
    if (Array.isArray(value)) {
        for (let index = 0; index < value.length; index++) {
            const found = imageUrl(value[index]);
            if (found) return found;
        }
        return null;
    }
    if (value && typeof value === 'object') return imageUrl(value.url || value.contentUrl || value['@id']);
    if (typeof value !== 'string') return null;
    const trimmed = value.trim();
    if (!trimmed || /^data:/i.test(trimmed)) return null;
    return resolve(srcsetUrl(trimmed));
};
const walk = (root, options, visit) => {
    const started = clock();
    const stack = [{el: root, depth: 0}];
    let visited = 0;
    let truncated = false;
    while (stack.length) {
        if (visited >= options.maxElements || clock() - started > options.budgetMs) { truncated = true; break; }
        const current = stack.pop();
        visited++;
        if (visit(current.el, current.depth) === false || current.depth >= options.maxDepth) continue;
        const children = current.el.children;
        for (let index = children.length - 1; index >= 0; index--) {
            if (!SKIP_TAGS[children[index].tagName]) stack.push({el: children[index], depth: current.depth + 1});
        }
    }
    return {visited, truncated, elapsedMs: Math.round(clock() - started)};
};
const signature = (element) => {
    const tags = [];
    let node = element;
    for (let index = 0; index < 4 && node && node.nodeType === 1 && node.tagName !== 'BODY'; index++) {
        tags.unshift(node.tagName.toLowerCase());
        node = node.parentElement;
    }
    if (!tags.length) return null;
    const flags = (element.tagName === 'A' || element.querySelector('a[href]') ? 'a' : '') +
        (element.tagName === 'IMG' || element.querySelector('img') ? 'i' : '') +
        (element.querySelector('h1,h2,h3,h4,h5,h6') ? 'h' : '') +
        (element.querySelector('video,source') ? 'v' : '');
    return tags.join('>') + '[' + flags + ']';
};
const elementSelector = element => {
    const parts = [];
    for (let node = element; node && node !== document.documentElement; node = node.parentElement) {
        if (node.id) { parts.unshift('#' + CSS.escape(node.id)); break; }
        let count = 1;
        for (let prev = node.previousElementSibling; prev; prev = prev.previousElementSibling) {
            if (prev.localName === node.localName) count++;
        }
        parts.unshift(`${CSS.escape(node.localName)}:nth-of-type(${count})`);
    }
    return parts.join(' > ');
};
const locator = (element, pageUrl) => {
    const candidates = [];
    if (element.id) candidates.push({id: element.id});
    if (pageUrl) candidates.push({href: pageUrl});
    else if (!element.id) candidates.push({selector: elementSelector(element)});
    return candidates.length ? {candidates} : null;
};
const sameHost = (hostname) => {
    const left = String(hostname || '').toLowerCase().replace(/^www\./, '');
    const right = String(location.hostname || '').toLowerCase().replace(/^www\./, '');
    if (!left || !right) return false;
    return left === right || (left.split('.').length > 1 && right.split('.').length > 1 &&
        (left.endsWith('.' + right) || right.endsWith('.' + left)));
};
const linkable = (anchor) => {
    const href = anchor.getAttribute('href') || '';
    if (!href || href.charAt(0) === '#') return null;
    const url = canonical(anchor.href);
    if (!url) return null;
    try {
        const parsed = new URL(url);
        return sameHost(parsed.hostname) ? {url, parsed} : null;
    } catch (e) { return null; }
};
// A grid is a parent whose direct children repeat one structure and point at different pages.
const repeatedSiblings = (parent) => {
    const families = {};
    const children = parent.children;
    for (let index = 0; index < children.length && index < 80; index++) {
        const child = children[index];
        if (child.tagName === 'SCRIPT' || child.tagName === 'STYLE') continue;
        let links = null;
        try { links = child.matches('a[href]') ? [child] : child.querySelectorAll('a[href]'); }
        catch (e) { links = null; }
        if (!links || !links.length) continue;
        const urls = {};
        for (let link = 0; link < links.length && link < 12; link++) {
            const found = linkable(links[link]);
            if (found) urls[found.url] = true;
        }
        const keys = Object.keys(urls);
        if (!keys.length) continue;
        const family = signature(child) || child.tagName;
        if (!families[family]) families[family] = {pages: {}, count: 0};
        families[family].count++;
        keys.forEach((url) => { families[family].pages[url] = true; });
    }
    return Object.keys(families).some((family) =>
        families[family].count >= 2 && Object.keys(families[family].pages).length >= 2);
};
// A card is the largest ancestor that still points at this page and is not a repeated grid.
const container = (anchor, grids) => {
    const url = canonical(anchor.href);
    if (!url) return anchor;
    let best = anchor;
    let node = anchor;
    for (let hop = 0; hop < 5 && node.parentElement; hop++) {
        const parent = node.parentElement;
        const tag = parent.tagName;
        if (tag === 'BODY' || tag === 'MAIN' || tag === 'HTML' || tag === 'NAV' ||
            tag === 'HEADER' || tag === 'FOOTER' || tag === 'ASIDE' || isGrid(parent, grids) ||
            parent.querySelectorAll('h1,h2,h3,h4').length > 1) break;
        const links = parent.querySelectorAll('a[href]');
        let same = 0;
        let otherVideo = 0;
        for (let index = 0; index < links.length; index++) {
            const linked = canonical(links[index].href);
            if (linked === url) same++;
            else if (linked && videoLike(new URL(linked))) otherVideo++;
        }
        if (same === 0 || otherVideo > 0) break;
        best = parent;
        node = parent;
    }
    return best;
};
const visibleTitle = (value) => String(value || '')
    .replace(/^\d{1,2}:\d{2}(?::\d{2})?\s+/, '')
    .replace(/^(?:watch|play)\s+(?:video|movie)\s*[:\-–—]?\s+/i, '')
    .replace(/\${2,}\s*/g, '')
    .replace(/\s+#\s*$/g, '')
    .replace(/\s*(?:https?:\/\/|www\.|ouo\.io\/|t\.me\/)\S.*$/i, '')
    .replace(/\s*(?:Want more\?|FULL HD|WATCH IN HD|More scenes|FOLLOW ME ON|Copy link).*$/i, '')
    .replace(/,\s*(?:страница релиза|страница|page|details|link)\s*$/i, '')
    .replace(/\s+\d[\d.,]*\s*views?\b.*$/i, '')
    .replace(/\s+\d+\s+(?:hours?|days?|minutes?|weeks?|months?|years?|órája|napja|perce|hete|hónapja|éve)\b.*$/i, '')
    .replace(/^[\s•·\-–—]+|[\s•·\-–—]+$/g, '')
    .replace(/\s+/g, ' ').trim();
const usableTitle = (value, max) => {
    let title = visibleTitle(value);
    if ((title.match(/#[^\s#]+/g) || []).length >= 2) {
        const head = title.split(/\s+#[^\s#]+/)[0].trim();
        if (head.length >= 3) title = head;
    }
    if (title.length < 3 || title.length > max || TITLE_PLACEHOLDER.test(title) ||
        /^\d{1,2}:\d{2}(:\d{2})?$/.test(title) || /^[\s$€£¥#*·•.,!?…—–-]+$/.test(title) ||
        /https?:\/\/|www\.|→/i.test(title) ||
        /^#[^\s#]+(?:\s+#[^\s#]+)*$/.test(title) ||
        /watch later|not interested|undo|add to|смотреть позже|буду смотреть|поделиться/i.test(title)) return null;
    return title;
};
const bestTitle = (elements) => {
    let best = null;
    for (let index = 0; index < elements.length && index < 8; index++) {
        const value = usableTitle(textOf(elements[index], LIMITS.maxText), 200);
        if (value && (!best || value.length > best.length)) best = value;
    }
    return best;
};
const regionTitle = (card) => {
    const named = bestTitle(card.querySelectorAll('[itemprop=name]'));
    if (named) return named;
    const regions = card.querySelectorAll('[class*="title" i]');
    for (let index = 0; index < regions.length && index < 6; index++) {
        const linked = bestTitle(regions[index].querySelectorAll('a[href]'));
        if (linked) return linked;
        const inline = Array.prototype.filter.call(regions[index].childNodes, (node) =>
            node.nodeType === 3 || (node.nodeType === 1 &&
                !node.querySelector('ul,div,section,table')));
        const direct = usableTitle(inline.map((node) => node.nodeType === 3 ?
            node.nodeValue : textOf(node, LIMITS.maxText)).join(' '), 200);
        if (direct) return direct;
    }
    return bestTitle(card.querySelectorAll('b,strong'));
};
const titleFor = (card, anchor) => {
    const aria = usableTitle(anchor.getAttribute('aria-label') || '', 300);
    if (aria) return {title: aria, source: 'ARIA'};
    const anchorTitle = usableTitle(anchor.getAttribute('title') || '', 300);
    if (anchorTitle) return {title: anchorTitle, source: 'STRUCTURAL'};
    const headings = card.querySelectorAll('h1,h2,h3,h4,h5,h6,[role=heading]');
    for (let index = 0; index < headings.length && index < 3; index++) {
        const heading = textOf(headings[index], LIMITS.maxText);
        if (heading) return {title: heading, source: 'STRUCTURAL'};
    }
    const regional = regionTitle(card);
    if (regional) return {title: regional, source: 'STRUCTURAL'};
    const anchors = card.querySelectorAll('a[href]');
    let bestTitle = null;
    for (let index = 0; index < anchors.length && index < 8; index++) {
        const candidate = anchors[index];
        if (candidate === anchor || !displayed(candidate)) continue;
        const value = usableTitle(textOf(candidate, LIMITS.maxText), 300);
        if (value && (!bestTitle || value.length > bestTitle.length)) bestTitle = value;
    }
    if (bestTitle) return {title: bestTitle, source: 'STRUCTURAL'};
    const image = card.querySelector('img[alt]');
    const alt = image && usableTitle(image.getAttribute('alt') || '', 300);
    if (alt) return {title: alt, source: 'STRUCTURAL'};
    const anchorText = usableTitle(textOf(anchor, LIMITS.maxText), 300);
    if (anchorText) return {title: anchorText, source: 'TEXT'};
    const cardText = usableTitle(textOf(card, LIMITS.maxText), 200);
    return cardText ? {title: cardText, source: 'TEXT'} : null;
};
const descriptionFor = (card) => {
    const element = card.querySelector('[itemprop=description],p');
    const text = element ? textOf(element, 400) : '';
    return text.length >= 20 ? text : null;
};
// Tags are links the site itself marks as tags; a card without them gets no invented labels.
const tagsFor = (card) => {
    const result = [];
    card.querySelectorAll('a[href]').forEach((link) => {
        const raw = textOf(link, 80);
        const label = raw.replace(/^#/, '').trim();
        const href = String(link.href || '');
        if (!label || label.length > 60 || /^\d+$/.test(label) || label.indexOf('://') >= 0) return;
        if (!/[?&](tag|tags)=|\/tags?(\/|$)/i.test(href) && raw.charAt(0) !== '#') return;
        if (result.indexOf(label) < 0) result.push(label);
    });
    return result.slice(0, 30);
};
const secondsText = (text) => {
    const match = /(?:^|[^\d])(\d{1,2}):(\d{2})(?::(\d{2}))?(?![\d:])/.exec(text || '');
    if (!match) return null;
    const seconds = match[3] ? (+match[1]) * 3600 + (+match[2]) * 60 + (+match[3])
        : (+match[1]) * 60 + (+match[2]);
    return seconds > 0 ? seconds : null;
};
const secondsIso = (value) => {
    if (typeof value !== 'string') return null;
    const match = /^P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?$/i.exec(value.trim());
    if (!match) return null;
    const seconds = (+match[1] || 0) * 86400 + (+match[2] || 0) * 3600 +
        (+match[3] || 0) * 60 + Math.round(+match[4] || 0);
    return seconds > 0 ? seconds : null;
};
const kindFor = (types, text) => {
    const joined = (types || []).join(' ').toLowerCase() + ' ' + String(text || '').toLowerCase();
    if (/tvepisode|episode|серия|эпизод/.test(joined)) return 'EPISODE';
    if (/tvseries|series|сериал/.test(joined)) return 'SERIES';
    if (/movie|фильм/.test(joined)) return 'MOVIE';
    if (/clip|клип|трейлер|trailer/.test(joined)) return 'CLIP';
    if (/live|прямой эфир/.test(joined)) return 'LIVE';
    return 'UNKNOWN';
};
const adLike = (url, card, anchor, extraText) => {
    if (!url || !sameHost(url.hostname) || AD_PATH.test(url.pathname)) return true;
    const rel = (anchor.getAttribute('rel') || '').toLowerCase();
    if (/(^|\s)sponsored(\s|$)/.test(rel)) return true;
    const label = (anchor.getAttribute('aria-label') || '') + ' ' + (anchor.getAttribute('title') || '');
    if (/реклама|промобаннер|advertis|promo|sponsored|banner|please\s+support|support\s+link|поддержите|поддержать проект/i.test(
        label + ' ' + (extraText || '') + ' ' + textOf(anchor, 200) + ' ' + textOf(card, 200))) return true;
    return !!(card.getAttribute && (card.getAttribute('data-ad') !== null ||
        card.getAttribute('data-advertisement') !== null));
};
const navigationLike = (url, card, label) => !!url && ((url.pathname === location.pathname &&
    url.search === location.search) || (NAV_PATH.test(url.pathname + url.search) && !POST_ID_PATH.test(url.pathname)) ||
    !!closest(card, 'nav,header,footer,[role=navigation]') || NAV_TEXT.test(textOf(card, 80)) ||
    NAV_TEXT.test(label || '') || ACTION_TEXT.test(label || textOf(card, 200)) || ACTION_TEXT.test(url.search));
const makeItem = (data) => Object.assign({pageUrl: null, title: '', posterUrl: null, description: null,
    durationSeconds: null, categories: [], tags: [], kind: 'UNKNOWN', itemType: 'UNKNOWN', typeStrength: 0,
    fieldSources: {}, locator: null}, data);
const isGrid = (parent, grids) => {
    if (!parent || parent.children.length < 2) return false;
    if (!grids.has(parent)) grids.set(parent, repeatedSiblings(parent));
    return grids.get(parent);
};
const structuralItem = member => {
    const url = new URL(member.pageUrl);
    const {card, anchor, type, credible, repeated} = member;
    const poster = window.UVDiscoveryCore.posterFor(member);
    const title = titleFor(card, anchor);
    const duration = secondsText(textOf(card, 1000));
    const description = descriptionFor(card);
    const sources = {};
    if (title) sources.title = title.source;
    if (poster) sources.posterUrl = poster.source;
    if (duration) sources.durationSeconds = 'TEXT';
    if (description) sources.description = 'STRUCTURAL';
    return makeItem({pageUrl: member.pageUrl, title: (title ? title.title : ''),
        posterUrl: (poster ? poster.url : null), description, durationSeconds: duration,
        tags: tagsFor(card), itemType: type.kind, typeStrength: type.strength,
        kind: kindFor([], title?.title || ''), fieldSources: sources,
        locator: locator(anchor, member.pageUrl),
        evidence: {cardCandidate: credible, repeatedInGroup: repeated, hasPoster: !!poster,
            hasTitle: !!title, hasLink: true, videoLikeUrl: videoLike(url),
            hasMediaMetadata: !!card.querySelector('video,source,[itemtype*="VideoObject"]'),
            hasDuration: duration !== null, adLike: adLike(url, card, anchor, title?.title),
            navigationLike: navigationLike(url, card, title?.title), actionLike: ACTION_TEXT.test(title?.title || ''),
            duplicate: false, invalidUrl: false, groupSize: repeated ? 2 : 1}});
};
const cardMember = (anchor, article, grids) => {
    // A generic article can contain a whole grid rather than describe one result.
    if (!window.UVDiscoveryCore.genericArticle(article)) return article;
    let child = anchor;
    for (let depth = 0; child !== article && depth < 6; depth++, child = child.parentElement) {
        if (isGrid(child.parentElement, grids)) return child;
    }
    return article;
};
const describeCandidate = (card, element, known, grids, seenCards) => {
    const api = window.UVDiscoveryCore;
    const anchor = api.primaryLink(card, element);
    const primary = anchor && linkable(anchor);
    if (!primary) return null;
    seenCards?.add(card);
    const type = api.classify(anchor, {card, url: primary.parsed});
    if (!type) return null;
    const repeated = isGrid(card.parentElement, grids);
    const credible = !!known || !!closest(anchor, 'h1,h2,h3,h4,h5,h6,[role=heading]') ||
        !!anchor.querySelector('img,picture,video');
    const plainControl = !!closest(anchor, 'form,[role=group]');
    if (!credible && type.strength < 2 && (!repeated || plainControl)) return null;
    return {card, anchor, pageUrl: primary.url, credible, repeated, type};
};
const cardCandidate = (element, grids, seenCards) => {
    const api = window.UVDiscoveryCore;
    if (element.tagName !== 'A' || !element.hasAttribute('href')) return null;
    const linked = linkable(element);
    if (!linked) return null;
    const known = api.explicitCard(element);
    const member = known && seenCards ? cardMember(element, known, grids) : null;
    if (member && seenCards.has(member)) return null;
    if (!api.permittedCardLink(element, api.classify(element, {url: linked.parsed}))) return null;
    const card = member || (known ? cardMember(element, known, grids) : container(element, grids));
    if ((!member && seenCards?.has(card)) || !displayed(card)) return null;
    return describeCandidate(card, element, known, grids, seenCards);
};
function* structuralItems(root) {
    const seenCards = new WeakSet();
    const grids = new WeakMap();
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT);
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
        const candidate = cardCandidate(node, grids, seenCards);
        const item = candidate && structuralItem(candidate);
        yield item?.title && !item.evidence.adLike && !item.evidence.actionLike ? item : null;
    }
}
const core = window.UVDiscoveryCore = window.UVDiscoveryCore || {};
Object.assign(core, {LIMITS, AD_PATH, NAV_PATH, PAGE_LINK, SOCIAL_HOST, NAV_TEXT, ACTION_TEXT,
    clock, readOptions, resolve, canonical, sameHost, videoLike, textOf, titleFor, closest, displayed,
    imageUrl, walk, locator, makeItem, kindFor, secondsIso, adLike, navigationLike, visibleTitle, usableTitle,
    cardCandidate, structuralItems});
window.UVDiscovery = window.UVDiscovery || {};
}
