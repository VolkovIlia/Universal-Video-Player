{
const LIMITS = {maxElements: 5000, maxDepth: 32, maxGroups: 200, budgetMs: 500,
    maxItems: 300, maxPriorityAnchors: 200, maxJsonLdScripts: 40, maxJsonLdChars: 524288, maxText: 300};
const AD_PATH = /(^|\/)(ad|ads|advert|adverts|banner|banners|promo|promos|sponsor|sponsored|partner|partners|out|click|redirect)(\/|$)/i;
const NAV_PATH = /(^|\/)(article|articles|news|posts?|about|contact|privacy|terms|login|signin|sign-in|register|account|help|faq|search|searches|keywords?)(\/|$)/i;
const VIDEO_PATH = /(^|\/)(watch|w|video|videos|videok|play|player|movie|movies|film|films|serial|serials|series|episode|episodes|ep|media|vod|post|releases?|titles?)(\/|$)/i;
const PAGE_LINK = /(^|\/)page\d+(\/|$)|\?(.*&)?page=/i;
const POST_ID_PATH = /^\/post\/[0-9a-f]{8,}\/?$/i;
const CATALOG_PATH = /(^|\/)(categor(y|ies)|genres?|tags?|collections?|channels?|models?|pornstars?|studios?|search|browse|catalog|profiles?|users?|people|playlists?|lists?)(\/|$)/i;
const VIDEO_DETAIL_PATH = /\/watch\/|\/view_video|\.(?:mp4|m3u8|mpd)$/i;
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
const shape = (url) => url.pathname.split('/').filter(Boolean).map((part) =>
    /^\d+$/.test(part) || /^[0-9a-f-]{12,}$/i.test(part) ? '*' : part).slice(0, 4).join('/');
const videoLike = (url) => !!url && (VIDEO_PATH.test(url.pathname) || POST_ID_PATH.test(url.pathname) ||
    /\.(m3u8|mp4|webm|mpd)$/i.test(url.pathname) || /[?&](v|video|watch|viewkey)=/i.test(url.search));
const catalogLike = (url) => !!url && !VIDEO_DETAIL_PATH.test(url.pathname) &&
    (CATALOG_PATH.test(url.pathname) || /[?&](search|q|tag|tags|genre|category|model|studio)=/i.test(url.search));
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
    return !(style && (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0'));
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
const locator = (element, pageUrl) => {
    const candidates = [];
    if (element.id) candidates.push({id: element.id});
    const aria = element.getAttribute('aria-label');
    const name = element.getAttribute('name');
    if (aria) candidates.push({name: aria.slice(0, 200)});
    else if (name) candidates.push({name: name.slice(0, 200)});
    else {
        const label = element.tagName === 'A' || element.tagName === 'BUTTON' ||
            element.tagName === 'LABEL' ? textOf(element, 120) : '';
        if (label) candidates.push({name: label});
    }
    if (pageUrl) candidates.push({href: pageUrl});
    const sig = signature(element);
    if (sig) candidates.push({structuralSignature: sig});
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
const container = (anchor) => {
    const url = canonical(anchor.href);
    if (!url) return anchor;
    let best = anchor;
    let node = anchor;
    for (let hop = 0; hop < 5 && node.parentElement; hop++) {
        const parent = node.parentElement;
        const tag = parent.tagName;
        if (tag === 'BODY' || tag === 'MAIN' || tag === 'HTML' || tag === 'NAV' ||
            tag === 'HEADER' || tag === 'FOOTER' || tag === 'ASIDE' || repeatedSiblings(parent) ||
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
    durationSeconds: null, categories: [], tags: [], kind: 'UNKNOWN', catalog: false,
    fieldSources: {}, locator: null}, data);
// 3) Bounded structural groups (similar siblings).
const groupKey = (card) => (card.parentElement ? card.parentElement.tagName : '') + '|' +
    (signature(card) || card.tagName);
const structuralItem = (group, member) => {
    const url = new URL(member.pageUrl);
    const poster = window.UVDiscoveryCore.posterFor(member.card);
    const title = titleFor(member.card, member.anchor);
    const duration = secondsText(textOf(member.card, 1000));
    const description = descriptionFor(member.card);
    const sources = {};
    if (title) sources.title = title.source;
    if (poster) sources.posterUrl = poster.source;
    if (duration) sources.durationSeconds = 'TEXT';
    if (description) sources.description = 'STRUCTURAL';
    return makeItem({pageUrl: member.pageUrl, title: (title ? title.title : ''),
        posterUrl: (poster ? poster.url : null), description, durationSeconds: duration,
        tags: tagsFor(member.card), catalog: catalogLike(url),
        kind: kindFor([], (title ? title.title : '')), fieldSources: sources,
        locator: locator(member.anchor, member.pageUrl),
        evidence: {repeatedInGroup: group.members.length >= 2, hasPoster: !!poster,
            hasTitle: !!(title && title.title), hasLink: true, videoLikeUrl: videoLike(url),
            hasMediaMetadata: !!member.card.querySelector('video,source,[itemtype*="VideoObject"]'),
            hasDuration: duration !== null, adLike: adLike(url, member.card, member.anchor, title ? title.title : ''),
            navigationLike: navigationLike(url, member.card, title ? title.title : ''), actionLike: ACTION_TEXT.test(title ? title.title : '') || ACTION_TEXT.test(textOf(member.anchor, 200)), duplicate: false, invalidUrl: false,
            groupSize: group.members.length}});
};
const structuralItems = (options) => {
    const groups = {};
    const order = [];
    const addAnchor = (element) => {
        if (closest(element, 'header,nav,footer,[role=navigation],[role=menubar],[role=tablist]')) return;
        const linked = linkable(element);
        if (!linked || AD_PATH.test(linked.parsed.pathname) ||
            PAGE_LINK.test(linked.parsed.pathname + linked.parsed.search) ||
            /\/tags?(\/|$)/i.test(linked.parsed.pathname) ||
            SOCIAL_HOST.test(linked.parsed.hostname)) return;
        const card = container(element);
        if (!displayed(card)) return;
        const key = groupKey(card);
        if (!groups[key]) { groups[key] = {members: [], seen: {}}; order.push(key); }
        const group = groups[key];
        if (group.members.length < 60 && !group.seen[linked.url]) {
            group.seen[linked.url] = true;
            group.members.push({card, anchor: element, pageUrl: linked.url});
        }
    };
    const started = clock();
    let links = null;
    try { links = document.querySelectorAll('a[href]'); } catch (e) { links = null; }
    const total = links ? Math.min(links.length, options.maxElements) : 0;
    for (let index = 0; index < total; index++) {
        addAnchor(links[index]);
        if (clock() - started > options.budgetMs) break;
    }
    const scan = {visited: total, truncated: !!links && links.length > total,
        elapsedMs: Math.round(clock() - started)};
    const items = [];
    let used = 0;
    for (let index = 0; index < order.length && used < options.maxGroups && items.length < LIMITS.maxItems; index++) {
        used++;
        groups[order[index]].members.forEach((member) => {
            if (items.length < LIMITS.maxItems) items.push(structuralItem(groups[order[index]], member));
        });
    }
    return {items, groupCount: used, stats: scan};
};
const mergeItems = (primary, secondary) => {
    const order = [];
    const byPage = {};
    const add = (item) => {
        const key = canonical(item.pageUrl);
        if (!key) return;
        item.pageUrl = key;
        const existing = byPage[key];
        if (!existing) { byPage[key] = item; order.push(item); return; }
        ['title', 'posterUrl', 'description', 'durationSeconds', 'kind', 'locator'].forEach((field) => {
            if (!existing[field] && item[field] && item[field] !== 'UNKNOWN') existing[field] = item[field];
        });
        existing.fieldSources = existing.fieldSources || {};
        Object.keys(item.fieldSources || {}).forEach((field) => {
            if (!existing.fieldSources[field]) existing.fieldSources[field] = item.fieldSources[field];
        });
        existing.categories = (existing.categories || []).concat(item.categories || []);
        existing.catalog = existing.catalog || item.catalog;
        existing.tags = (existing.tags || []).concat(item.tags || [])
            .filter((value, index, all) => all.indexOf(value) === index).slice(0, 30);
        existing.evidence.hasPoster = existing.evidence.hasPoster || item.evidence.hasPoster;
        ['hasMediaMetadata', 'hasDuration', 'videoLikeUrl', 'adLike', 'navigationLike', 'repeatedInGroup']
            .forEach((flag) => { existing.evidence[flag] = existing.evidence[flag] || item.evidence[flag]; });
        existing.evidence.groupSize = Math.max(existing.evidence.groupSize, item.evidence.groupSize);
    };
    (primary || []).forEach(add);
    (secondary || []).forEach(add);
    return order.slice(0, LIMITS.maxItems);
};
const scan = (raw) => {
    const options = readOptions(raw);
    const started = clock();
    try {
        const structural = structuralItems(options);
        const rich = structural.items.filter((item) => item.evidence.hasPoster || item.evidence.hasMediaMetadata).length;
        if (rich >= 3) structural.items.forEach((item) => {
            if (!item.evidence.hasPoster && !item.evidence.hasMediaMetadata && !item.evidence.videoLikeUrl)
                item.catalog = true;
        });
        const api = window.UVDiscoveryCore;
        const metadata = mergeItems(mergeItems([], api.jsonLdItems()), api.microdataItems());
        let items = mergeItems(metadata, structural.items);
        if (!metadata.length) {
            const fallback = api.pageFallbackItem();
            items = mergeItems(fallback ? [fallback] : [], items);
        }
        return {url: location.href, items,
            stats: {elementsVisited: structural.stats.visited, groups: structural.groupCount,
                truncated: structural.stats.truncated, elapsedMs: Math.round(clock() - started),
                items: items.length}, errors: []};
    } catch (error) {
        return {url: location.href, items: [], errors: [String(error && error.message || error).slice(0, 200)],
            stats: {elementsVisited: 0, groups: 0, truncated: false,
                elapsedMs: Math.round(clock() - started), items: 0}};
    }
};
const core = window.UVDiscoveryCore = window.UVDiscoveryCore || {};
Object.assign(core, {LIMITS, AD_PATH, NAV_PATH, VIDEO_PATH, PAGE_LINK, SOCIAL_HOST, NAV_TEXT,
    clock, readOptions, resolve, canonical, shape, videoLike, textOf, titleFor, closest, displayed,
    imageUrl, walk, signature, locator, makeItem, kindFor, secondsIso, adLike, navigationLike, visibleTitle});
const api = window.UVDiscovery = window.UVDiscovery || {};
api.scan = scan;
}
