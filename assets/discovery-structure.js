{
const core = window.UVDiscoveryCore;
const {LIMITS, AD_PATH, NAV_PATH, PAGE_LINK, SOCIAL_HOST, NAV_TEXT, clock, readOptions, canonical,
    shape, videoLike, textOf, closest, displayed, walk, locator} = core;

// Site structure: every operation is backed by a real visible element.
const keyFor = (label, url) => {
    const text = String(label || '').toLowerCase().replace(/[^a-z0-9а-яё]+/gi, '-').slice(0, 40);
    if (text) return text;
    try { return shape(new URL(url)).replace(/[^a-z0-9]+/gi, '-') || 'item'; } catch (e) { return 'item'; }
};
const uniqueOperations = (operations) => {
    const seen = {};
    const result = [];
    operations.forEach((operation) => {
        if (!operation) return;
        let id = operation.id;
        let suffix = 1;
        while (seen[id]) id = operation.id + '-' + (++suffix);
        seen[id] = true;
        operation.id = id;
        result.push(operation);
    });
    return result;
};
const currentPath = location.pathname;
const blockedCategoryUrl = (parsed, inNav) => parsed.origin !== location.origin ||
    parsed.pathname === '/' || currentPath === parsed.pathname ||
    currentPath.startsWith(parsed.pathname + '/') || (!inNav && videoLike(parsed)) ||
    NAV_PATH.test(parsed.pathname) || AD_PATH.test(parsed.pathname) ||
    PAGE_LINK.test(parsed.pathname + parsed.search) || SOCIAL_HOST.test(parsed.hostname);
const repeatedCategoryShape = (parsed, shapeCounts) => {
    const path = shape(parsed);
    return shapeCounts[path] >= 3 ||
        /categor|genre|tag|collection|section|channel|rubric|theme/i.test(path);
};
const categoryUrlRejected = (url, parsed, inNav, shapeCounts, grouped) => url === canonical(location.href) ||
    blockedCategoryUrl(parsed, inNav) || (!inNav && !grouped && !repeatedCategoryShape(parsed, shapeCounts));
const tagLike = (parsed) => !!parsed &&
    (/\/tags?(\/|$)/i.test(parsed.pathname) || /[?&](tag|tags)=/i.test(parsed.search));
const profileLike = (parsed) => !!parsed &&
    (/(^|\/)(users?|profiles?|authors?|members?|models?|people|u)(\/|$)/i.test(parsed.pathname) ||
    /[?&](user|author|model|profile)=/i.test(parsed.search));
const cleanLabel = (raw) => String(raw || '').trim()
    .replace(/^(?:null|undefined|NaN)+/i, '')
    .replace(/^#/, '')
    .replace(/\d[\d,.]*\s*(?:videos?|роликов?|видео|clips?)\b.*$/i, '')
    .trim();
const isTagLink = (link) => tagLike(link.parsed) ||
    textOf(link.el, 80).trim().charAt(0) === '#';
const isPaginationLink = (element) =>
    !!closest(element, '[rel~="next" i],[rel~="prev" i],[class*="pagination" i],[aria-label*="pagination" i]') ||
    /^(?:next|prev(?:ious)?)\s*page\b/i.test(textOf(element, 80));
const tagOperation = (element, url) => {
    if (!displayed(element) || !url) return null;
    const label = cleanLabel(textOf(element, 80));
    if (!label || label.length > 80 || /^\d{1,3}$/.test(label)) return null;
    const elementLocator = locator(element, url);
    if (!elementLocator || elementLocator.candidates.length < 2) return null;
    return {id: 'tag:' + keyFor(label, url), kind: 'TAG', locator: elementLocator, url,
        interaction: 'CLICK', timeoutMs: 90000, label};
};
const buildTags = (links) => {
    const tags = [];
    const seen = {};
    links.forEach((link) => {
        if (tags.length >= 200 || !link.internal || !isTagLink(link) ||
            isPaginationLink(link.el)) return;
        if (videoLike(link.parsed) || AD_PATH.test(link.parsed.pathname) ||
            SOCIAL_HOST.test(link.parsed.hostname) || seen[link.url]) return;
        const operation = tagOperation(link.el, link.url);
        if (!operation) return;
        seen[link.url] = true;
        tags.push(operation);
    });
    return tags;
};
const categoryOperation = (element, url, parsed, inNav, shapeCounts, grouped) => {
    if (!displayed(element)) return null;
    const rawLabel = textOf(element, 80);
    const label = cleanLabel(rawLabel);
    if (!label || NAV_TEXT.test(label) ||
        /go to homepage|hide .*menu|show .*menu|skip to|\bmenu\b|^upload$|^premium$|earn money|about us|glossary|^conditions$|start testing now/i.test(label) ||
        /^\d{1,3}$/.test(label)) return null;
    if (url && categoryUrlRejected(url, parsed, inNav, shapeCounts, grouped)) return null;
    if (!url && !inNav && element.getAttribute('data-category') === null) return null;
    const elementLocator = locator(element, url);
    if (!elementLocator || elementLocator.candidates.length < 2) return null;
    return {id: 'category:' + keyFor(label, url || location.href), kind: 'CATEGORY',
        locator: elementLocator, url, interaction: 'CLICK', timeoutMs: 90000, label};
};
const buildCategories = (links, buttons) => {
    const shapeCounts = {};
    const parentCounts = new Map();
    const candidates = [];
    links.forEach((link) => {
        const inNav = !!closest(link.el, 'nav,header,[role=navigation],[role=menubar],' +
            '[role=tablist],[aria-label*="breadcrumb" i],.breadcrumb');
        if (!link.internal || (!inNav && videoLike(link.parsed)) || isTagLink(link) ||
            profileLike(link.parsed) || isPaginationLink(link.el) || closest(link.el, 'article') ||
            NAV_PATH.test(link.parsed.pathname)) return;
        if (PAGE_LINK.test(link.parsed.pathname + link.parsed.search) ||
            AD_PATH.test(link.parsed.pathname) || SOCIAL_HOST.test(link.parsed.hostname)) return;
        if (!displayed(link.el) || /^\d{1,3}$/.test(textOf(link.el, 80))) return;
        candidates.push(link);
        const path = shape(link.parsed);
        shapeCounts[path] = (shapeCounts[path] || 0) + 1;
        const parent = link.el.parentElement;
        if (parent) parentCounts.set(parent, (parentCounts.get(parent) || 0) + 1);
    });
    const categories = [];
    const seen = {};
    const consider = (element, url, parsed, inNav) => {
        if (categories.length >= 200) return;
        if (url && seen[url]) return;
        const parent = element.parentElement;
        const grouped = !!parent && (parentCounts.get(parent) || 0) >= 3;
        const operation = categoryOperation(element, url, parsed, inNav, shapeCounts, grouped);
        if (!operation) return;
        if (url) seen[url] = true;
        categories.push(operation);
    };
    candidates.forEach((link) => consider(link.el, link.url, link.parsed, !!closest(link.el,
        'nav,header,[role=navigation],[role=menubar],[role=tablist],' +
        '[aria-label*="breadcrumb" i],.breadcrumb')));
    buttons.forEach((button) => consider(button.el, null, null, !!closest(button.el,
        'nav,[role=tablist],[role=navigation],[role=menubar]')));
    return categories;
};
const controlLabel = (element) => {
    let label = null;
    try { label = element.labels && element.labels[0]; } catch (e) { label = null; }
    if (!label) label = closest(element, 'label');
    if (label && textOf(label, 80)) return textOf(label, 80);
    const aria = element.getAttribute('aria-label');
    if (aria) return aria.slice(0, 80);
    const name = element.getAttribute('name');
    return name ? name.slice(0, 80) : textOf(element, 80);
};
const visibleFilterHost = (element) => {
    const label = closest(element, 'label');
    if (label && displayed(label)) return label;
    const parent = element.parentElement;
    if (parent && displayed(parent) && !displayed(element)) return parent;
    return element;
};
const filterWords = /filter|filters|sort|сортир|фильтр/i;
const filterLinkHost = (element) => !closest(element, 'form[role="search"],[role="search"]') && (!!closest(element,
    'form,[role="group"],[aria-label*="filter" i],[aria-label*="sort" i],' +
    '[class*="filter" i],[class*="sort" i]') ||
    /[?&](filter|filters|sort|order|genre|year|quality|lang|language)=/i.test(element.href || ''));
const filterTriggerOperation = () => {
    const triggers = document.querySelectorAll('button,[role="button"],a[href="#"]');
    for (let index = 0; index < triggers.length && index < 80; index++) {
        const trigger = triggers[index];
        if (!displayed(trigger)) continue;
        const label = textOf(trigger, 80) || trigger.getAttribute('aria-label') || '';
        if (!filterWords.test(label) || !(trigger.getAttribute('aria-expanded') !== null ||
            trigger.getAttribute('aria-controls') || trigger.getAttribute('aria-haspopup'))) continue;
        const elementLocator = locator(trigger, null);
        if (!elementLocator || elementLocator.candidates.length < 2) continue;
        return {id: 'filter:open', kind: 'FILTER', locator: elementLocator, url: null,
            interaction: 'CLICK', timeoutMs: 10000, label};
    }
    return null;
};
const filterKind = (element, url, label) => {
    const context = textOf(closest(element, 'form,[role="group"],[aria-label],[class*="sort" i]') || element, 160);
    return /sort|order|сортир|порядок/i.test(label + ' ' + context + ' ' + (url ? url.search : ''))
        ? 'SORT' : 'FILTER';
};
const filterLinkOperation = (element, url) => {
    const host = closest(element, 'form,[role="group"],[aria-label*="filter" i],' +
        '[aria-label*="sort" i],[class*="filter" i],[class*="sort" i]');
    if (!host && !(url && /[?&](filter|filters|sort|order|genre|year|quality|lang|language)=/i.test(url.search))) return null;
    if (!displayed(element) && !(host && displayed(host))) return null;
    const label = cleanLabel(textOf(element, 80));
    if (!label || /^(back|close|назад|закрыть)$/i.test(label)) return null;
    const elementLocator = locator(element, url);
    if (!elementLocator || elementLocator.candidates.length < 2) return null;
    const kind = filterKind(element, url, label);
    return {id: (kind === 'SORT' ? 'sort:' : 'filter:') + keyFor(label, url || location.href),
        kind, locator: elementLocator, url, interaction: 'CLICK', timeoutMs: 10000, label};
};
const filterPriority = (operation) => operation.id === 'filter:open' ? -1
    : /^(показать|применить|сброс|show|apply|reset)/i.test(operation.label || '') ? 0
        : operation.kind === 'SORT' ? 1 : 2;
const buildFilters = (controls, filterLinks) => {
    const filters = [];
    const opener = filterTriggerOperation();
    if (opener) filters.push(opener);
    const seenControls = [];
    controls.forEach((control) => {
        if (seenControls.indexOf(control.el) >= 0) return;
        seenControls.push(control.el);
        const host = visibleFilterHost(control.el);
        if (!displayed(host)) return;
        const label = controlLabel(control.el) || cleanLabel(textOf(host, 80));
        if (!label || /subscribe|newsletter|cookie|agree|terms|login|password|подписк|соглас/i.test(label)) return;
        let elementLocator = displayed(control.el) ? locator(control.el, null) : null;
        if (!elementLocator || elementLocator.candidates.length < 2) elementLocator = locator(host, null);
        if (!elementLocator || elementLocator.candidates.length < 2) return;
        const sort = /sort|сортир|порядок/i.test(label + ' ' + (control.el.getAttribute('name') || '') +
            ' ' + (control.el.id || ''));
        if (control.type === 'select') {
            const options = control.el.options || [];
            for (let at = 0; at < options.length && filters.length < 200; at++) {
                const option = options[at];
                const optionLabel = cleanLabel(option.textContent || '') || option.value;
                if (!optionLabel) continue;
                filters.push({id: 'filter:' + keyFor(label + ' ' + optionLabel, location.href),
                    kind: (sort ? 'SORT' : 'FILTER'), locator: elementLocator, url: null,
                    interaction: 'SELECT', timeoutMs: 10000,
                    label: label + ' · ' + optionLabel + (option.selected ? '  ✓' : ''),
                    value: option.value ? String(option.value) : optionLabel});
            }
            return;
        }
        filters.push({id: (sort ? 'sort:' : 'filter:') + keyFor(label, location.href),
            kind: (sort ? 'SORT' : 'FILTER'), locator: elementLocator, url: null,
            interaction: (control.type === 'range' ? 'SELECT'
                : control.type === 'toggle' ? 'TOGGLE' : 'CLICK'), timeoutMs: 10000, label});
    });
    filterLinks.forEach((element) => {
        let url = null;
        try { url = canonical(element.href); } catch (e) { url = null; }
        const operation = filterLinkOperation(element, url);
        if (operation) filters.push(operation);
    });
    return filters.sort((left, right) => filterPriority(left) - filterPriority(right)).slice(0, 200);
};
const buildSearch = (inputs) => {
    let best = null;
    let bestScore = -1;
    inputs.forEach((input) => {
        if (!displayed(input)) return;
        let score = 0;
        const type = (input.getAttribute('type') || '').toLowerCase();
        if (type === 'search') score += 3;
        if (input.getAttribute('role') === 'searchbox') score += 3;
        if (/^(q|query|search|s)$/i.test(input.getAttribute('name') || '')) score += 2;
        if (/search|поиск/i.test(input.getAttribute('placeholder') || '')) score += 1;
        const form = closest(input, 'form');
        if (form) {
            if (form.getAttribute('role') === 'search') score += 3;
            if (/search|поиск/i.test(form.getAttribute('action') || '')) score += 2;
        }
        if (score > bestScore) { bestScore = score; best = input; }
    });
    if (!best) return null;
    const elementLocator = locator(best, null);
    if (!elementLocator || elementLocator.candidates.length < 2) return null;
    const form = closest(best, 'form');
    const opener = form && form.querySelector('button[type=submit],input[type=submit],button:not([type])');
    return {id: 'search:primary', kind: 'SEARCH', locator: elementLocator, url: null,
        interaction: 'TYPE_AND_SUBMIT', timeoutMs: 90000,
        label: (best.getAttribute('placeholder') || best.getAttribute('aria-label') || 'Поиск').slice(0, 80),
        opener: (opener ? locator(opener, null) : null)};
};
const paginationOperation = (element, url, interaction, label) => {
    const elementLocator = locator(element, url);
    return elementLocator && elementLocator.candidates.length >= 2
        ? {id: 'pagination:next', kind: 'PAGINATION', locator: elementLocator, url,
            interaction, timeoutMs: 90000, label} : null;
};
const buildPagination = (nextLinks, pageLinks, moreLinks, sentinels) => {
    for (let index = 0; index < nextLinks.length; index++) {
        const next = nextLinks[index];
        if (new URL(next.url).origin !== location.origin) continue;
        const operation = paginationOperation(next.el, next.url, 'CLICK', 'Следующая страница');
        if (operation) return operation;
    }
    const current = currentPageNumber();
    const pages = pageLinks.filter((link) => link.number > current && link.url !== location.href &&
        new URL(link.url).origin === location.origin).sort((left, right) => left.number - right.number);
    if (pages.length) {
        const page = paginationOperation(pages[0].el, pages[0].url, 'CLICK', 'Страница ' + pages[0].number);
        if (page) return page;
    }
    for (let index = 0; index < moreLinks.length; index++) {
        const more = moreLinks[index];
        if (more.url && new URL(more.url).origin !== location.origin) continue;
        const operation = paginationOperation(more.el, more.url, 'CLICK', textOf(more.el, 80) || 'Ещё');
        if (operation) return operation;
    }
    for (let index = 0; index < sentinels.length; index++) {
        const operation = paginationOperation(sentinels[index], null, 'SCROLL', 'Бесконечная лента');
        if (operation) return operation;
    }
    return null;
};
const pageNumberFor = (label, parsed) => {
    const pathPage = (/\/page(\d+)/i.exec(parsed.pathname) || [])[1];
    const queryPage = parsed.searchParams.get('page') || parsed.searchParams.get('p');
    const labeledPage = /^\d{1,3}$/.test(label) ? label : null;
    const value = parseInt(queryPage || pathPage || labeledPage || '', 10);
    return isFinite(value) ? value : 0;
};
const currentPageNumber = () => {
    try {
        const current = new URL(location.href);
        const query = current.searchParams.get('page') || current.searchParams.get('p');
        const path = (/\/page(\d+)/i.exec(current.pathname) || [])[1];
        const value = parseInt(query || path || '1', 10);
        return isFinite(value) && value > 0 ? value : 1;
    } catch (e) { return 1; }
};
const recordLink = (element, collected) => {
    const pageUrl = canonical(element.href);
    if (!pageUrl) return;
    const parsed = new URL(pageUrl);
    const label = textOf(element, 120);
    const rel = (element.getAttribute('rel') || '').toLowerCase();
    collected.links.push({el: element, url: pageUrl, internal: parsed.origin === location.origin, parsed});
    const chrome = !!closest(element, 'nav,header,footer,[role=navigation]');
    if (!chrome && (/(^|\s)next(\s|$)/.test(rel) ||
        /^(?:next(?:\s+page)?|следующая(?:\s+страница)?|далее|вперёд|[>»→]+)\s*(?:[>»→]+)?$/i.test(label))) {
        collected.nextLinks.push({el: element, url: pageUrl});
    }
    const pageNumber = pageNumberFor(label, parsed);
    if (!chrome && pageNumber > 0) collected.pageLinks.push({el: element, url: pageUrl, number: pageNumber});
    if (!chrome && /^(load more|show more|показать ещё|загрузить ещё|ещё)$/i.test(label)) {
        collected.moreLinks.push({el: element, url: pageUrl});
    }
};
const recordInput = (element, collected) => {
    const type = (element.getAttribute('type') || 'text').toLowerCase();
    if (type === 'search' || element.getAttribute('role') === 'searchbox' ||
        /^(q|query|search|s|keyword|keywords)$/i.test(element.getAttribute('name') || '') ||
        /search|поиск/i.test(element.getAttribute('placeholder') || '')) collected.searchInputs.push(element);
    if (type === 'checkbox' || type === 'radio' || type === 'range') {
        collected.controls.push({el: element, type});
    }
};
const recordButton = (element, collected) => {
    const categoryButton = element.getAttribute('data-category') !== null ||
        closest(element, 'nav,[role=tablist],[role=navigation],[role=menubar]');
    if (categoryButton) collected.buttons.push({el: element});
    else if (filterLinkHost(element) && displayed(element)) {
        collected.controls.push({el: element, type: 'button'});
    } else if ((element.getAttribute('aria-pressed') !== null || element.getAttribute('role') === 'switch') &&
        filterLinkHost(element)) {
        collected.controls.push({el: element, type: 'toggle'});
    }
    if (!closest(element, 'nav,header,footer,[role=navigation]') &&
        /^(load more|show more|показать ещё|загрузить ещё|ещё)$/i.test(textOf(element, 80))) {
        collected.moreLinks.push({el: element, url: null});
    }
};
const recordSentinel = (element, collected) => {
    if ((element.getAttribute('data-sentinel') !== null ||
        element.getAttribute('data-infinite') !== null ||
        element.getAttribute('data-load-more') !== null) && displayed(element)) {
        collected.sentinels.push(element);
    }
};
const collect = (options) => {
    const collected = {links: [], buttons: [], searchInputs: [], controls: [], filterLinks: [],
        nextLinks: [], pageLinks: [], moreLinks: [], sentinels: [],
        stats: {visited: 0, truncated: true, elapsedMs: 0}};
    // The filter drawer sits at the end of large pages and can fall outside the bounded walk.
    const addFilterLink = (element) => {
        if (collected.filterLinks.indexOf(element) < 0) collected.filterLinks.push(element);
    };
    // Pagination usually sits below a large feed, outside the bounded walk.
    document.querySelectorAll('a[rel~="next"],a[rel="next"],[class*="pagination" i] a,' +
        'a[href*="page="],a[href*="p="],a[aria-label*=next i]')
        .forEach((element, index) => {
            if (index >= 60) return;
            const anchor = element.tagName === 'A' ? element : closest(element, 'a');
            if (anchor) recordLink(anchor, collected);
        });
    try {
        collected.stats = walk(document.body, options, (element) => {
            if (element.tagName === 'A') {
                recordLink(element, collected);
                if (filterLinkHost(element)) addFilterLink(element);
            } else if (element.tagName === 'INPUT') recordInput(element, collected);
            else if (element.tagName === 'SELECT') collected.controls.push({el: element, type: 'select'});
            else if (element.tagName === 'BUTTON') recordButton(element, collected);
            else recordSentinel(element, collected);
            return true;
        });
    } catch (error) { collected.stats = {visited: 0, truncated: true, elapsedMs: 0}; }
    return collected;
};
const scanStructure = (raw) => {
    const options = readOptions(raw);
    const started = clock();
    const collected = collect(options);
    const categories = buildCategories(collected.links, collected.buttons);
    const tags = buildTags(collected.links);
    const filters = buildFilters(collected.controls, collected.filterLinks);
    const search = buildSearch(collected.searchInputs);
    const pagination = buildPagination(collected.nextLinks, collected.pageLinks,
        collected.moreLinks, collected.sentinels);
    return {url: location.href, categories: uniqueOperations(categories), tags: uniqueOperations(tags),
        search, filters: uniqueOperations(filters), pagination,
        stats: {elementsVisited: collected.stats.visited, groups: categories.length + tags.length,
            truncated: collected.stats.truncated, elapsedMs: Math.round(clock() - started),
            items: categories.length + tags.length + filters.length + (search ? 1 : 0) +
                (pagination ? 1 : 0)},
        errors: []};
};
window.UVDiscovery.scanStructure = scanStructure;
}
