{
const {classify, displayed, textOf, cleanLabel, locator, resolve, walk, readOptions,
    primaryLink, permittedCardLink, accessBarrier, siteFooter, activeLike, controlBar} = window.UVDiscoveryCore;
const nextText = /^(?:next(?:\s+page)?|следующая(?:\s+страница)?|далее|вперёд|[>»→]+)(?:\s*[>»→]+)?$/i;
const moreText = /^(?:load more|show more|показать ещё|загрузить ещё)$/i;
const urlFor = element => {
    const href = element.getAttribute('href')?.trim();
    return href && !href.startsWith('#') ? resolve(element.href) : null;
};
const labelFor = element => {
    const label = element.labels && element.labels[0];
    return cleanLabel(textOf(label || element, 80) || element.name || '');
};
// A styled checkbox or radio is often a 0x0 input under a visible label: click the label.
const visibleLabel = element => {
    if (!element) return null;
    if (element.matches && element.matches('input[type=checkbox i],input[type=radio i]')) {
        const labels = element.labels ? Array.from(element.labels) : [];
        const wrap = element.closest && element.closest('label');
        if (wrap && labels.indexOf(wrap) < 0) labels.push(wrap);
        if (!labels.length && element.id) {
            const linked = document.querySelector(`label[for="${CSS.escape(element.id)}"]`);
            if (linked) labels.push(linked);
        }
        for (const label of labels) if (displayed(label)) return label;
    }
    return displayed(element) ? element : null;
};
const groupLabelFor = (el) => {
    const fieldset = el.closest && el.closest('fieldset');
    const legend = fieldset && fieldset.querySelector('legend');
    if (legend && displayed(legend)) return cleanLabel(textOf(legend, 60)) || '';
    const group = el.closest && el.closest('[role=group],[role=radiogroup],[role=tablist],[role=listbox]');
    const named = group && (group.getAttribute('aria-label') || '');
    if (named && displayed(group)) return cleanLabel(named) || named.trim();
    const bar = controlBar && controlBar(el);
    if (bar && bar.label) return cleanLabel(bar.label) || bar.label.trim();
    if (el.type === 'radio' && el.name) return cleanLabel(el.name) || el.name;
    return '';
};
const keyFor = (url, target, value) => url || JSON.stringify([target.candidates[0], value]);
const operation = (kind, el, label, url = null, interaction = 'CLICK', value = null) => {
    const target = locator(el, url);
    if (!target || !label) return null;
    return {kind, locator: target, url, interaction, label, value, timeoutMs: 10000};
};
const addControl = (ops, kind, el, url) => {
    const label = labelFor(el);
    if (el.tagName === 'SELECT') {
        const group = cleanLabel(textOf(el.labels && el.labels[0] || el, 60) || '') || label;
        for (const option of el.options) {
            if (option.disabled || option.parentElement.disabled) continue;
            const name = cleanLabel(option.label) || option.value;
            if (!name) continue;
            const text = `${label} · ${name}${option.selected ? '  ✓' : ''}`.slice(0, 120);
            const op = operation(kind, el, text, null, 'SELECT', option.value);
            if (op) ops.push(Object.assign(op, {group, option: name, control: 'SELECT', active: !!option.selected}));
        }
        return;
    }
    const type = (el.getAttribute('type') || '').toLowerCase();
    if (el.tagName === 'INPUT' && (type === 'checkbox' || type === 'radio' || type === 'range')) {
        const target = type === 'range' ? (displayed(el) ? el : visibleLabel(el)) : visibleLabel(el);
        if (!target) return;
        const raw = labelFor(el) || cleanLabel(el.value || '');
        if (!raw || /^(back|close|назад|закрыть)$/i.test(raw)) return;
        const interaction = type === 'range' ? 'SELECT' : 'TOGGLE';
        const op = operation(kind, target, raw, null, interaction, type === 'range' ? el.value : null);
        if (!op) return;
        ops.push(Object.assign(op, {
            group: groupLabelFor(el), option: raw,
            control: type === 'radio' ? 'RADIO' : type === 'checkbox' ? 'TOGGLE' : 'RANGE',
            active: !!el.checked || activeLike(target) || activeLike(el)}));
        return;
    }
    if (/^(back|close|назад|закрыть)$/i.test(label)) return;
    const interaction = el.type === 'checkbox' || el.type === 'radio' ? 'TOGGLE' :
        el.type === 'range' ? 'SELECT' : 'CLICK';
    const op = operation(kind, el, label, url, interaction);
    if (!op) return;
    const bar = controlBar && controlBar(el);
    if (bar) {
        const group = bar.label ? (cleanLabel(bar.label) || bar.label.trim()) : '';
        Object.assign(op, {group: group, option: label, control: 'OPTIONS', active: activeLike(el)});
    }
    ops.push(op);
};
const searchRank = el => (el.type === 'search' ? 3 : 0) +
    (el.getAttribute('role') === 'searchbox' ? 3 : 0) +
    (el.closest('[role=search],.search-form') ? 3 : 0) + (/^(q|query|search|s)$/i.test(el.name) ? 2 : 0);
const modalRoot = 'dialog,[role=dialog],.search-modal';
const searchTriggers = '[aria-controls],.open-search-modal';
const searchInputs = 'input:not([type]),input[type=text i],input[type=search i],textarea';
const searchWords = /search|поиск|найти|искать|find|suche/i;
const usableOpener = el => displayed(el) && !el.closest(':disabled,[aria-disabled=true],[inert]') &&
    !(el.form && el.type === 'submit');
// A visible icon-only button or a labelled button that looks like it opens the site's search.
const searchyElement = el => {
    if (!el || el.matches('input,textarea,select')) return false;
    const own = [el.id || '', typeof el.className === 'string' ? el.className : '', el.getAttribute('aria-label') || '',
        el.getAttribute('title') || '', el.getAttribute('data-action') || ''].join(' ');
    if (searchWords.test(own)) return true;
    const text = textOf(el, 80).trim();
    if (/^(?:search|поиск|найти|искать|suche|find|open search|search videos?|поиск по сайту)$/i.test(text)) return true;
    if (el.querySelector('[class*="search" i],[id*="search" i],[class*="magnif" i]')) return true;
    const parent = el.parentElement;
    return !!parent && searchWords.test([parent.id || '', typeof parent.className === 'string' ? parent.className : ''].join(' '));
};
const searchOpener = input => {
    const modal = input.closest(modalRoot);
    const container = modal || input.closest('form,[class*="search" i],[id*="search" i]') || input.parentElement;
    // 1. A declared trigger (aria-controls) or a recognizable open-search-modal button.
    if (container) {
        const modals = document.querySelectorAll(`:is(${modalRoot}) .search-form`);
        for (const el of document.querySelectorAll(searchTriggers)) {
            if (!usableOpener(el) || container.contains(el) || (modal && modal.contains(el))) continue;
            const target = el.getAttribute('aria-controls')?.trim();
            if (target) {
                const node = document.getElementById(target);
                if (!node || node.contains(el)) continue;
                if (node.contains(input) || node === container || (modal && (node === modal || node.contains(modal)))) {
                    return locator(el, null);
                }
            } else if (modal && el.matches('.open-search-modal') && modals.length === 1) {
                return locator(el, null);
            }
        }
    }
    // 2. A field in view needs no opener.
    if (displayed(input)) return null;
    // 3. A hidden field (drawer, overlay, menu): find the visible control that opens it.
    let best = null, bestScore = 0;
    for (const el of document.querySelectorAll('button,a,[role=button],[tabindex],input[type=button],label')) {
        if (el === input || el.contains(input) || !usableOpener(el)) continue;
        if (el.matches('input,select,textarea') && el.type !== 'button') continue;
        if (container && container.contains(el)) continue;
        const form = el.closest('form');
        if (form && form.contains(input)) continue;
        if (!searchyElement(el)) continue;
        let score = 1;
        if (el.tagName === 'BUTTON' || el.getAttribute('role') === 'button') score += 1;
        if (el.hasAttribute('aria-controls') || el.hasAttribute('aria-expanded') || el.hasAttribute('aria-haspopup')) score += 1;
        const own = [el.id || '', typeof el.className === 'string' ? el.className : '', el.getAttribute('aria-label') || ''].join(' ');
        if (/open|toggle|show|открыть/i.test(own)) score += 2;
        if (searchWords.test(own) || searchWords.test(textOf(el, 80))) score += 1;
        if (el.querySelector('[class*="search" i],[class*="magnif" i]')) score += 1;
        if (el.matches('a[href]') && !/^(?:#|javascript:)/i.test(el.getAttribute('href') || '') && !el.hasAttribute('aria-controls')) score -= 2;
        if (score > bestScore) { best = el; bestScore = score; }
    }
    return best && bestScore > 0 ? locator(best, null) : null;
};
const dynamicSearch = () => {
    for (const trigger of document.querySelectorAll(searchTriggers)) {
        const name = textOf(trigger, 80);
        if (!usableOpener(trigger) ||
            !trigger.matches('.open-search-modal') && !/search|поиск/i.test(name)) continue;
        const id = trigger.getAttribute('aria-controls')?.trim();
        const target = id && document.getElementById(id);
        if (id && (!target || target.contains(trigger))) continue;
        const root = target ? `#${CSS.escape(id)}` : `:is(${modalRoot})`;
        // An existing disabled or decorative input is not a deferred search field.
        if (document.querySelector(`${root} :is(${searchInputs})`)) continue;
        const selector = `${root} :is(input[type=search],input[role=searchbox],.search-form input[name=q])`;
        return {id: 'search:primary', kind: 'SEARCH', locator: {candidates: [{selector}]},
            opener: locator(trigger, null), interaction: 'TYPE_AND_SUBMIT', url: null,
            timeoutMs: 90000, label: name || 'Поиск'};
    }
    return null;
};
const usableSearch = input => !input.readOnly && !input.matches(':disabled') && !input.closest('[inert]');
const hasSearchControl = () => {
    for (const input of document.querySelectorAll(searchInputs)) {
        if (usableSearch(input) && classify(input)?.kind === 'SEARCH' &&
            (displayed(input) || searchOpener(input))) return true;
    }
    return !!dynamicSearch();
};
const buildSearch = inputs => {
    let input = null;
    let opener = null;
    let rank = -1;
    for (const el of inputs) {
        if (!usableSearch(el)) continue;
        const visible = displayed(el);
        const trigger = visible ? null : searchOpener(el);
        if (!visible && !trigger) continue;
        const score = searchRank(el) + (visible ? 100 : 0);
        if (score <= rank) continue;
        rank = score;
        input = el;
        opener = trigger;
    }
    if (!input) return dynamicSearch();
    const label = (input.placeholder || input.getAttribute('aria-label') || 'Поиск').slice(0, 80);
    const search = operation('SEARCH', input, label, null, 'TYPE_AND_SUBMIT');
    return search && Object.assign(search, {id: 'search:primary', timeoutMs: 90000, opener});
};
const pageNumber = raw => {
    const url = new URL(raw, location.href);
    return Number(url.searchParams.get('page') || url.searchParams.get('p') ||
        (/\/page\/?(\d+)(?:\/|$)/i.exec(url.pathname) || [])[1]) || 0;
};
const paginationRank = (el, url, currentPage) => {
    const rel = (el.getAttribute('rel') || '').toLowerCase().split(/\s+/);
    if (rel.includes('prev') || el.getAttribute('aria-current') === 'page') return null;
    if (url && new URL(url).origin !== location.origin) return null;
    if (rel.includes('next')) return [0, 'CLICK'];
    const label = textOf(el, 80);
    if (nextText.test(label)) return [1, 'CLICK'];
    if (moreText.test(label)) return [2, 'CLICK'];
    if (el.matches('[data-sentinel],[data-infinite],[data-load-more]')) return [1e9, 'SCROLL'];
    const page = url ? pageNumber(url) || (/^\d+$/.test(label) ? Number(label) : 0) : 0;
    return page > currentPage ? [10 + page, 'CLICK'] : null;
};
const buildPagination = (elements, root) => {
    const active = root.querySelector('[aria-current=page]');
    const currentPage = Number(textOf(active, 12)) || pageNumber(location.href) || 1;
    const documentUrl = location.href.split('#', 1)[0];
    let result = null;
    let rank = Infinity;
    for (const el of elements) {
        const url = urlFor(el);
        const candidate = paginationRank(el, url, currentPage);
        if (!candidate || candidate[0] >= rank) continue;
        const label = textOf(el, 80) || (candidate[1] === 'SCROLL' ? 'Бесконечная лента' : 'Следующая страница');
        const onPage = url?.split('#', 1)[0] === documentUrl;
        const target = el.tagName !== 'LINK' && (onPage || el.onclick) ? null : url;
        const next = operation('PAGINATION', el, label, target, candidate[1]);
        if (!next) continue;
        result = next;
        rank = candidate[0];
    }
    return result && Object.assign(result, {id: 'pagination:next', timeoutMs: 90000});
};
const selectOperations = (operations, seen) => {
    const result = [];
    const counts = new Map();
    for (const op of operations) {
        if (!op) continue;
        const key = keyFor(op.url, op.locator, op.value);
        if (seen.has(key)) continue;
        seen.add(key);
        let hash = 0;
        for (let i = 0; i < key.length; i++) hash = (Math.imul(hash, 31) + key.charCodeAt(i)) | 0;
        const id = `${op.kind.toLowerCase()}:${(hash >>> 0).toString(36)}`;
        const occurrence = (counts.get(id) || 0) + 1;
        counts.set(id, occurrence);
        op.id = occurrence === 1 ? id : `${id}:${occurrence}`;
        result.push(op);
        if (result.length >= 200) break;
    }
    return result;
};
const probeOperation = el => {
    const result = operation('PAGINATION', el, 'Бесконечная лента', null, 'SCROLL', 'probe');
    return result && Object.assign(result, {id: 'pagination:probe'});
};
const scrollProbe = root => {
    // Scrolling straight to the footer may skip an intersection sentinel above it.
    const trigger = root.querySelector('.home-feed-videos-wrapper #scrollTrigger');
    if (trigger && displayed(trigger)) return probeOperation(trigger);
    const feed = root.querySelector('[role=feed],[data-results],.results,.feed');
    if (!feed || !displayed(feed)) return null;
    const container = feed.closest('[data-scroll-container]') || feed;
    if (container.scrollHeight <= container.clientHeight &&
        document.documentElement.scrollHeight <= innerHeight) return null;
    let card = feed.lastElementChild;
    for (let count = 0; card && count < 10; count++, card = card.previousElementSibling) {
        const link = primaryLink(card, null);
        const ownLink = card.matches('a[href]') ? card : link;
        const type = ownLink && classify(ownLink, {card});
        if (!ownLink || !permittedCardLink(ownLink, type)) continue;
        return probeOperation(card);
    }
    return null;
};
const scanStructure = raw => {
    const unavailable = accessBarrier();
    if (unavailable) return {url: location.href, unavailable, categories: [], tags: [], filters: [], errors: []};
    const options = readOptions(raw);
    const collected = {CATEGORY: [], TAG: [], FILTER: [], SORT: [], SEARCH: [], PAGINATION: []};
    const seenElements = new Set();
    const visit = el => {
        if (!el.matches('a,link,button,[role=button],input,textarea,select,[data-category],' +
            '[data-sentinel],[data-infinite],[data-load-more]') || seenElements.has(el)) return;
        seenElements.add(el);
        const result = classify(el);
        if (!result || !collected[result.kind] ||
            (result.kind !== 'SEARCH' && el.tagName !== 'LINK' && !displayed(el) &&
                !((result.kind === 'FILTER' || result.kind === 'SORT') && visibleLabel(el)))) return;
        if (result.kind !== 'SEARCH' && result.kind !== 'PAGINATION' && siteFooter(el)) return;
        const bucket = collected[result.kind];
        if (result.kind === 'SEARCH' || result.kind === 'PAGINATION') bucket.push(el);
        else if (result.kind === 'FILTER' || result.kind === 'SORT') addControl(bucket, result.kind, el, urlFor(el));
        else bucket.push(operation(result.kind, el, labelFor(el), urlFor(el)));
    };
    const root = raw?.root || document.body;
    root.querySelectorAll('input,textarea,select,nav[aria-label] a[href],a[rel~=tag i],' +
        '[data-category],[data-sentinel],[data-infinite],[data-load-more]').forEach(visit);
    (raw?.root || document).querySelectorAll('link[rel~=next i],a[rel~=next i],[aria-label*=pagination i] a,' +
        '[class*=pagination i] a,a[href*="?page="],a[href*="&page="],a[href*="/page"]').forEach(visit);
    const stats = walk(root, options, visit);
    const search = buildSearch(collected.SEARCH);
    const pagination = buildPagination(collected.PAGINATION, root) || (raw?.probe === true ? scrollProbe(root) : null);
    const seen = new Set(pagination?.url ? [pagination.url] : []);
    const filters = selectOperations(collected.SORT.concat(collected.FILTER), seen);
    const tags = selectOperations(collected.TAG, seen);
    const categories = selectOperations(collected.CATEGORY, seen);
    return {url: location.href, search, pagination, filters, tags, categories, errors: [],
        stats: {elementsVisited: stats.visited, truncated: stats.truncated, elapsedMs: stats.elapsedMs}};
};
window.UVDiscovery.scanStructure = scanStructure;
window.UVDiscovery.hasSearchControl = hasSearchControl;
}
