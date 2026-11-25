{
const LIMITS = {maxElements: 5000, maxDepth: 32, maxGroups: 200, budgetMs: 500,
    maxItems: 300, maxPriorityAnchors: 200, maxJsonLdScripts: 40, maxJsonLdChars: 524288, maxText: 300};
const AD_PATH = /(^|\/)(ad|ads|advert|adverts|banner|banners|promo|promos|sponsor|sponsored|partner|partners|out|click|redirect)(\/|$)/i;
const NAV_PATH = /(^|\/)(article|articles|news|posts?|about|contact|privacy|terms|login|signin|sign-in|register|account|help|faq|search|searches|keywords?)(\/|$)/i;
const VIDEO_PATH = /(^|\/)(watch|w|video|videos|videok|play|player|movie|movies|film|films|serial|serials|series|episode|episodes|ep|media|vod|post)(\/|$)/i;
const PAGE_LINK = /(^|\/)page\d+(\/|$)|\?(.*&)?page=/i;
const POST_ID_PATH = /^\/post\/[0-9a-f]{8,}\/?$/i;
const SOCIAL_HOST = /(^|\.)(facebook|twitter|x|instagram|telegram|tiktok|vk|whatsapp|pinterest|linkedin|reddit|threads|youtube)\./i;
const NAV_TEXT = /^(about|contact|privacy|terms|login|sign in|register|help|faq|о проекте|контакты|вход|регистрация)$/i;
const TITLE_PLACEHOLDER = /^(?:thum?b(?:nail)?|image|photo|poster|preview|video|watch|play|new|hot|hd|4k|full|смотреть|превью|фото)$/i;
const SKIP_TAGS = {SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEMPLATE: 1, HEAD: 1, META: 1, LINK: 1};
const BACKGROUND_URL = new RegExp("url\\((['\"]?)([^'\")]+)\\1\\)", "i");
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
    return resolve(trimmed.split(',')[0].trim().split(/\s+/)[0]);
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
// A card is the largest ancestor that still points at this page and contains no
// link to a different video. Author/tag/service links do not split a card.
const container = (anchor) => {
    const blogPost = closest(anchor, '.post_el_small,.post_el_wrap,.post_el');
    if (blogPost) return blogPost;
    const url = canonical(anchor.href);
    if (!url) return anchor;
    let best = anchor;
    let node = anchor;
    for (let hop = 0; hop < 5 && node.parentElement; hop++) {
        const parent = node.parentElement;
        const tag = parent.tagName;
        if (tag === 'BODY' || tag === 'MAIN' || tag === 'HTML' || tag === 'NAV' ||
            tag === 'HEADER' || tag === 'FOOTER' || tag === 'ASIDE') break;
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
const posterFor = (card) => {
    const images = card.querySelectorAll('img');
    for (let index = 0; index < images.length && index < 6; index++) {
        const image = images[index];
        const values = [image.currentSrc, image.getAttribute('data-src'), image.getAttribute('data-original'),
            image.getAttribute('data-lazy-src'), image.getAttribute('src'), image.getAttribute('srcset'),
            image.getAttribute('data-srcset')];
        for (let value = 0; value < values.length; value++) {
            const url = imageUrl(values[value]);
            if (url) return {url, source: (value < 4 ? 'MEDIA' : 'STRUCTURAL')};
        }
    }
    const nodes = [card].concat(Array.prototype.slice.call(card.querySelectorAll('figure,div,span')).slice(0, 8));
    for (let index = 0; index < nodes.length; index++) {
        let style = null;
        try { style = window.getComputedStyle(nodes[index]); } catch (e) { style = null; }
        const match = style && style.backgroundImage ? BACKGROUND_URL.exec(style.backgroundImage) : null;
        if (match) {
            const background = imageUrl(match[2]);
            if (background) return {url: background, source: 'STRUCTURAL'};
        }
    }
    return null;
};
const visibleTitle = (value) => String(value || '')
    .replace(/^\d{1,2}:\d{2}(?::\d{2})?\s+/, '')
    .replace(/^(?:watch|play)\s+(?:video|movie)\s*[:\-–—]?\s+/i, '')
    .replace(/\${2,}\s*/g, '')
    .replace(/\s+#\s*$/g, '')
    .replace(/\s*(?:https?:\/\/|www\.|ouo\.io\/|t\.me\/)\S.*$/i, '')
    .replace(/\s+(?:Want more\?|FULL HD|WATCH IN HD|More scenes|FOLLOW ME ON|Copy link).*$/i, '')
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
const regionTitle = (card) => {
    const regions = [card].concat(Array.prototype.slice.call(card.querySelectorAll(
        '[itemprop=name],[class*="title" i]'), 0, 5));
    for (let index = 0; index < regions.length; index++) {
        const region = regions[index];
        const parts = Array.prototype.slice.call(region.querySelectorAll('b,strong'), 0, 6);
        let best = null;
        for (let part = 0; part < parts.length; part++) {
            const value = usableTitle(textOf(parts[part], LIMITS.maxText), 300);
            if (value && (!best || value.length > best.length)) best = value;
        }
        const whole = best || usableTitle(textOf(region, LIMITS.maxText), 300);
        if (whole) return whole;
    }
    return null;
};
// Blog posts put the title as a text node among category badges, hashtags and
// external links; take the text that remains after those decorations.
const blogTitle = (card) => {
    const node = card.querySelector('.post_text');
    if (!node) return null;
    const copy = node.cloneNode(true);
    copy.querySelectorAll('.sub_cat_s,.sub_el,.hash_link,.extlink,a[href^="http"],br,script,style')
        .forEach((element) => element.remove());
    return usableTitle(textOf(copy, LIMITS.maxText), 300);
};
const titleFor = (card, anchor) => {
    const blog = blogTitle(card);
    if (blog) return {title: blog, source: 'STRUCTURAL'};
    const headings = card.querySelectorAll('h1,h2,h3,h4,h5,h6,[role=heading]');
    for (let index = 0; index < headings.length && index < 3; index++) {
        const heading = textOf(headings[index], LIMITS.maxText);
        if (heading) return {title: heading, source: 'STRUCTURAL'};
    }
    const regional = regionTitle(card);
    if (regional) return {title: regional, source: 'STRUCTURAL'};
    const aria = usableTitle(anchor.getAttribute('aria-label') || '', 300);
    if (aria) return {title: aria, source: 'ARIA'};
    const anchorTitle = usableTitle(anchor.getAttribute('title') || '', 300);
    if (anchorTitle) return {title: anchorTitle, source: 'STRUCTURAL'};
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
    if (!url || url.origin !== location.origin || AD_PATH.test(url.pathname)) return true;
    const rel = (anchor.getAttribute('rel') || '').toLowerCase();
    if (/(^|\s)sponsored(\s|$)/.test(rel)) return true;
    const label = (anchor.getAttribute('aria-label') || '') + ' ' + (anchor.getAttribute('title') || '');
    if (/реклама|промобаннер|advertis|promo|sponsored|banner|please\s+support|support\s+link|поддержите|поддержать проект/i.test(
        label + ' ' + (extraText || '') + ' ' + textOf(anchor, 200) + ' ' + textOf(card, 200))) return true;
    return !!(card.getAttribute && (card.getAttribute('data-ad') !== null ||
        card.getAttribute('data-advertisement') !== null));
};
const navigationLike = (url, card) => !!url && (url.pathname === '/' ||
    url.pathname === location.pathname || (NAV_PATH.test(url.pathname) && !POST_ID_PATH.test(url.pathname)) ||
    !!closest(card, 'nav,header,footer,[role=navigation]') || NAV_TEXT.test(textOf(card, 80)));
const makeItem = (data) => Object.assign({pageUrl: null, title: '', posterUrl: null, description: null,
    durationSeconds: null, categories: [], tags: [], kind: 'UNKNOWN', fieldSources: {}, locator: null}, data);
// 3) Bounded structural groups (similar siblings and URL shapes).
const groupKey = (pageUrl, card) => {
    const parent = card.parentElement ? card.parentElement.tagName : '';
    const flags = (card.querySelector('img') ? 'i' : '') +
        (card.querySelector('h1,h2,h3,h4,h5,h6') ? 'h' : '') +
        (card.querySelector('video,source') ? 'v' : '');
    return parent + '|' + shape(new URL(pageUrl)) + '|' + flags;
};
const structuralItem = (group, member) => {
    const url = new URL(member.pageUrl);
    const poster = posterFor(member.card);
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
        tags: tagsFor(member.card),
        kind: kindFor([], (title ? title.title : '')), fieldSources: sources,
        locator: locator(member.anchor, member.pageUrl),
        evidence: {repeatedInGroup: group.members.length >= 2, hasPoster: !!poster,
            hasTitle: !!(title && title.title), hasLink: true, videoLikeUrl: videoLike(url),
            hasMediaMetadata: !!member.card.querySelector('video,source,[itemtype*="VideoObject"]'),
            hasDuration: duration !== null, adLike: adLike(url, member.card, member.anchor, title ? title.title : ''),
            navigationLike: navigationLike(url, member.card), duplicate: false, invalidUrl: false,
            groupSize: group.members.length}});
};
const priorityLinks = (options) => {
    const anchors = [];
    const seen = {};
    let links = null;
    const started = clock();
    try { links = document.querySelectorAll('a[href]'); } catch (e) { links = null; }
    if (!links) return {anchors, visited: 0, truncated: false, elapsedMs: 0};
    const total = Math.min(links.length, options.maxElements);
    let visited = 0;
    let truncated = false;
    for (let index = 0; index < total; index++) {
        visited++;
        const element = links[index];
        const rawHref = element.getAttribute('href') || '';
        if (!rawHref || rawHref.charAt(0) === '#') continue;
        const pageUrl = canonical(element.href);
        if (!pageUrl) continue;
        let parsed = null;
        try { parsed = new URL(pageUrl); } catch (e) { continue; }
        if (!videoLike(parsed) || seen[pageUrl]) continue;
        seen[pageUrl] = true;
        anchors.push({anchor: element, pageUrl});
        if (anchors.length >= LIMITS.maxPriorityAnchors) {
            truncated = index < total - 1;
            break;
        }
        if (clock() - started > options.budgetMs) {
            truncated = index < total - 1;
            break;
        }
    }
    return {anchors, visited, truncated, elapsedMs: Math.round(clock() - started)};
};
const structuralItems = (options) => {
    const groups = {};
    const order = [];
    const addAnchor = (element, knownUrl) => {
        const rawHref = element.getAttribute('href') || '';
        if (!rawHref || rawHref.charAt(0) === '#') return;
        const pageUrl = knownUrl || canonical(element.href);
        if (!pageUrl) return;
        const card = container(element);
        if (!displayed(card)) return;
        const key = groupKey(pageUrl, card);
        if (!groups[key]) { groups[key] = {members: [], seen: {}}; order.push(key); }
        const group = groups[key];
        if (group.members.length < 60 && !group.seen[pageUrl]) {
            group.seen[pageUrl] = true;
            group.members.push({card, anchor: element, pageUrl});
        }
    };
    const priority = priorityLinks(options);
    let scan = null;
    if (priority.anchors.length >= 3) {
        priority.anchors.forEach((entry) => addAnchor(entry.anchor, entry.pageUrl));
        scan = {visited: priority.visited, truncated: priority.truncated,
            elapsedMs: priority.elapsedMs};
    } else {
        scan = walk(document.body, options, (element) => {
            if (element.tagName !== 'A') return true;
            addAnchor(element);
            return true;
        });
    }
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
        const api = window.UVDiscoveryCore;
        const metadata = mergeItems(mergeItems([], api.jsonLdItems()), api.microdataItems());
        const known = new Set(metadata.map((item) => canonical(item.pageUrl)));
        let items = mergeItems(metadata, structural.items.filter((item) => known.has(canonical(item.pageUrl))));
        if (!metadata.length) {
            const fallback = api.pageFallbackItem();
            items = mergeItems(fallback ? [fallback] : [], structural.items);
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
