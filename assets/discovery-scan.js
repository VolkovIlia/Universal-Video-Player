{
const core = window.UVDiscoveryCore;
const api = window.UVDiscovery;
const MAX_BYTES = 384 * 1024;
const MAX_ITEMS = 96;
const fieldRanks = {JSON_LD: 5, MICRODATA: 4, MEDIA: 3, OPEN_GRAPH: 3, ARIA: 2, STRUCTURAL: 2, TEXT: 1};
const relatedLabel = /^(?:related(?:\s+(?:videos?|clips?|content))?|more\s+videos?|similar(?:\s+videos?)?|recommended(?:\s+for\s+you|\s+videos?)?|you\s+may\s+(?:also\s+)?like|похожие(?:\s+видео)?|рекомендации|с\s+этим\s+также\s+смотрят)$/i;
const relatedName = /(?:^|[-_\s])(?:related|similar|recommended)(?:$|[-_\s])/i;
const videoHref = /(?:view_video|watch|\/video(?:\/|\?|$)|\/post\/[0-9a-f]{6,})/i;
const relatedTab = () => Array.from(document.querySelectorAll('button[aria-controls],[role=tab][aria-controls],a[aria-controls]'))
    .find(el => core.displayed(el) && relatedLabel.test(core.textOf(el, 80)));
const relatedRoot = () => {
    const tab = relatedTab();
    const controlled = tab && document.getElementById(tab.getAttribute('aria-controls'));
    if (controlled && core.displayed(controlled)) return controlled;
    const candidates = document.querySelectorAll('section,aside,ul,ol,[role=region],[role=tabpanel],' +
        '[id*=related i],[id*=similar i],[id*=recommended i],[class*=related i],[class*=similar i],[class*=recommended i]');
    let best = null, bestDepth = -1;
    for (const root of candidates) {
        if (!core.displayed(root) || root.closest('header,footer,nav')) continue;
        const names = (root.id || '') + ' ' + (typeof root.className === 'string' ? root.className : '');
        const heading = root.querySelector(':scope > h2,:scope > h3,:scope > [role=heading]');
        const labelled = document.getElementById(root.getAttribute('aria-labelledby') || '');
        const title = (root.getAttribute('aria-label') || core.textOf(labelled || heading, 80)).trim();
        const titled = relatedLabel.test(title);
        if (!titled && !relatedName.test(names)) continue;
        let videos = 0;
        const anchors = root.getElementsByTagName('a');
        for (let index = 0; index < anchors.length && videos < 2; index++) {
            if (videoHref.test(anchors[index].getAttribute('href') || '')) videos++;
        }
        if (videos < (titled ? 1 : 2)) continue;
        let depth = 0;
        for (let node = root; node && node.nodeType === 1; node = node.parentElement) depth++;
        if (depth > bestDepth) { best = root; bestDepth = depth; }
    }
    return best;
};
const fields = ['title', 'posterUrl', 'description', 'durationSeconds'];
const mergeRecord = (left, right) => {
    for (const key of fields) {
        if (right[key] == null || right[key] === '') continue;
        if (left[key] == null || !left[key] ||
            (fieldRanks[right.fieldSources[key]] || 0) > (fieldRanks[left.fieldSources[key]] || 0)) {
            left[key] = right[key];
            left.fieldSources[key] = right.fieldSources[key];
        }
    }
    if (right.typeStrength > left.typeStrength) {
        left.itemType = right.itemType;
        left.typeStrength = right.typeStrength;
    } else if (right.typeStrength === left.typeStrength && right.itemType !== left.itemType) {
        left.itemType = 'UNKNOWN';
    }
    if (left.kind === 'UNKNOWN' && right.kind !== 'UNKNOWN') left.kind = right.kind;
    if (!left.locator) left.locator = right.locator;
    if (right.tags.length) left.tags = [...new Set(left.tags.concat(right.tags))].slice(0, 30);
    if (right.categories.length) left.categories = [...new Set(left.categories.concat(right.categories))].slice(0, 30);
    return left;
};

function* records(state, root, scope) {
    if (!root) return;
    yield* core.structuralItems(root);
    // A related shelf is read from visible cards only: hidden panels and page metadata never describe it.
    if (scope === 'related') return;
    yield* core.microdataItems(root);
    const metadata = scope === 'listing' ? document : root;
    for (const value of core.jsonRecords(metadata, state.errors)) {
        yield value && value !== core.ASYNC ? core.jsonVideoItem(value) : value;
    }
    if (scope === 'listing') yield core.pageFallbackItem();
}

const newState = scope => {
    const state = {url: location.href, body: document.body, scope, errors: [], pending: null,
        key: core.canonical(location.href), cursor: null, progress: 0, documentType: core.documentType()};
    const root = scope === 'related' ? (relatedRoot() || document.body) : document.body;
    state.records = records(state, root, scope);
    return state;
};
const utf8Bytes = text => {
    let bytes = text.length;
    for (let i = 0; i < text.length; i++) {
        const unit = text.charCodeAt(i);
        if (unit < 0x80) continue;
        if (unit < 0x800) bytes++;
        else if (unit >= 0xd800 && unit <= 0xdbff) { bytes += 2; i++; }
        else bytes += 2;
    }
    return bytes;
};
const validItem = (item, state) => {
    if (!item || !item.pageUrl || item.pageUrl === state.key) return false;
    const url = new URL(item.pageUrl);
    return !url.username && !url.password && core.sameHost(url.hostname) &&
        !core.AD_PATH.test(url.pathname) && !item.evidence.adLike;
};
let active;
let sequence = 0;
const prefix = Math.random().toString(36).slice(2);
const reset = () => {
    if (active) active.records.return();
    active = null;
    core.endCache();
};
const portion = (state, limit) => {
    const items = new Map();
    const deadline = core.clock() + 180;
    let visited = 0;
    let bytes = utf8Bytes(state.url) + 4096; // envelope, error and cursor fields
    let done = false;
    let waiting = false;
    do {
        const pending = state.pending;
        const next = pending ? {value: pending} : state.records.next();
        state.pending = null;
        if (next.done) { done = true; break; }
        if (next.value === core.ASYNC) { waiting = true; break; }
        if (!pending) state.progress++;
        if (!validItem(next.value, state)) continue;
        visited++;
        const candidate = next.value;
        const size = utf8Bytes(JSON.stringify(candidate)) + 1;
        if (size > MAX_BYTES - 4096) { state.errors.push('Слишком большая карточка сайта'); continue; }
        if (bytes + size > MAX_BYTES) { state.pending = candidate; break; }
        const previous = items.get(candidate.pageUrl);
        if (previous) mergeRecord(previous, candidate);
        else items.set(candidate.pageUrl, candidate);
        bytes += size;
    } while (visited < limit && core.clock() < deadline);
    return {items: [...items.values()], done, waiting};
};
const scan = (input = {}) => {
    const scope = input.scope === 'related' ? 'related' : 'listing';
    const rawLimit = Number(input.limit);
    const limit = rawLimit > 0 ? Math.max(1, Math.min(MAX_ITEMS, Math.floor(rawLimit))) : MAX_ITEMS;
    const unavailable = core.accessBarrier();
    if (unavailable) {
        reset();
        return {url: location.href, items: [], nextCursor: null, unavailable, errors: []};
    }
    if (!input.cursor) { reset(); active = newState(scope); core.beginCache(); }
    if (!active || active.cursor !== (input.cursor || null) || active.scope !== scope ||
        active.url !== location.href || active.body !== document.body) {
        reset();
        return {url: location.href, items: [], nextCursor: null, errors: ['Документ изменился']};
    }
    const chunk = portion(active, limit);
    const nextCursor = chunk.done ? null : `${prefix}-${++sequence}`;
    const result = {url: active.url, items: chunk.items, nextCursor, waiting: chunk.waiting, progress: active.progress,
        documentType: active.documentType, errors: active.errors.splice(0, 10)};
    active.cursor = nextCursor;
    if (chunk.done) reset();
    return result;
};
api.scan = scan;
// One page read for a slow TV WebView: several portions in one JS call, so a round trip carries many cards.
api.scanBatch = (input = {}) => {
    const started = core.clock();
    let cursor = input.cursor || null, items = [], errors = [], docType = 'UNKNOWN', url = location.href;
    let progress = 0, batches = 0, result = null, waiting = false;
    do {
        result = scan({cursor, limit: input.limit || MAX_ITEMS, scope: input.scope});
        batches++;
        if (result.unavailable) return result;
        if (result.url) url = result.url;
        for (let index = 0; index < result.items.length; index++) items.push(result.items[index]);
        for (let index = 0; index < result.errors.length; index++) errors.push(result.errors[index]);
        if (result.documentType) docType = result.documentType;
        progress = result.progress || progress;
        waiting = !!result.waiting;
        cursor = result.nextCursor;
    } while (cursor != null && !waiting && batches < 4 && core.clock() - started < 700 &&
        errors.indexOf('Документ изменился') < 0);
    return {url: url, items: items, nextCursor: cursor, waiting: waiting, progress: progress,
        documentType: docType, errors: errors.slice(0, 10), unavailable: result ? result.unavailable || null : null};
};
api.resetScan = reset;
Object.assign(core, {relatedRoot, relatedTab, mergeRecord});
}
