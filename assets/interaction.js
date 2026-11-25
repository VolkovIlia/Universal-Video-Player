/*
 * UVInteraction — bounded catalog mutation tracking.
 *
 * Injected by BuiltInScripts before UVInteraction.state() is called. It installs at
 * most one MutationObserver per document and keeps the last debounced signature so
 * the native side can wait for a real catalog change instead of polling arbitrary
 * DOM or re-parsing the whole page. It never wraps fetch/XHR, never replaces DOM
 * APIs, never navigates and never retries an action: one dispatch, one wait.
 *
 * state() returns { url, signature, itemCount, revision }. revision only grows and
 * only when the debounced signature changed, so an unchanged revision is a stable
 * answer for "the catalog did not move".
 */
'use strict';

if (!window.UVInteraction || typeof window.UVInteraction.state !== 'function') {
  const MAX_NODES = 1500;
  const MAX_LINKS = 200;
  const MAX_HREF_CHARS = 120;
  const DEBOUNCE_MS = 250;
  const ATTRIBUTE_FILTER = ['src', 'href', 'data-src', 'data-srcset', 'hidden', 'aria-hidden'];

  /* Block-scoped, so the page's own globals are left untouched. */
  const UV = { signature: '', revision: 0, itemCount: 0, observer: null, timer: null };

  UV.root = function () {
    return document.body || document.documentElement;
  };

  UV.hrefOf = function (element) {
    if (!element.getAttribute) return '';
    const value = element.getAttribute('href') || '';
    return value.length > MAX_HREF_CHARS ? value.slice(0, MAX_HREF_CHARS) : value;
  };

  UV.measure = function (root) {
    const parts = [];
    let anchors = 0;
    let visited = 0;
    const stack = [root];
    while (stack.length > 0 && visited < MAX_NODES) {
      const node = stack.pop();
      visited += 1;
      parts.push(node.nodeName);
      if (node.nodeName === 'A') {
        anchors += 1;
        if (anchors <= MAX_LINKS) parts.push('|' + UV.hrefOf(node));
      }
      const children = node.children || [];
      for (let index = children.length - 1; index >= 0; index -= 1) {
        stack.push(children[index]);
      }
    }
    UV.itemCount = anchors;
    return parts.join(',');
  };

  UV.refresh = function () {
    UV.timer = null;
    const next = UV.measure(UV.root());
    if (next !== UV.signature) {
      UV.signature = next;
      UV.revision += 1;
    }
  };

  UV.schedule = function () {
    if (UV.timer !== null) return;
    UV.timer = setTimeout(UV.refresh, DEBOUNCE_MS);
  };

  UV.install = function () {
    if (UV.observer !== null) return;
    const root = UV.root();
    if (!root || typeof MutationObserver !== 'function') return;
    UV.signature = UV.measure(root);
    UV.observer = new MutationObserver(UV.schedule);
    UV.observer.observe(root, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ATTRIBUTE_FILTER
    });
  };

  UV.state = function () {
    try {
      UV.install();
      return {
        url: String(window.location.href),
        signature: UV.signature,
        itemCount: UV.itemCount,
        revision: UV.revision
      };
    } catch (error) {
      return { url: '', signature: '', itemCount: 0, revision: 0 };
    }
  };

  window.UVInteraction = { state: UV.state };
}
