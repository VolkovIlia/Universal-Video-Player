{
const core = window.UVDiscoveryCore;
const api = window.UVDiscovery;
const about = '[data-video-details],.video-details,.video-info,.metadata,[itemprop=description],.description';
const tagArea = '[itemprop~=keywords],.tags,.tag-list,.post-tags,.video-tags,[data-tags],[aria-label=tags i]';
const metadataAnchors = 'a[rel~=tag i],a[href*=tag i],' +
    `${tagArea},${about}`.split(',').map(selector => `${selector} a[href]`).join(',');
const detailRecord = 'article,[itemscope][itemtype*=VideoObject i],.video-card,.feed-item,' +
    '.videoblock,.cardVideo,li.pcVideoListItem,[data-video-id],[data-video-vkey]';
const detailEntity = `${detailRecord},.video`;
const tagPath = /(?:^|\/)tags?(?:[./]|$)/i;
const tagQuery = /[?&]tags?=/i;
const browseRoute = /\/(?:actors?|directors?|models?|authors?|profiles?|people|categories|category|channels?|search|genres?|collections?)(?:\/|\.|$)|[?&](?:q|search|actor|profile)=/i;
const schemaVideo = node => {
    const types = node?.['@type'];
    return (Array.isArray(types) ? types : [types]).some(type => typeof type === 'string' &&
        /(?:^|[\/#])(?:VideoObject|Movie|TVEpisode)$/i.test(type));
};
const fieldUrl = raw => typeof raw === 'string' ? raw : raw?.url || raw?.['@id'];
const fragmentPath = hash => /^#!?(\/[^?]*)/.exec(hash)?.[1] || '';
const absolute = raw => {
    if (typeof raw !== 'string') return null;
    const href = raw.trim();
    if (href.startsWith('#') && !fragmentPath(href)) return null;
    const url = core.resolve(href);
    if (!url) return null;
    const {hostname, username, password, pathname, hash} = new URL(url);
    return core.sameHost(hostname) && !username && !password && !core.SOCIAL_HOST.test(hostname) &&
        !core.AD_PATH.test(pathname) && !core.AD_PATH.test(fragmentPath(hash)) ? url : null;
};
const plain = (value, max) => {
    let text = typeof value === 'string' ? value : '';
    if (/<[a-z][^>]*>/i.test(text)) text = new DOMParser().parseFromString(text, 'text/html').body.textContent;
    return text.replace(/\s+/g, ' ').trim().slice(0, max);
};
const meta = key => document.querySelector(`meta[property="${key}"],meta[name="${key}"]`)?.content || '';
const mainNode = page => {
    let result = null;
    let score = 0;
    const matches = node => core.canonical(fieldUrl(node?.url || node?.['@id'] || node?.mainEntityOfPage)) === page;
    const select = (node, rank) => {
        if (rank > score && schemaVideo(node)) { result = node; score = rank; }
    };
    const visit = function* (node, depth) {
        if (!node || depth > 12) return;
        if (Array.isArray(node)) {
            for (const child of node) yield* visit(child, depth + 1);
        } else if (typeof node === 'object') {
            yield node;
            if (node['@graph']) yield* visit(node['@graph'], depth + 1);
        }
    };
    for (const script of document.querySelectorAll('script[type="application/ld+json"]')) {
        if (script.textContent.length > 262144) continue;
        try {
            for (const node of visit(JSON.parse(script.textContent), 0)) {
                if (matches(node)) select(node, 2);
                if (node.mainEntity && (matches(node) || !fieldUrl(node.url || node['@id']))) {
                    const entity = node.mainEntity;
                    if (!fieldUrl(entity.url || entity['@id']) || matches(entity)) select(entity, 3);
                }
                if (score === 3) return result;
            }
        } catch (error) { /* Another script or visible details may contain the record. */ }
    }
    return result;
};
const linkBag = () => {
    const links = [];
    const seen = new Set();
    const withoutHref = new Map();
    const withHref = new Set();
    const add = (role, value, href) => {
        const label = plain(value, 160).replace(role === 'TAG' ? /^#/ : /^$/, '').trim();
        const url = absolute(href);
        if (!label || href && !url || role === 'CATALOG' && !url) return;
        const prefix = `${role}\n${label}`;
        const key = `${prefix}\n${url || ''}`;
        if (seen.has(key) || !url && withHref.has(prefix)) return;
        const previous = withoutHref.get(prefix);
        if (url && previous) { previous.url = url; withoutHref.delete(prefix); }
        else {
            const item = {role, label, url};
            links.push(item);
            if (!url) withoutHref.set(prefix, item);
        }
        if (url) withHref.add(prefix);
        seen.add(key);
    };
    return {add, links};
};
const structuredLinks = (node, add) => {
    if (!node) return;
    for (const [field, role] of [['actor', 'ACTOR'], ['director', 'DIRECTOR']]) {
        const people = Array.isArray(node[field]) ? node[field] : [node[field]];
        for (const person of people) {
            if (typeof person === 'string') add(role, person, null);
            else if (person) add(role, person.name, fieldUrl(person.url || person['@id']));
        }
    }
    const tags = Array.isArray(node.keywords) ? node.keywords :
        typeof node.keywords === 'string' ? node.keywords.split(',') : [];
    for (const tag of tags) add('TAG', tag, null);
};
const scopeFor = () => {
    const declared = document.querySelector('main [itemprop=mainEntity][itemscope],main[itemscope],article[itemprop=mainEntity]');
    if (declared) return declared;
    const main = document.querySelector('main');
    const heading = main?.querySelector('h1') || document.querySelector('h1');
    const scope = heading?.closest(`${detailEntity},main`);
    if (scope?.matches('.video') && !scope.matches(detailRecord)) {
        const article = scope.closest('article,main');
        if (article?.matches('article')) return article;
    }
    return scope || main || document.body;
};
const visibleMetadata = (scope, related) => {
    const heading = scope.querySelector('h1');
    return element => {
        if (related?.contains(element) || !core.displayed(element) ||
            element.closest('nav,[role=navigation],footer,aside,.comments,[data-ad],[data-advertisement],[rel~=sponsored i]')) return false;
        const entity = element.closest(detailEntity);
        const header = element.closest('header,[role=banner]');
        if (header && !entity?.contains(header)) return false;
        return !entity || entity.contains(scope) || entity.contains(heading);
    };
};
const microdataLinks = (scope, visible, add) => {
    for (const element of scope.querySelectorAll('[itemprop=actor],[itemprop=director],[itemprop=keywords]')) {
        if (!visible(element)) continue;
        const role = {actor: 'ACTOR', director: 'DIRECTOR', keywords: 'TAG'}[element.getAttribute('itemprop')];
        const anchors = element.matches('a[href]') ? [element] : element.querySelectorAll('a[href]');
        if (anchors.length) {
            for (const anchor of anchors) {
                if (visible(anchor)) add(role, core.textOf(anchor, 160), anchor.getAttribute('href').trim());
            }
        } else {
            const names = core.textOf(element, 320);
            for (const name of role === 'TAG' ? names.split(',') : [names]) add(role, name, null);
        }
    }
};
const addDeclaredLink = (link, inScope, main, add) => {
    const explicitTag = link.matches('[rel~=tag i]');
    const groupedTag = !!link.closest(tagArea);
    if (!inScope && !groupedTag && !(main && explicitTag)) return;
    const url = absolute(link.getAttribute('href').trim());
    if (!url) return;
    const {pathname, search, hash} = new URL(url);
    const label = core.textOf(link, 160);
    const tag = explicitTag || groupedTag || tagPath.test(pathname) || tagPath.test(fragmentPath(hash)) ||
        tagQuery.test(search) || /^#[^\s#]/.test(label);
    if (tag) add('TAG', label, url);
    else if (inScope && link.closest(about) && browseRoute.test(pathname + search)) add('CATALOG', label, url);
};
const declaredLinks = (scope, visible, add) => {
    microdataLinks(scope, visible, add);
    // The video's keyword block can be next to its article, not inside its description.
    const main = scope.closest('main');
    const page = main || (scope.matches(detailEntity) && scope.parentElement) || scope;
    for (const link of page.querySelectorAll(metadataAnchors)) {
        if (visible(link)) addDeclaredLink(link, scope.contains(link), main, add);
    }
};
const nextFor = root => {
    if (root) {
        const next = api.scanStructure({root}).pagination;
        return next?.url ? {...next, locator: null} : next || null;
    }
    const tab = core.relatedTab();
    return tab ? {id: 'related:open', kind: 'PAGINATION', locator: core.locator(tab, null),
        url: null, interaction: 'CLICK', value: 'related-open', timeoutMs: 8000, label: core.textOf(tab, 80)} : null;
};
const bounded = (result, key, values) => {
    const encoder = new TextEncoder();
    for (const value of values) {
        result[key].push(value);
        if (encoder.encode(JSON.stringify(result)).length > 32000) { result[key].pop(); return false; }
    }
    return true;
};
const readMetadata = (result, root, relatedOnly) => {
    const scope = scopeFor();
    const node = relatedOnly ? null : mainNode(result.pageUrl);
    result.title = plain(node?.name || node?.headline || core.textOf(scope.querySelector('h1'), 300) ||
        meta('og:title') || document.title, 300);
    if (relatedOnly) return;
    const visible = visibleMetadata(scope, root);
    const bag = linkBag();
    structuredLinks(node, bag.add);
    declaredLinks(scope, visible, bag.add);
    const description = Array.from(scope.querySelectorAll('[itemprop=description],.video-description')).find(visible);
    result.description = plain(node?.description || description?.innerText || meta('og:description'), 4000);
    result.canSearch = api.hasSearchControl();
    bounded(result, 'links', bag.links.slice(0, 60));
};
const scanDetail = (options = {}) => {
    const pageUrl = core.canonical(location.href);
    const unavailable = core.accessBarrier();
    if (unavailable) return {pageUrl, unavailable};
    const explicit = options.linkedResults ? document.body : core.relatedRoot();
    const fallback = !options.linkedResults && !explicit;
    const root = explicit || document.body;
    const related = root ? api.scan({scope: options.linkedResults ? 'listing' : 'related',
        cursor: options.cursor || null, limit: 12}) : {items: [], errors: []};
    if (related.errors.length) return {pageUrl, error: related.errors[0]};
    const result = {pageUrl, title: '', description: '', canSearch: false, links: [], related: [],
        relatedAction: options.linkedResults ? null : fallback ? nextFor(null) : nextFor(root),
        relatedCursor: related.nextCursor || null,
        relatedMore: !!related.nextCursor, relatedProgress: related.progress || 0};
    readMetadata(result, fallback ? null : root, options.relatedOnly);
    const cards = related.items.filter(item => item.itemType === 'VIDEO').map(item => ({
        title: item.title, pageUrl: item.pageUrl, posterUrl: item.posterUrl, itemType: 'VIDEO'}));
    if (!bounded(result, 'related', cards)) result.relatedMore = true;
    return result;
};
api.scanDetail = scanDetail;
}
