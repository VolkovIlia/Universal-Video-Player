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
const microdataPoster = (scope, anchor, pageUrl) => {
    const context = {card: scope, anchor, pageUrl, type: {kind: 'VIDEO'}};
    for (const image of scope.querySelectorAll('[itemprop=thumbnailUrl],[itemprop=image]')) {
        if (image.closest('[itemscope]') !== scope || posterPriority(image, context) < 0) continue;
        const url = image.tagName === 'IMG' ? imagePoster(image) : posterAsset(attributeValue(image, 'content', 'src', 'href'));
        if (url) return url;
    }
    return null;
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
    const poster = microdataPoster(scope, element, pageUrl);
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
const BACKGROUND_URL = /url\(\s*(["']?)([^'")]+)\1\s*\)/i;
const FILLER_ASSET = /(?:^|[/_.-])(?:blank|placeholder|spacer|transparent|pixel|loading|1x1|2x2|none|noimage|no-image|empty)(?:[/_.-]|$)/i;
const DECORATIVE_ASSET = /\/(?:emojis?|emoticons?|flags?|icons?|favicons?|logos?|sprites?|badges?)(?:\/|\.)/i;
const DECORATION = /(?:^|[\s_:-])(?:emojis?|emoticons?|flags?|icons?|favicons?|logos?|sprites?|badges?)(?=$|[\s_:-])/i;
const PORTRAIT = /(?:^|[\s_:-])(?:avatars?|authors?)(?=$|[\s_:-])/i;
const COVER = /(?:^|[\s_:-])(?:posters?|covers?|thumb(?:nail)?s?|previews?)(?=$|[\s_:-])/i;
const LEGACY_BACKGROUNDS = ['data-bg', 'data-background', 'data-background-image'];
const BACKGROUND_ATTRIBUTES = ['data-poster', ...LEGACY_BACKGROUNDS, 'data-thumb'];
const POSTER_NODES = 'video[poster],img,[' + BACKGROUND_ATTRIBUTES.join('],[') + ']';
const IMAGE_ATTRIBUTES = ['data-srcset', 'data-poster', 'data-mediumthumb', 'data-src', 'data-original',
    'data-lazy-src', 'data-echo', 'data-image', 'data-img', 'data-thumb'];
const LINKED_POSTER_PRIORITY = 4;

const posterAsset = (value) => {
    const url = imageUrl(value);
    if (!url) return null;
    const path = url.slice(url.indexOf('/', url.indexOf('://') + 3)).replace(/[?#].*$/, '');
    return FILLER_ASSET.test(path) || DECORATIVE_ASSET.test(path) ? null : url;
};
const declaredPoster = (node, attributes = BACKGROUND_ATTRIBUTES) => {
    for (const attribute of attributes) {
        const value = node.getAttribute(attribute);
        if (!value) continue;
        const match = BACKGROUND_URL.exec(value);
        if (!match && /(?:^|[,(]\s*)(?:-[a-z]+-)?(?:linear|radial|conic)-gradient\(/i.test(value)) continue;
        const url = posterAsset(match ? match[2] : value);
        if (url) return url;
    }
    return null;
};
const imagePoster = (image) => {
    const picture = image.parentElement;
    if (picture?.tagName === 'PICTURE') {
        for (const source of picture.querySelectorAll('source')) {
            const url = posterAsset(source.getAttribute('data-srcset')) || posterAsset(source.getAttribute('srcset'));
            if (url) return url;
        }
    }
    for (const attribute of IMAGE_ATTRIBUTES) {
        const url = posterAsset(image.getAttribute(attribute));
        if (url) return url;
    }
    return declaredPoster(image, LEGACY_BACKGROUNDS) || posterAsset(image.getAttribute('srcset')) ||
        posterAsset(image.currentSrc) || posterAsset(image.getAttribute('src'));
};

// Media attached to the item's destination or explicitly labelled as a cover wins over size alone.
const posterPriority = (node, {card, anchor, pageUrl, type}) => {
    const link = node.closest('a[href]');
    const linked = link && card.contains(link);
    if (linked && link !== anchor && canonical(link.href) !== pageUrl) return -1;
    let portrait = false;
    let labelled = false;
    for (let region = node; region; region = region.parentElement) {
        const names = ((region.getAttribute('class') || '') + ' ' + region.id).replace(/([a-z])([A-Z])/g, '$1 $2');
        if (DECORATION.test(names)) return -1;
        if (PORTRAIT.test(names) || region.getAttribute('itemprop') === 'author') portrait = true;
        if (COVER.test(names) || region.getAttribute('itemprop') === 'thumbnailUrl') labelled = true;
        if (region === card) break;
    }
    // A profile may use its own portrait as the catalogue cover, but not as a neighbouring video's art.
    if (portrait) return linked && type.kind === 'CATALOG' ? 1 : -1;
    return (linked ? LINKED_POSTER_PRIORITY : 0) + (labelled ? 3 : 0);
};
const computedBackgrounds = (member, consider) => {
    const {card} = member;
    let backgrounds = 0;
    const considerBackground = (node) => {
        const priority = posterPriority(node, member);
        if (priority < 0) return;
        backgrounds++;
        const value = window.getComputedStyle(node).backgroundImage;
        consider(posterAsset(BACKGROUND_URL.exec(value)?.[2]), priority);
    };
    considerBackground(card);
    for (const node of card.querySelectorAll('a[href],figure,div,span')) {
        if (backgrounds >= 9) break;
        considerBackground(node);
    }
};
const posterFor = (member) => {
    const {card, type} = member;
    let best = null;
    let smallLinked = null;
    let hasWide = false;
    const consider = (url, priority, area = 0, source = 'STRUCTURAL') => {
        if (url && (!best || priority > best.priority || (priority === best.priority && area > best.area))) {
            best = {url, priority, area, source};
        }
    };
    const considerImage = (image, priority) => {
        const url = imagePoster(image);
        if (!url) return;
        // A loaded placeholder does not supply dimensions for its replacement artwork.
        const loaded = image.currentSrc === url;
        const width = (loaded && image.naturalWidth) || +image.getAttribute('width');
        const height = (loaded && image.naturalHeight) || +image.getAttribute('height');
        const area = width * height;
        if (type.kind !== 'CATALOG' && priority === LINKED_POSTER_PRIORITY &&
            width > 0 && width <= 96 && height > 0 && height <= 96) {
            if (!smallLinked || area > smallLinked.area) smallLinked = {url, area};
            return;
        }
        if (width >= 160 && height >= 90 && width * 3 >= height * 4) hasWide = true;
        consider(url, priority, area);
    };
    const considerNode = (node) => {
        const priority = posterPriority(node, member);
        if (priority < 0) return;
        if (node.tagName === 'IMG') return considerImage(node, priority);
        if (node.tagName === 'VIDEO') consider(posterAsset(node.getAttribute('poster')), priority + 8, 0, 'MEDIA');
        consider(declaredPoster(node), priority + 3);
    };
    considerNode(card);
    for (const node of card.querySelectorAll(POSTER_NODES)) considerNode(node);
    if (!hasWide && smallLinked) consider(smallLinked.url, LINKED_POSTER_PRIORITY, smallLinked.area);
    if ((best?.priority ?? -1) < 3) computedBackgrounds(member, consider);
    return best;
};

Object.assign(core, {microdataItems, jsonVideoItem, pageFallbackItem, posterFor});
}
