{
const core = window.UVDiscoveryCore;
const {LIMITS, canonical, displayed, imageUrl, textOf, titleFor, videoLike, secondsIso, kindFor,
    adLike, navigationLike, makeItem, locator, visibleTitle} = core;

// Microdata VideoObject scopes: the primary metadata source for many catalogs.
const attributeValue = (element, ...names) => {
    if (!element) return null;
    for (let index = 0; index < names.length; index++) {
        const value = element.getAttribute(names[index]);
        if (value) return value;
    }
    return element.textContent;
};
const microdataPoster = (scope) => {
    const image = scope.querySelector('[itemprop=thumbnailUrl],[itemprop=image]');
    return image ? imageUrl(attributeValue(image, 'content', 'src', 'href')) : null;
};
const microdataDuration = (scope) => {
    const element = scope.querySelector('[itemprop=duration]');
    return element ? secondsIso(attributeValue(element, 'content', 'datetime')) : null;
};
const microdataTitle = (scope) => {
    const element = scope.querySelector('[itemprop=name]');
    const raw = (element ? textOf(element, LIMITS.maxText) : '') || (titleFor(scope, scope) || {}).title;
    return visibleTitle(raw);
};
const microdataTags = (scope) => {
    const values = [];
    scope.querySelectorAll('[itemprop=keywords]').forEach((element) => {
        String(attributeValue(element, 'content') || element.textContent || '').split(',')
            .forEach((value) => { const tag = value.trim(); if (tag && values.indexOf(tag) < 0) values.push(tag); });
    });
    return values.slice(0, 30);
};
const microdataEvidence = (scope, url, poster, duration, pageElement, groupSize) => ({
    repeatedInGroup: groupSize >= 2, hasPoster: !!poster, hasTitle: true, hasLink: true,
    videoLikeUrl: videoLike(url), hasMediaMetadata: true, hasDuration: duration !== null,
    adLike: adLike(url, scope, pageElement || scope), navigationLike: navigationLike(url, scope),
    duplicate: false, invalidUrl: false, groupSize});
function* microdataItems(root) {
    for (const scope of root.querySelectorAll('[itemscope][itemtype*="VideoObject"]')) {
        yield microdataItem(scope);
    }
}
const microdataItem = scope => {
    if (!displayed(scope)) return null;
    const element = scope.querySelector('[itemprop=url]') || core.primaryLink(scope, null);
    const pageUrl = canonical(attributeValue(element, 'href', 'content'));
    const title = microdataTitle(scope);
    if (!pageUrl || !title) return null;
    const poster = microdataPoster(scope);
    const duration = microdataDuration(scope);
    const detail = scope.querySelector('[itemprop=description]');
    const description = detail ? textOf(detail, 400) : null;
    const sources = {title: 'MICRODATA'};
    if (poster) sources.posterUrl = 'MICRODATA';
    if (duration) sources.durationSeconds = 'MICRODATA';
    if (description) sources.description = 'MICRODATA';
    return makeItem({pageUrl, title, posterUrl: poster, description, durationSeconds: duration,
        kind: kindFor([], title), fieldSources: sources, tags: microdataTags(scope),
        itemType: 'VIDEO', typeStrength: 3,
        locator: element?.tagName === 'A' ? locator(element, pageUrl) : null,
        evidence: microdataEvidence(scope, new URL(pageUrl), poster, duration, element, 1)});
};

const jsonVideoItem = record => {
    const pageUrl = canonical(record.url);
    const title = visibleTitle(record.title);
    if (!pageUrl || !title) return null;
    const poster = imageUrl(record.poster);
    const duration = secondsIso(record.duration);
    const sources = {title: 'JSON_LD'};
    if (poster) sources.posterUrl = 'JSON_LD';
    if (duration) sources.durationSeconds = 'JSON_LD';
    if (record.description) sources.description = 'JSON_LD';
    return makeItem({pageUrl, title, posterUrl: poster, description: record.description,
        durationSeconds: duration, categories: record.genres, tags: record.tags,
        itemType: 'VIDEO', typeStrength: 3, kind: kindFor([record.type], title), fieldSources: sources,
        evidence: {hasTitle: true, hasLink: true, hasPoster: !!poster, hasMediaMetadata: true,
            hasDuration: duration !== null, videoLikeUrl: videoLike(new URL(pageUrl)), groupSize: 1}});
};

// Open Graph is only used when the document itself is a video page.
const meta = (property) => {
    const element = document.querySelector('meta[property="' + property + '"],meta[name="' + property + '"]');
    return element ? element.getAttribute('content') : null;
};
const ogEvidence = (pageUrl, poster, duration, videoUrl) => ({
    repeatedInGroup: false, hasPoster: !!poster, hasTitle: true, hasLink: true,
    videoLikeUrl: videoLike(new URL(pageUrl)) || !!videoUrl, hasMediaMetadata: true,
    hasDuration: duration !== null, adLike: false, navigationLike: false,
    duplicate: false, invalidUrl: false, groupSize: 1});
const pageFallbackItem = () => {
    const type = (meta('og:type') || '').toLowerCase();
    const videoUrl = meta('og:video') || meta('og:video:url');
    if (!videoUrl && type.indexOf('video') !== 0 && !document.querySelector('video,source[src]')) return null;
    const link = document.querySelector('link[rel=canonical]');
    const pageUrl = canonical(meta('og:url') || (link && link.href) || location.href);
    const title = meta('og:title') || document.title;
    if (!pageUrl || !title) return null;
    const poster = imageUrl(meta('og:image'));
    const parsed = parseFloat(meta('video:duration') || meta('og:video:duration') || '');
    const duration = isFinite(parsed) && parsed > 0 ? Math.round(parsed) : null;
    const description = meta('og:description') || meta('description');
    const sources = {title: 'OPEN_GRAPH'};
    if (poster) sources.posterUrl = 'OPEN_GRAPH';
    if (duration) sources.durationSeconds = 'OPEN_GRAPH';
    if (description) sources.description = 'OPEN_GRAPH';
    return makeItem({pageUrl, title: title.slice(0, LIMITS.maxText), posterUrl: poster, description,
        durationSeconds: duration, kind: kindFor([], title), fieldSources: sources,
        itemType: 'VIDEO', typeStrength: 3, evidence: ogEvidence(pageUrl, poster, duration, videoUrl)});
};
// Posters: a declared video image first, then the visually best picture in the card (a logo never beats a poster).
const BACKGROUND_URL = new RegExp("url\\((['\"]?)([^'\")]+)\\1\\)", "i");
const posterFor = (card) => {
    const candidates = [];
    const add = (value, score, source) => {
        const text = String(value || '');
        const match = BACKGROUND_URL.exec(text);
        if (!match && /(?:^|[,(]\s*)(?:-[a-z]+-)?(?:linear|radial|conic)-gradient\(/i.test(text)) return;
        const url = imageUrl(match ? match[2] : text);
        if (url && !/(?:^|[/_.-])(blank|placeholder|spacer|transparent|pixel|loading|1x1|2x2|none|noimage|no-image|empty)(?:[/_.-]|$)/i.test(url))
            candidates.push({url, score, source: source || 'STRUCTURAL'});
    };
    card.querySelectorAll('video[poster]').forEach((video, index) => {
        if (index < 4) add(video.getAttribute('poster'), 1000000000000, 'MEDIA');
    });
    card.querySelectorAll('picture source[srcset]').forEach((source, index) => {
        if (index < 4) add(source.getAttribute('srcset'), 1000000000, 'STRUCTURAL');
    });
    const images = card.querySelectorAll('img');
    for (let index = 0; index < images.length && index < 8; index++) {
        const image = images[index];
        if (image.closest('.avatar,[itemprop=author],.author,.model-name,[href*="/pornstar/"],[href*="/model/"]') &&
            !card.matches('[href*="/model/"],[href*="/pornstar/"]') &&
            !card.querySelector('h1 a[href*="/model/"],h2 a[href*="/model/"],h3 a[href*="/model/"]')) continue;
        const width = +image.naturalWidth || +image.getAttribute('width') || 0;
        const height = +image.naturalHeight || +image.getAttribute('height') || 0;
        const words = String(image.className || '') + ' ' + String(image.id || '') + ' ' + String(image.alt || '');
        let score = width && height ? width * height : 1;
        if (/poster|cover|thumb|art|image|photo/i.test(words)) score *= 3;
        if (/logo|icon|avatar|sprite|placeholder|badge|emoji/i.test(words)) score /= 8;
        if (width && height && (width < 64 || height < 64)) score /= 8;
        const values = [image.getAttribute('data-srcset'), image.getAttribute('srcset'),
            image.getAttribute('data-mediumthumb'), image.getAttribute('data-src'), image.getAttribute('data-original'),
            image.getAttribute('data-lazy-src'), image.getAttribute('data-echo'), image.getAttribute('data-image'),
            image.getAttribute('data-img'), image.getAttribute('data-thumb'), image.currentSrc, image.getAttribute('src')];
        // Prefer declared lazy sources to display placeholders from the same image.
        values.forEach((value, index) => add(value, score + (values.length - index) * 3, 'STRUCTURAL'));
    }
    card.querySelectorAll('[data-poster],[data-bg],[data-background],[data-background-image],[data-thumb]').forEach((node, index) => {
        if (index >= 8) return;
        add(node.getAttribute('data-poster') || node.getAttribute('data-bg') || node.getAttribute('data-background')
            || node.getAttribute('data-background-image') || node.getAttribute('data-thumb'), 10);
    });
    const nodes = [card].concat(Array.prototype.slice.call(card.querySelectorAll('figure,div,span')).slice(0, 8));
    for (let index = 0; index < nodes.length; index++) {
        let style = null;
        try { style = window.getComputedStyle(nodes[index]); } catch (e) { style = null; }
        if (style && style.backgroundImage) add(style.backgroundImage, 1);
    }
    if (!candidates.length) return null;
    candidates.sort((left, right) => right.score - left.score);
    return {url: candidates[0].url, source: candidates[0].source};
};

Object.assign(core, {microdataItems, jsonVideoItem, pageFallbackItem, posterFor});
}
