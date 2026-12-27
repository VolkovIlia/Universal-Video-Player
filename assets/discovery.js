{
const LIMITS = {maxElements: 5000, maxDepth: 32, maxGroups: 200, budgetMs: 500, maxText: 300};
const AD_PATH = /(^|\/)(ad|ads|advert|adverts|banner|banners|promo|promos|sponsor|sponsored|partner|partners|out|click|redirect)(\/|$)/i;
const NAV_PATH = /(^|\/)(article|articles|news|posts?|about|contact|privacy|terms|login|signin|sign-in|register|account|help|faq|search|searches|keywords?|legal|dmca|2257|cookie|cookies|consent|disclaimer|impressum|support|billing|report|advertis\w*|content-removal|vip|premium|upload)(\/|$)/i;
const SEARCH_PATH = /(?:^|\/)(?:search|searches|find)(?:\/|$)/i;
const SEARCH_QUERY = /[?&](?:search|q|query|keywords?|s|k|find)=/i;
const searchUrl = (url) => {
    if (!url) return false;
    if (runCache) {
        const known = runCache.search.get(url);
        if (known !== undefined) return known;
    }
    const result = SEARCH_PATH.test(url.pathname) || SEARCH_QUERY.test(url.search);
    if (runCache) runCache.search.set(url, result);
    return result;
};
const VIDEO_PATH = /(^|\/)(watch|w|video|videos|videok|play|player|movie|movies|film|films|serial|serials|series|episode|episodes|ep|media|vod|post|releases?|titles?)(\/|$)/i;
const PAGE_LINK = /(^|\/)page\/?\d+(\/|$)|[?&]page=/i;
const PROFILE_PATH = /(?:^|\/)(?:models?|pornstars?|channels?|studios?|creators?|authors?|users?|u|blogs?|profiles?|members?|performers?|actors?|actresses?)(?:\/|$)/i;
const POST_ID_PATH = /^\/post\/[0-9a-f]{8,}\/?$/i;
const SOCIAL_HOST = /(^|\.)(facebook\.com|fb\.com|twitter\.com|x\.com|instagram\.com|t\.me|telegram\.me|telegram\.org|tiktok\.com|vk\.com|vk\.ru|wa\.me|whatsapp\.com|pinterest\.com|linkedin\.com|reddit\.com|threads\.net|threads\.com|youtube\.com|youtu\.be|discord\.gg|discord\.com|patreon\.com|snapchat\.com)$/i;
const NAV_TEXT = /^(?:about|contact|privacy|terms|login|sign in|register|help|faq|о проекте|контакты|вход|регистрация|back(?:\s+to)?\s+home(?:\s+page)?|go\s+back|return(?:\s+to)?\s+home(?:\s+page)?|home\s+page|назад|главная|на\s+главную|вернуться(?:\s+на\s+главную)?|cookie\s+(?:notice|policy|settings)|notice\s+to\s+users|dmca|legal\s+notice|imprint|impressum|privacy\s+policy|terms\s+of\s+(?:service|use)|18\s*u\.?s\.?c\.?\s*2257|content\s+removal|report(?:\s+\w+)?|support|advertise|vip|log\s+in|sign\s+up|log\s+out|create\s+account|parental\s+controls?)$/i;
const ACTION_TEXT = /^(?:show|see|view|load|watch)\s+(?:all|more)\b|^(?:показать|загрузить|смотреть)\s+все\b|^(?:alle|mehr)\s+(?:anzeigen|laden|sehen)\b|^\d{1,3}\s*[\/:]\s*\d{1,3}$|^\d+\.\d+$|[?&](?:do|action|cmd)=(?:login|logout|register|signin|signup|recover|password)(?:[=&]|$)/i;
const TITLE_PLACEHOLDER = /^(?:thum?b(?:nail)?|image|photo|poster|preview|video|watch|play|new|hot|hd|4k|full|смотреть|превью|фото)$/i;
const SKIP_TAGS = {SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEMPLATE: 1, HEAD: 1, META: 1, LINK: 1};
const clock = () => { try { return performance.now(); } catch (e) { return Date.now(); } };
// One scan reads the same nodes and containers many times: remember what is visible and where links point.
let runCache = null;
const beginCache = () => {
    runCache = {displayed: new WeakMap(), linkable: new WeakMap(), links: new WeakMap(),
        secondary: new WeakMap(), signature: new WeakMap(), chrome: new WeakMap(), footer: new WeakMap(),
        menu: new WeakMap(), scope: new WeakMap(), names: new WeakMap(), selfChrome: new WeakMap(),
        search: new WeakMap(), video: new WeakMap(), hosts: {}, grids: new WeakMap()};
    if (window.UVDiscoveryCore) window.UVDiscoveryCore.classifyCache = new WeakMap();
};
const endCache = () => {
    runCache = null;
    if (window.UVDiscoveryCore) window.UVDiscoveryCore.classifyCache = null;
};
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
const normalizeUrl = (url) => {
    if (!url || (url.protocol !== 'http:' && url.protocol !== 'https:')) return null;
    url.hash = '';
    const text = url.href;
    return text.length > 1 && text.endsWith('/') && url.pathname !== '/' ? text.slice(0, -1) : text;
};
const canonical = (value) => {
    if (typeof value !== 'string' || !value || value.length > 8192) return null;
    try { return normalizeUrl(new URL(value, document.baseURI)); } catch (e) { return null; }
};
const videoLike = (url) => {
    if (!url) return false;
    if (runCache) {
        const known = runCache.video.get(url);
        if (known !== undefined) return known;
    }
    const result = !searchUrl(url) && (VIDEO_PATH.test(url.pathname) || POST_ID_PATH.test(url.pathname) ||
        /\.(m3u8|mp4|webm|mpd)$/i.test(url.pathname) || /[?&](v|video|watch|viewkey)=/i.test(url.search));
    if (runCache) runCache.video.set(url, result);
    return result;
};
const textOf = (element, max) => {
    if (!element) return '';
    let raw = element.getAttribute && (element.getAttribute('aria-label') || element.getAttribute('title')) || '';
    if (!raw) raw = element.textContent || '';
    if (typeof raw !== 'string') raw = String(raw);
    // Long card text costs a regex sweep over thousands of characters: only its beginning names it.
    if (raw.length > max * 8) raw = raw.slice(0, max * 8);
    const text = raw.replace(/\s+/g, ' ').trim();
    return text.length > max ? text.slice(0, max) : text;
};
const closest = (element, selector) => {
    if (!element || !element.closest) return null;
    try { return element.closest(selector); } catch (e) { return null; }
};
// Site chrome (menus, headers, search drawers, cookie bars, footers, legal rows) is never a content card.
const chromeName = (element) => {
    if (runCache) {
        const known = runCache.names.get(element);
        if (known !== undefined) return known;
    }
    const value = ((typeof element.className === 'string' ? element.className : '') + ' ' + (element.id || ''))
        .replace(/([a-z0-9])([A-Z])/g, '$1 $2').replace(/_+/g, ' ').toLowerCase();
    if (runCache) runCache.names.set(element, value);
    return value;
};
// Search result grids often carry "search results" in their class: that is content, not chrome.
const CHROME_WORDS = /\b(?:cookie|consent|gdpr|breadcrumbs?|pagination|pager|sidebar|masthead|sub ?menu|dropdown menu|main ?menu|top ?menu|top ?panel|top ?bar|navbar|nav bar|navigation|site (?:header|footer|menu|nav)|page (?:header|footer)|global (?:header|footer)|top header|header menu|footer|legal|menu|nav|search form|search bar|search box|search wrapper|search section|search drawer|search panel|search modal|search overlay|search suggestions?|recent searches?|trending searches?)\b/;
// "hasActionMenu" is a card's own kebab button, not a navigation menu.
const chromeNameMatch = (name) => {
    const scrubbed = name.replace(/\b(?:has|with)\s+action\s+menu\b/g, '').replace(/^\s*(?:has|with)\b/, '');
    return (CHROME_WORDS.test(scrubbed) && !/^\s*(?:has|with)\b/.test(scrubbed)) || /^\s*header\b/.test(scrubbed);
};
const menuName = (name) => /\b(?:menu|nav|navigation|navbar|nav bar|top panel|top menu|main menu|header menu|site header|top header)\b/.test(name) &&
    !/\b(?:has|with)\s+action\s+menu\b/.test(name) && !/^\s*(?:has|with)\b/.test(name);
// A card's own header/footer/tags are content, not site chrome.
const cardScope = (element) => {
    if (runCache) {
        const known = runCache.scope.get(element);
        if (known !== undefined) return known;
    }
    const scope = closest(element, 'article,[itemscope][itemtype*="VideoObject"],.video-card,.cardVideo,.videoblock,.video,[data-video-id],[data-video-vkey]');
    if (runCache) runCache.scope.set(element, scope);
    return scope;
};
// Whether the node itself is site chrome (not its ancestors).
const selfChrome = (node) => {
    if (runCache) {
        const known = runCache.selfChrome.get(node);
        if (known !== undefined) return known;
    }
    const role = (node.getAttribute('role') || '').toLowerCase();
    const value = role === 'banner' || role === 'navigation' || role === 'contentinfo' || role === 'search' || role === 'menubar' ||
        chromeNameMatch(chromeName(node));
    if (runCache) runCache.selfChrome.set(node, value);
    return value;
};
const chrome = (element) => {
    if (!element || element.nodeType !== 1) return false;
    if (runCache) {
        const known = runCache.chrome.get(element);
        if (known !== undefined) return known;
    }
    const result = (() => {
        if (/^(BODY|HTML|MAIN)$/.test(element.tagName)) return false;
        const scope = cardScope(element);
        if (/^(HEADER|NAV|FOOTER)$/.test(element.tagName)) return !(scope && scope !== element && scope.contains(element));
        for (let node = element, hop = 0; node && node.nodeType === 1 && hop < 12; node = node.parentElement, hop++) {
            if (scope ? node === scope : /^(BODY|HTML|MAIN)$/.test(node.tagName)) break;
            if (/^(BODY|HTML|MAIN)$/.test(node.tagName)) break;
            if (!scope && /^(HEADER|NAV|FOOTER)$/.test(node.tagName)) return true;
            if (selfChrome(node)) return true;
        }
        return false;
    })();
    if (runCache) runCache.chrome.set(element, result);
    return result;
};
// Footer, legal and cookie rows: never chips, cards or tags.
const siteFooter = (element) => {
    if (!element || element.nodeType !== 1) return false;
    if (runCache) {
        const known = runCache.footer.get(element);
        if (known !== undefined) return known;
    }
    let result = false;
    const scope = cardScope(element);
    for (let node = element, hop = 0; node && node.nodeType === 1 && hop < 12; node = node.parentElement, hop++) {
        if (scope ? node === scope : /^(BODY|HTML|MAIN)$/.test(node.tagName)) break;
        if (/^(BODY|HTML|MAIN)$/.test(node.tagName)) break;
        if ((!scope && node.tagName === 'FOOTER') || (node.getAttribute('role') || '').toLowerCase() === 'contentinfo') { result = true; break; }
        if (/\b(?:footer|legal|cookie|consent|gdpr|sidebar)\b/.test(chromeName(node))) { result = true; break; }
    }
    if (runCache) runCache.footer.set(element, result);
    return result;
};
// A header or menu row: links there are categories, not cards.
const chromeMenu = (element) => {
    if (!element || element.nodeType !== 1 || siteFooter(element)) return false;
    if (runCache) {
        const known = runCache.menu.get(element);
        if (known !== undefined) return known;
    }
    let result = false;
    const scope = cardScope(element);
    for (let node = element, hop = 0; node && node.nodeType === 1 && hop < 12; node = node.parentElement, hop++) {
        if (scope ? node === scope : /^(BODY|HTML|MAIN)$/.test(node.tagName)) break;
        if (/^(BODY|HTML|MAIN)$/.test(node.tagName)) break;
        if (!scope && /^(HEADER|NAV)$/.test(node.tagName)) { result = true; break; }
        const role = (node.getAttribute('role') || '').toLowerCase();
        if (role === 'banner' || role === 'navigation' || role === 'menubar') { result = true; break; }
        const name = chromeName(node);
        if (menuName(name) || /^\s*header\b/.test(name)) { result = true; break; }
    }
    if (runCache) runCache.menu.set(element, result);
    return result;
};
// Labels that carry counters ("Anal55306 videos", "1 Shaiden Rogue", "17813 Русское") are reduced to the name.
const cleanLabel = (raw) => {
    let label = String(raw || '').trim().replace(/^#+/, '').trim();
    if (!label) return '';
    const counted = label.replace(/^(.*?[^\d\s])\s*\d[\d.,]*\s*[KMB]?\s*(?:videos?|clips?|pics?|photos?|models?|channels?|posts?|views?|pictures?|видео|роликов?|моделей|фото|каналов|видеороликов)\b.*$/i, '$1');
    if (counted !== label) label = counted.trim();
    const ranked = label.replace(/^\d[\d.,]*[KMB]?\s+(?=\S)/i, '');
    if (ranked !== label && ranked.length >= 2) label = ranked.trim();
    const unnumbered = label.replace(/^(.+?[^\d\s])\s*\d[\d.,]*\s*[KMB]?\s*$/i, '$1');
    if (unnumbered !== label && unnumbered.length >= 2) label = unnumbered.trim();
    return /\D/.test(label) ? label : '';
};
const displayed = (element) => {
    if (!element || element.nodeType !== 1) return false;
    if (runCache) {
        const known = runCache.displayed.get(element);
        if (known !== undefined) return known;
    }
    const result = (() => {
        let node = element;
        for (let hop = 0; node && node.nodeType === 1 && hop < 6; hop++) {
            if (node.hidden || (node.getAttribute && (node.getAttribute('hidden') !== null ||
                node.getAttribute('aria-hidden') === 'true'))) return false;
            node = node.parentElement;
        }
        let style = null;
        try { style = window.getComputedStyle(element); } catch (e) { style = null; }
        return !!element.getClientRects().length &&
            !(style && (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0'));
    })();
    if (runCache) runCache.displayed.set(element, result);
    return result;
};
const srcsetUrl = (value) => {
    const parts = String(value).split(',');
    if (!parts.some((part) => /^\s*\S+\s+\d+(?:\.\d+)?[wx]\s*$/i.test(part))) return String(value).trim();
    let best = null;
    let score = -1;
    parts.forEach((part) => {
        const fields = part.trim().split(/\s+/);
        const descriptor = fields[1] || '';
        let next = 1;
        if (/^\d+(?:\.\d+)?w$/i.test(descriptor)) next = parseFloat(descriptor);
        else if (/^\d+(?:\.\d+)?x$/i.test(descriptor)) next = parseFloat(descriptor) * 1000;
        if (fields[0] && next > score) { best = fields[0]; score = next; }
    });
    return best;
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
    return resolve(srcsetUrl(trimmed));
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
    if (runCache) {
        const known = runCache.signature.get(element);
        if (known !== undefined) return known;
    }
    const value = buildSignature(element);
    if (runCache) runCache.signature.set(element, value);
    return value;
};
const buildSignature = (element) => {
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
const elementSelector = element => {
    const parts = [];
    for (let node = element; node && node !== document.documentElement; node = node.parentElement) {
        if (node.id) { parts.unshift('#' + CSS.escape(node.id)); break; }
        let count = 1;
        for (let prev = node.previousElementSibling; prev; prev = prev.previousElementSibling) {
            if (prev.localName === node.localName) count++;
        }
        parts.unshift(`${CSS.escape(node.localName)}:nth-of-type(${count})`);
    }
    return parts.join(' > ');
};
const locator = (element, pageUrl) => {
    const candidates = [];
    if (element.id) candidates.push({id: element.id});
    if (pageUrl) candidates.push({href: pageUrl});
    else if (!element.id) candidates.push({selector: elementSelector(element)});
    return candidates.length ? {candidates} : null;
};
const sameHost = (hostname) => {
    const raw = String(hostname || '').toLowerCase();
    if (runCache) {
        const known = runCache.hosts[raw];
        if (known !== undefined) return known;
    }
    const left = raw.indexOf('www.') === 0 ? raw.slice(4) : raw;
    const right = location.hostname.indexOf('www.') === 0 ? location.hostname.slice(4) : String(location.hostname || '').toLowerCase();
    let result = false;
    if (left && right) {
        if (left === right) result = true;
        else if (left.indexOf('.') >= 0 && right.indexOf('.') >= 0) {
            result = left.endsWith('.' + right) || right.endsWith('.' + left);
        }
    }
    if (runCache) runCache.hosts[raw] = result;
    return result;
};
const linkable = (anchor) => {
    if (runCache) {
        const known = runCache.linkable.get(anchor);
        if (known !== undefined) return known;
    }
    let result = null;
    const href = anchor.getAttribute('href') || '';
    if (href && href.charAt(0) !== '#') {
        try {
            const parsed = new URL(anchor.href);
            const url = normalizeUrl(parsed);
            if (url && sameHost(parsed.hostname)) result = {url, parsed};
        } catch (e) { result = null; }
    }
    if (runCache) runCache.linkable.set(anchor, result);
    return result;
};
const parentLinks = (parent) => {
    if (runCache) {
        const known = runCache.links.get(parent);
        if (known) return known;
    }
    const links = parent.getElementsByTagName('a');
    if (runCache) runCache.links.set(parent, links);
    return links;
};
// A grid is a parent whose direct children repeat one structure and point at different pages.
// Siblings must also be alike in size: a card's own author line and tag list point at different
// pages too, and they do not make the card a grid of cards.
const compatibleSiblings = (members, factor) => {
    for (let i = 0; i < members.length; i++) {
        for (let j = i + 1; j < members.length; j++) {
            const a = members[i], b = members[j];
            const linksHigh = Math.max(a.links, b.links), linksLow = Math.max(1, Math.min(a.links, b.links));
            const nodesHigh = Math.max(a.nodes, b.nodes), nodesLow = Math.max(1, Math.min(a.nodes, b.nodes));
            if (linksHigh <= linksLow * factor && nodesHigh <= nodesLow * factor) return true;
        }
    }
    return false;
};
const contentLike = (child) => child.tagName === 'ARTICLE' || child.tagName === 'LI' ||
    !!child.querySelector('img,picture,video,h1,h2,h3,h4,h5,h6,[class*="title" i],[class*="card" i],' +
        '[itemtype*="VideoObject"],[itemprop="item"]');
const repeatedSiblings = (parent) => {
    const families = {};
    const children = parent.children;
    for (let index = 0; index < children.length && index < 80; index++) {
        const child = children[index];
        if (child.tagName === 'SCRIPT' || child.tagName === 'STYLE') continue;
        let links = null;
        try { links = child.matches('a[href]') ? [child] : child.querySelectorAll('a[href]'); }
        catch (e) { links = null; }
        if (!links || !links.length) continue;
        const urls = {};
        for (let link = 0; link < links.length && link < 12; link++) {
            const found = linkable(links[link]);
            if (found) urls[found.url] = true;
        }
        const keys = Object.keys(urls);
        if (!keys.length) continue;
        const family = signature(child) || child.tagName;
        if (!families[family]) families[family] = {pages: {}, members: []};
        families[family].pages[keys[0]] = true;
        families[family].members.push({links: links.length, nodes: child.getElementsByTagName('*').length,
            content: contentLike(child)});
        keys.forEach((url) => { families[family].pages[url] = true; });
    }
    return Object.keys(families).some((family) => {
        const group = families[family];
        if (group.members.length < 2 || Object.keys(group.pages).length < 2) return false;
        // A card's own author line and tag list are not a grid: small groups need content-like members.
        const content = group.members.filter((member) => member.content);
        if (content.length >= 2) return compatibleSiblings(content, 4);
        return group.members.length >= 5 && compatibleSiblings(group.members, 4);
    });
};
// A card is the largest ancestor that still points at this page and is not a repeated grid.
const container = (anchor, grids) => {
    const url = canonical(anchor.href);
    if (!url) return anchor;
    let best = anchor;
    let node = anchor;
    for (let hop = 0; hop < 5 && node.parentElement; hop++) {
        const parent = node.parentElement;
        const tag = parent.tagName;
        if (tag === 'BODY' || tag === 'MAIN' || tag === 'HTML' || tag === 'NAV' ||
            tag === 'HEADER' || tag === 'FOOTER' || tag === 'ASIDE' || isGrid(parent, grids) ||
            parent.querySelectorAll('h1,h2,h3,h4').length > 1) break;
        const links = parentLinks(parent);
        let same = 0;
        let otherVideo = 0;
        for (let index = 0; index < links.length; index++) {
            const found = linkable(links[index]);
            if (!found) continue;
            if (found.url === url) same++;
            else if (videoLike(found.parsed)) otherVideo++;
        }
        if (same === 0 || otherVideo > 0) break;
        best = parent;
        node = parent;
    }
    return best;
};
const visibleTitle = (value) => {
    let title = String(value || '')
        .replace(/^\d{1,2}:\d{2}(?::\d{2})?\s+/, '')
        .replace(/^(?:watch|play)\s+(?:video|movie)\s*[:\-–—]?\s+/i, '')
        .replace(/\${2,}\s*/g, '')
        .replace(/\s+#\s*$/g, '')
        .replace(/\s*(?:https?:\/\/|www\.|ouo\.io\/|t\.me\/)\S.*$/i, '')
        .replace(/\s*(?:Want more\?|FULL HD|WATCH IN HD|More scenes|FOLLOW ME ON|Copy link).*$/i, '')
        .replace(/,\s*(?:страница релиза|страница|page|details|link)\s*$/i, '')
        .replace(/\s+\d[\d.,]*\s*views?\b.*$/i, '')
        .replace(/\s+\d+\s+(?:hours?|days?|minutes?|weeks?|months?|years?|órája|napja|perce|hete|hónapja|éve)\b.*$/i, '')
        .replace(/\s+/g, ' ').trim();
    // A title with hashtags ends where the first tag begins ("... (2026) #Hardcore#Artporn...").
    if ((title.match(/#[^\s#]+/g) || []).length >= 2) {
        const hash = /\s#[^\s#]{2,}/.exec(title);
        if (hash && hash.index >= 3) title = title.slice(0, hash.index).trim();
    }
    return title.replace(/^[\s•·\-–—]+|[\s•·\-–—]+$/g, '').replace(/\s+/g, ' ').trim();
};
const usableTitle = (value, max) => {
    let title = visibleTitle(value);
    if ((title.match(/#[^\s#]+/g) || []).length >= 2) {
        const head = title.split(/\s+#[^\s#]+/)[0].trim();
        if (head.length >= 3) title = head;
    }
    if (title.length < 3 || title.length > max || TITLE_PLACEHOLDER.test(title) ||
        /^[{\[(]?\s*(?:new|hot|hd|4k|full|top|best)\s*[}\])]?$/i.test(title) ||
        /^[a-z]\d+\s*->\s*[a-z]\d+$/i.test(title) || /^>?external link!?$/i.test(title) ||
        /^(?:bitrate|height|width|quality|duration|size|resolution)\b\s*[:=]/i.test(title) ||
        /\b(?:height|width|bitrate)\s*:/i.test(title) ||
        /^\d{1,2}:\d{2}(:\d{2})?$/.test(title) || /^\d+\s+(?:seconds?|minutes?|hours?|days?|weeks?|months?|years?)\s+ago\b/i.test(title) ||
        /^[\s$€£¥#*·•.,!?…—–-]+$/.test(title) ||
        /https?:\/\/|www\.|→/i.test(title) ||
        /^#[^\s#]+(?:\s+#[^\s#]+)*$/.test(title) ||
        /watch later|not interested|undo|add to|смотреть позже|буду смотреть|поделиться/i.test(title)) return null;
    return title;
};
const bestTitle = (elements) => {
    let best = null;
    for (let index = 0; index < elements.length && index < 8; index++) {
        const value = usableTitle(textOf(elements[index], LIMITS.maxText), 200);
        if (value && (!best || value.length > best.length)) best = value;
    }
    return best;
};
const regionTitle = (card) => {
    const named = bestTitle(card.querySelectorAll('[itemprop=name]'));
    if (named) return named;
    const regions = card.querySelectorAll('[class*="title" i]');
    for (let index = 0; index < regions.length && index < 6; index++) {
        const linked = bestTitle(regions[index].querySelectorAll('a[href]'));
        if (linked) return linked;
        const inline = Array.prototype.filter.call(regions[index].childNodes, (node) =>
            node.nodeType === 3 || (node.nodeType === 1 &&
                !node.querySelector('ul,div,section,table')));
        const direct = usableTitle(inline.map((node) => node.nodeType === 3 ?
            node.nodeValue : textOf(node, LIMITS.maxText)).join(' '), 200);
        if (direct) return direct;
    }
    return bestTitle(card.querySelectorAll('b,strong'));
};
const headingTitle = (heading) => {
    const named = heading.querySelector('[class*="title" i],[itemprop=name],a[title],img[alt]');
    if (named) {
        const declared = usableTitle(named.getAttribute('title') || named.getAttribute('alt') || '', 300);
        if (declared) return declared;
        const inline = Array.prototype.filter.call(named.childNodes, (node) =>
            node.nodeType === 3 || (node.nodeType === 1 && !node.querySelector('ul,div,section,table,button')));
        const direct = usableTitle(inline.map((node) => node.nodeType === 3 ?
            node.nodeValue : textOf(node, LIMITS.maxText)).join(' '), 300);
        if (direct) return direct;
    }
    return usableTitle(textOf(heading, LIMITS.maxText), 300);
};
const titleFor = (card, anchor) => {
    const headings = card.querySelectorAll('h1,h2,h3,h4,h5,h6,[role=heading]');
    for (let index = 0; index < headings.length && index < 3; index++) {
        const heading = headingTitle(headings[index]);
        if (heading) return {title: heading, source: 'STRUCTURAL'};
    }
    // A declared title (title/aria-label) on a link to the card's own page names the card;
    // other tooltips and comma-list aria labels ("A,B,C video") are weaker.
    const pageHref = canonical(anchor.href);
    const declared = card.querySelectorAll('[title],[aria-label]');
    let ownDeclared = null, otherDeclared = null;
    for (let index = 0; index < declared.length && index < 24; index++) {
        const element = declared[index];
        if (element === anchor || element.hidden || element.getAttribute('aria-hidden') === 'true') continue;
        for (const attribute of ['title', 'aria-label']) {
            const value = usableTitle(element.getAttribute(attribute) || '', 300);
            if (!value) continue;
            const link = element.closest ? element.closest('a[href]') : null;
            if (link && link !== anchor && pageHref && canonical(link.href) === pageHref) {
                if (!ownDeclared || value.length > ownDeclared.length) ownDeclared = value;
            } else if (!otherDeclared || value.length > otherDeclared.length) otherDeclared = value;
        }
    }
    if (ownDeclared) return {title: ownDeclared, source: 'STRUCTURAL'};
    const aria = usableTitle(anchor.getAttribute('aria-label') || '', 300);
    if (aria) return {title: aria, source: 'ARIA'};
    const anchorTitle = usableTitle(anchor.getAttribute('title') || '', 300);
    if (anchorTitle) return {title: anchorTitle, source: 'STRUCTURAL'};
    if (otherDeclared) return {title: otherDeclared, source: 'STRUCTURAL'};
    const regional = regionTitle(card);
    if (regional) return {title: regional, source: 'STRUCTURAL'};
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
        const label = cleanLabel(raw);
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
// A card or one of its short wrappers marked as an advert: native ad slots are not results.
const AD_WORDS = /\b(?:ads?|adverts?|advertisement|advertising|sponsored|sponsored post|promoted|promo|partner|native ad|outbrain|taboola)\b/i;
const AD_FLAGS = ['data-ad', 'data-advertisement', 'data-ad-slot', 'data-ad-unit', 'data-promoted',
    'data-sponsored', 'data-is-ad', 'data-native-ad', 'data-ads'];
const AD_BADGE = /^(?:ad|ads|advert|advertisement|sponsored|promoted(?:\s+video)?|реклама|промо)$/i;
const adTokens = (node) => ((typeof node.className === 'string' ? node.className : '') + ' ' + (node.id || ''))
    .replace(/([a-z0-9])([A-Z])/g, '$1 $2').replace(/[_-]+/g, ' ').toLowerCase();
const adMarked = (element) => {
    if (!element || element.nodeType !== 1) return false;
    if (runCache) {
        const known = runCache.ads && runCache.ads.get(element);
        if (known !== undefined) return known;
    }
    let marked = false;
    for (let node = element, hop = 0; node && node.nodeType === 1 && hop < 6; node = node.parentElement, hop++) {
        if (/^(BODY|HTML|MAIN)$/.test(node.tagName)) break;
        if (AD_FLAGS.some(flag => node.hasAttribute && node.hasAttribute(flag))) { marked = true; break; }
        if (node.matches && node.matches('[rel~=sponsored i]')) { marked = true; break; }
        if (AD_WORDS.test(adTokens(node))) { marked = true; break; }
        if (/^(?:ad|ads|advert|advertisement|sponsored|promoted|реклама)$/i.test(
            ((node.getAttribute && (node.getAttribute('aria-label') || '')) + '').trim())) { marked = true; break; }
    }
    if (!marked && element.querySelectorAll) {
        const nodes = element.querySelectorAll('span,small,em,strong,b,label,div');
        for (let index = 0; index < nodes.length && index < 10; index++) {
            if (nodes[index].children.length > 2) continue;
            if (AD_BADGE.test(textOf(nodes[index], 30).trim())) { marked = true; break; }
        }
    }
    if (runCache) {
        if (!runCache.ads) runCache.ads = new WeakMap();
        runCache.ads.set(element, marked);
    }
    return marked;
};
const adLike = (url, card, anchor, extraText) => {
    if (!url || !sameHost(url.hostname) || AD_PATH.test(url.pathname)) return true;
    const rel = ((anchor && anchor.getAttribute('rel')) || '').toLowerCase();
    if (/(^|\s)sponsored(\s|$)/.test(rel)) return true;
    if (adMarked(card) || adMarked(anchor)) return true;
    const declared = ((anchor && (anchor.getAttribute('aria-label') || anchor.getAttribute('title'))) || '') + ' ' +
        ((card && (card.getAttribute('aria-label') || card.getAttribute('title'))) || '');
    if (/реклама|advertis|sponsored|promoted|рекламн|промобаннер/i.test(declared)) return true;
    return false;
};
const navigationLike = (url, card, label) => !!url && ((url.pathname === location.pathname &&
    url.search === location.search) || (NAV_PATH.test(url.pathname + url.search) && !POST_ID_PATH.test(url.pathname)) ||
    !!closest(card, 'nav,header,footer,[role=navigation]') || NAV_TEXT.test(textOf(card, 80)) ||
    NAV_TEXT.test(label || '') || ACTION_TEXT.test(label || textOf(card, 200)) || ACTION_TEXT.test(url.search));
const makeItem = (data) => Object.assign({pageUrl: null, title: '', posterUrl: null, description: null,
    durationSeconds: null, categories: [], tags: [], kind: 'UNKNOWN', itemType: 'UNKNOWN', typeStrength: 0,
    fieldSources: {}, locator: null}, data);
const isGrid = (parent, grids) => {
    if (!parent || parent.children.length < 2) return false;
    const cache = grids || (runCache && runCache.grids);
    if (!cache) return repeatedSiblings(parent);
    if (!cache.has(parent)) cache.set(parent, repeatedSiblings(parent));
    return cache.get(parent);
};
const structuralItem = member => {
    const url = new URL(member.pageUrl);
    const {card, anchor, type, credible, repeated} = member;
    const poster = window.UVDiscoveryCore.posterFor(member);
    const title = titleFor(card, anchor);
    if (title && type.kind === 'CATALOG') {
        const clean = cleanLabel(title.title);
        if (clean) title.title = clean;
    }
    const duration = secondsText(textOf(card, 1000));
    const description = descriptionFor(card);
    const sources = {};
    if (title) sources.title = title.source;
    if (poster) sources.posterUrl = poster.source;
    if (duration) sources.durationSeconds = 'TEXT';
    if (description) sources.description = 'STRUCTURAL';
    return makeItem({pageUrl: member.pageUrl, title: (title ? title.title : ''),
        posterUrl: (poster ? poster.url : null), description, durationSeconds: duration,
        tags: tagsFor(card), itemType: type.kind, typeStrength: type.strength,
        kind: kindFor([], title?.title || ''), fieldSources: sources,
        locator: locator(anchor, member.pageUrl),
        evidence: {cardCandidate: credible, repeatedInGroup: repeated, hasPoster: !!poster,
            hasTitle: !!title, hasLink: true, videoLikeUrl: videoLike(url),
            hasMediaMetadata: !!card.querySelector('video,source,[itemtype*="VideoObject"]'),
            hasDuration: duration !== null, adLike: adLike(url, card, anchor, title?.title),
            navigationLike: navigationLike(url, card, title?.title), actionLike: ACTION_TEXT.test(title?.title || ''),
            duplicate: false, invalidUrl: false, groupSize: repeated ? 2 : 1}});
};
const cardMember = (anchor, article, grids) => {
    // A generic article can contain a whole grid rather than describe one result.
    if (!window.UVDiscoveryCore.genericArticle(article)) return article;
    let child = anchor;
    for (let depth = 0; child !== article && depth < 6; depth++, child = child.parentElement) {
        if (isGrid(child.parentElement, grids)) return child;
    }
    return article;
};
const describeCandidate = (card, element, known, grids, seenCards) => {
    const api = window.UVDiscoveryCore;
    const anchor = api.primaryLink(card, element);
    const primary = anchor && linkable(anchor);
    if (!primary) return null;
    seenCards?.add(card);
    const type = api.classify(anchor, {card, url: primary.parsed});
    if (!type) return null;
    const repeated = isGrid(card.parentElement, grids);
    const credible = !!known || !!closest(anchor, 'h1,h2,h3,h4,h5,h6,[role=heading]') ||
        !!anchor.querySelector('img,picture,video');
    const plainControl = !!closest(anchor, 'form,[role=group]');
    // A plain repeated text list (models, uploaders, tags) is navigation, not cards of its own.
    if (!credible && type.strength < 2 && (!repeated || plainControl || type.kind === 'UNKNOWN')) return null;
    return {card, anchor, pageUrl: primary.url, credible, repeated, type};
};
const cardCandidate = (element, grids, seenCards) => {
    const api = window.UVDiscoveryCore;
    if (element.tagName !== 'A' || !element.hasAttribute('href')) return null;
    const linked = linkable(element);
    if (!linked) return null;
    if (api.chrome(element)) return null;
    // Model, channel and performer links inside a video card are catalogues of their own.
    const catalog = api.catalogHint && api.catalogHint(element, linked.parsed, textOf(element, 160));
    if (catalog) {
        if (!displayed(element)) return null;
        const secondary = secondaryOfVideoCard(element, linked.parsed, grids);
        const type = api.classify(element, {url: linked.parsed});
        if (!type || type.kind !== 'CATALOG') return null;
        let card = element;
        if (!cleanLabel(textOf(element, 160))) {
            const holder = closest(element, 'article,[data-catalog],.catalog-card,.model-card,.channel-card,.category-card');
            if (holder && holder !== element && !hasVideoAnchor(holder)) card = holder;
        }
        seenCards?.add(card);
        return {card: card, anchor: element, pageUrl: linked.url, credible: true, repeated: false,
            type, secondary, catalogLink: true};
    }
    // Cheap rejections first: side links inside a video card and site chrome never become cards.
    if (secondaryOfVideoCard(element, linked.parsed, grids)) return null;
    const known = api.explicitCard(element);
    const member = known && seenCards ? cardMember(element, known, grids) : null;
    if (member && seenCards.has(member)) return null;
    if (!api.permittedCardLink(element, api.classify(element, {url: linked.parsed}))) return null;
    const card = member || (known ? cardMember(element, known, grids) : container(element, grids));
    if ((!member && seenCards?.has(card)) || !displayed(card)) return null;
    if (api.chrome(card)) return null;
    return describeCandidate(card, element, known, grids, seenCards);
};
// Model, tag, uploader and emoji links inside a video card are not cards of their own.
const VIDEO_HREF = /(?:^|\/)(?:watch|w|video|videos|videok|play|player|movie|movies|film|films|serial|serials|series|episode|episodes|ep|media|vod|post|releases?|titles?)\/|\.(?:m3u8|mp4|webm|mpd)(?:[?#]|$)|[?&](?:viewkey|video_id|watch|v|video)=/i;
const hasVideoAnchor = (node) => {
    if (runCache) {
        const known = runCache.secondary.get(node);
        if (known !== undefined) return known;
    }
    let found = false;
    const links = node.getElementsByTagName('a');
    if (links.length <= 48) {
        for (let index = 0; index < links.length; index++) {
            const href = links[index].getAttribute('href');
            if (!href || href.length > 512 || href.charAt(0) === '#' || !VIDEO_HREF.test(href)) continue;
            const target = linkable(links[index]);
            if (target && videoLike(target.parsed)) { found = true; break; }
        }
    }
    if (runCache) runCache.secondary.set(node, found);
    return found;
};
const secondaryOfVideoCard = (element, target, grids) => {
    if (videoLike(target)) return false;
    for (let node = element.parentElement, hop = 0; node && node.nodeType === 1 && hop < 8; node = node.parentElement, hop++) {
        if (/^(MAIN|BODY|HTML)$/.test(node.tagName)) break;
        // A card in a repeated grid answers for itself; its neighbours in the grid do not.
        if (node.parentElement && isGrid(node.parentElement, grids)) return hasVideoAnchor(node);
        if (hasVideoAnchor(node)) return true;
    }
    return false;
};
function* structuralItems(root) {
    const seenCards = new WeakSet();
    const grids = runCache ? runCache.grids : new WeakMap();
    // Only links can be cards: visiting every element in a large page costs seconds on a TV.
    const links = root.getElementsByTagName('a');
    for (let index = 0; index < links.length; index++) {
        const candidate = cardCandidate(links[index], grids, seenCards);
        if (!candidate) continue;
        const item = structuralItem(candidate);
        if (item && item.title && !item.evidence.adLike && !item.evidence.actionLike) yield item;
    }
}
const core = window.UVDiscoveryCore = window.UVDiscoveryCore || {};
Object.assign(core, {LIMITS, AD_PATH, NAV_PATH, SEARCH_PATH, SEARCH_QUERY, PAGE_LINK, PROFILE_PATH, SOCIAL_HOST, NAV_TEXT, ACTION_TEXT,
    clock, beginCache, endCache, readOptions, resolve, canonical, sameHost, videoLike, searchUrl, textOf, titleFor, closest, displayed,
    imageUrl, walk, locator, makeItem, kindFor, secondsIso, adLike, adMarked, navigationLike, visibleTitle, usableTitle,
    chrome, siteFooter, chromeMenu, cleanLabel, isGrid, cardCandidate, structuralItem, structuralItems});
window.UVDiscovery = window.UVDiscovery || {};
}
