{
const core = window.UVDiscoveryCore;
const areaSelector = '[role=feed],[data-results],.search-results,.results,.feed,main,[role=main]';
const excluded = 'nav,header,footer,aside,form,dialog,[role=dialog],[role=navigation]';
const emptySelector = '[data-empty-results],.no-results,.empty-results,[role=status]';
const emptyLabel = /^(?:no (?:search )?(?:results|matches|videos)(?: found)?|nothing found|ничего не найдено|нет результатов)[.!\s]*$/i;
const area = () => document.querySelector(areaSelector) || document.body;
const empty = () => Array.from(document.querySelectorAll(emptySelector)).some(el =>
    core.displayed(el) && (el.hasAttribute('data-empty-results') || emptyLabel.test(core.textOf(el, 120))));
const candidateFor = (scope, anchor, grids) => {
    if (!scope.contains(anchor) || anchor.closest(excluded) || !core.displayed(anchor)) return null;
    const candidate = core.cardCandidate(anchor, grids);
    return candidate?.anchor === anchor && !candidate.secondary ? candidate : null;
};
function* anchors(node) {
    if (node.nodeType !== 1) return;
    if (node.matches('a[href]')) yield node;
    else yield* node.querySelectorAll('a[href]');
}
const removalsByParent = mutations => {
    let removals;
    for (const mutation of mutations) {
        if (mutation.type !== 'childList' || !mutation.removedNodes.length) continue;
        removals ??= new Map();
        const previous = removals.get(mutation.target);
        if (previous) previous.push(mutation.removedNodes);
        else removals.set(mutation.target, [mutation.removedNodes]);
    }
    return removals;
};
const removedKeys = removals => {
    const keys = new Set();
    for (const nodes of removals) {
        for (const node of nodes) {
            for (const link of anchors(node)) keys.add(core.canonical(link.getAttribute('href')));
        }
    }
    return keys;
};
const inspectAdded = (nodes, grids, previous, onChange) => {
    let removed;
    for (const node of nodes) {
        for (const anchor of anchors(node)) {
            const candidate = candidateFor(currentArea, anchor, grids);
            if (!candidate) continue;
            // Redrawing a title inside an existing card is not a new result.
            if (previous && !node.contains(candidate.card)) {
                removed ??= removedKeys(previous);
                if (removed.has(candidate.pageUrl)) continue;
            }
            onChange(candidate.pageUrl);
        }
    }
};
const mayShowEmpty = node => node.nodeType === 1 && (node.matches(emptySelector) || node.querySelector(emptySelector));
const touchesEmpty = (element, mutation) => !!element.closest(emptySelector) ||
    Array.prototype.some.call(mutation.addedNodes, mayShowEmpty);
const changedHref = (anchor, previous, grids) => {
    if (!anchor.matches('a[href]')) return null;
    const candidate = candidateFor(currentArea, anchor, grids);
    return candidate && candidate.pageUrl !== core.canonical(previous) ? candidate.pageUrl : null;
};
let observer;
let revision = 0;
let currentArea;
let emptyBefore;
let explicitEmpty;
let hash = 0;
const recordValue = value => {
    for (let index = 0; index < value.length; index++) hash = (Math.imul(hash, 31) + value.charCodeAt(index)) | 0;
};
const observe = mutations => {
    if (!currentArea?.isConnected) currentArea = area();
    const grids = new WeakMap();
    const removals = removalsByParent(mutations);
    let changed = false;
    const onChange = value => { changed = true; recordValue(value); };
    let checkEmpty = false;
    for (const mutation of mutations) {
        const el = mutation.target.nodeType === 1 ? mutation.target : mutation.target.parentElement;
        if (!el || el.closest(excluded)) continue;
        if (!checkEmpty) checkEmpty = touchesEmpty(el, mutation);
        if (mutation.type === 'childList') {
            inspectAdded(mutation.addedNodes, grids, removals?.get(mutation.target), onChange);
        } else if (mutation.attributeName === 'href') {
            const value = changedHref(el, mutation.oldValue, grids);
            if (value) onChange(value);
        }
    }
    if (checkEmpty) explicitEmpty = empty();
    if (changed || (explicitEmpty && !emptyBefore)) revision++;
};
const start = () => {
    if (observer) observer.disconnect();
    revision = 0;
    hash = 0;
    currentArea = area();
    emptyBefore = explicitEmpty = empty();
    observer = new MutationObserver(observe);
    observer.observe(document.body, {subtree: true, childList: true, characterData: true,
        attributes: true, attributeOldValue: true, attributeFilter: ['href']});
    return state();
};
const stop = () => { if (observer) observer.disconnect(); observer = null; };
const state = () => ({url: location.href, revision, empty: explicitEmpty && !emptyBefore, key: String(hash)});
window.UVInteraction = {start, stop, state, empty};
}
