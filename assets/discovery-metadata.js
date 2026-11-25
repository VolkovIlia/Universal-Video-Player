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
const microdataItems = () => {
    const scopes = document.querySelectorAll('[itemscope][itemtype*="VideoObject"]');
    const fallback = scopes.length === 1 ? location.href : null;
    const items = [];
    for (let index = 0; index < scopes.length && index < 100 && items.length < LIMITS.maxItems; index++) {
        const scope = scopes[index];
        if (!displayed(scope)) continue;
        const pageElement = scope.querySelector('[itemprop=url]');
        const pageUrl = canonical(attributeValue(pageElement, 'href', 'content')) ||
            (fallback ? canonical(fallback) : null);
        const title = microdataTitle(scope);
        if (!pageUrl || !title) continue;
        const poster = microdataPoster(scope);
        const duration = microdataDuration(scope);
        const descriptionElement = scope.querySelector('[itemprop=description]');
        const description = descriptionElement ? textOf(descriptionElement, 400) : null;
        const sources = {title: 'MICRODATA'};
        if (poster) sources.posterUrl = 'MICRODATA';
        if (duration) sources.durationSeconds = 'MICRODATA';
        if (description) sources.description = 'MICRODATA';
        const url = new URL(pageUrl);
        items.push(makeItem({pageUrl, title, posterUrl: poster,
            description: (description && description.length >= 10 ? description : null),
            durationSeconds: duration, kind: kindFor([], title), fieldSources: sources,
            tags: microdataTags(scope),
            locator: (pageElement && pageElement.tagName === 'A' ? locator(pageElement, pageUrl) : null),
            evidence: microdataEvidence(scope, url, poster, duration, pageElement, scopes.length)}));
    }
    return items;
};

// JSON-LD: VideoObject, ItemList, CollectionPage, @graph and arrays.
const flattenJsonLd = (value, out, depth) => {
    if (!value || out.length >= 200 || depth > 6) return;
    if (Array.isArray(value)) {
        value.forEach((entry) => flattenJsonLd(entry, out, depth + 1));
        return;
    }
    if (typeof value !== 'object') return;
    out.push(value);
    if (value['@graph']) flattenJsonLd(value['@graph'], out, depth + 1);
};
const typeList = (node) => {
    const type = node && node['@type'];
    if (typeof type === 'string') return [type];
    return Array.isArray(type) ? type.filter((entry) => typeof entry === 'string') : [];
};
const jsonLdNodes = () => {
    const scripts = document.querySelectorAll('script[type="application/ld+json"]');
    const nodes = [];
    let chars = 0;
    for (let index = 0; index < scripts.length && index < LIMITS.maxJsonLdScripts; index++) {
        const raw = scripts[index].textContent || '';
        chars += raw.length;
        if (chars > LIMITS.maxJsonLdChars) break;
        try { flattenJsonLd(JSON.parse(raw), nodes, 0); } catch (error) { /* not JSON-LD */ }
    }
    return nodes;
};
const jsonLdPageUrl = (node, fallback) => {
    let pageValue = node.url || node['@id'] || node.mainEntityOfPage;
    if (pageValue && typeof pageValue === 'object') pageValue = pageValue['@id'] || pageValue.url;
    return canonical(pageValue) || (fallback ? canonical(fallback) : null);
};
const jsonLdTitle = (node) => {
    const raw = node.name || node.headline;
    const title = typeof raw === 'string' ? visibleTitle(raw) : '';
    return title ? title.slice(0, LIMITS.maxText) : '';
};
const jsonLdCategories = (node) => {
    const genre = node.genre;
    if (typeof genre === 'string') return [genre];
    return Array.isArray(genre) ? genre.filter((entry) => typeof entry === 'string') : [];
};
const jsonLdTags = (node) => {
    const keywords = node.keywords;
    const values = typeof keywords === 'string' ? keywords.split(',')
        : Array.isArray(keywords) ? keywords.filter((entry) => typeof entry === 'string') : [];
    return values.map((value) => value.trim()).filter((value) => value.length > 0).slice(0, 30);
};
const jsonLdEvidence = (node, pageUrl, poster, duration) => ({
    repeatedInGroup: false, hasPoster: !!poster, hasTitle: true, hasLink: true,
    videoLikeUrl: videoLike(new URL(pageUrl)) || !!(node.contentUrl || node.embedUrl),
    hasMediaMetadata: true, hasDuration: duration !== null, adLike: false, navigationLike: false,
    duplicate: false, invalidUrl: false, groupSize: 1});
const jsonLdVideo = (node, fallback) => {
    if (!node || typeof node !== 'object') return null;
    const pageUrl = jsonLdPageUrl(node, fallback);
    const title = jsonLdTitle(node);
    if (!pageUrl || !title) return null;
    const poster = imageUrl(node.thumbnailUrl || node.image);
    const duration = secondsIso(node.duration);
    const description = typeof node.description === 'string' ? node.description.slice(0, 400) : null;
    const sources = {title: 'JSON_LD'};
    if (poster) sources.posterUrl = 'JSON_LD';
    if (duration) sources.durationSeconds = 'JSON_LD';
    if (description) sources.description = 'JSON_LD';
    return makeItem({pageUrl, title, posterUrl: poster, description, durationSeconds: duration,
        categories: jsonLdCategories(node), tags: jsonLdTags(node),
        kind: kindFor(typeList(node), title + ' ' + (description || '')), fieldSources: sources,
        evidence: jsonLdEvidence(node, pageUrl, poster, duration)});
};
const jsonLdItems = () => {
    const nodes = jsonLdNodes();
    const lists = [];
    nodes.forEach((node) => {
        const types = typeList(node);
        if (types.indexOf('ItemList') >= 0 && Array.isArray(node.itemListElement)) lists.push(node.itemListElement);
        if (types.indexOf('CollectionPage') >= 0) {
            const parts = node.hasPart || node.mainEntity;
            if (Array.isArray(parts)) lists.push(parts);
            else if (parts && typeof parts === 'object') lists.push([parts]);
        }
    });
    const items = [];
    lists.forEach((entries) => {
        entries.forEach((entry) => {
            if (!entry || typeof entry !== 'object' || items.length >= LIMITS.maxItems) return;
            let target = typeList(entry).indexOf('ListItem') >= 0 && entry.item ? entry.item : entry;
            if (target.item && typeof target.item === 'object') target = target.item;
            const mapped = jsonLdVideo(target, null);
            if (!mapped) return;
            mapped.evidence.groupSize = entries.length;
            mapped.evidence.repeatedInGroup = entries.length >= 2;
            items.push(mapped);
        });
    });
    if (items.length || !videoLike(new URL(location.href))) return items;
    nodes.some((node) => {
        if (typeList(node).indexOf('VideoObject') < 0) return false;
        const pageItem = jsonLdVideo(node, location.href);
        if (pageItem) items.push(pageItem);
        return items.length > 0;
    });
    return items;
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
        evidence: ogEvidence(pageUrl, poster, duration, videoUrl)});
};
Object.assign(core, {microdataItems, jsonLdItems, pageFallbackItem});
}
