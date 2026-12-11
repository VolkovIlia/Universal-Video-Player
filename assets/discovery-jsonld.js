{
const core = window.UVDiscoveryCore;
const ASYNC = Symbol('waiting for JSON-LD worker');
const inlineSize = 32768;

// Self-contained: the same traversal runs inline for small scripts and in a Worker for large ones.
function* walkJson(root) {
    const types = value => {
        const raw = value?.['@type'];
        return (Array.isArray(raw) ? raw : [raw]).filter(type => typeof type === 'string')
            .map(type => type.split(/[\/#]/).pop().toLowerCase());
    };
    const url = raw => {
        if (typeof raw === 'string') return raw.length <= 8192 ? raw : null;
        if (raw && Array.isArray(raw)) {
            for (const item of raw) { const found = url(item); if (found) return found; }
            return null;
        }
        const item = raw?.url || raw?.contentUrl || raw?.['@id'];
        return typeof item === 'string' && item.length <= 8192 ? item : null;
    };
    const strings = raw => (Array.isArray(raw) ? raw : [raw]).slice(0, 30)
        .filter(value => typeof value === 'string').map(value => value.slice(0, 300));
    const string = (raw, max) => typeof raw === 'string' ? raw.slice(0, max) : null;
    const candidate = node => {
        const kind = types(node);
        const media = node.embedUrl || /\.(?:mp4|webm|m3u8|mpd)(?:[?#]|$)/i.test(node.contentUrl || '');
        if (!kind.some(type => type === 'videoobject' || type === 'movie' || type === 'tvepisode') &&
            !(media && kind.every(type => type === 'listitem'))) return null;
        return {url: url(node.url || node['@id'] || node.mainEntityOfPage),
            title: string(node.name || node.headline, 300), poster: url(node.thumbnailUrl || node.image),
            description: string(node.description, 400), duration: string(node.duration, 80),
            type: kind[0] || '', tags: strings(typeof node.keywords === 'string' ? node.keywords.split(',', 30) : node.keywords),
            genres: strings(node.genre)};
    };
    const stack = [[ [root], 0 ]];
    while (stack.length) {
        const frame = stack[stack.length - 1];
        if (frame[1] >= frame[0].length) { stack.pop(); continue; }
        const node = frame[0][frame[1]++];
        if (Array.isArray(node)) { stack.push([node, 0]); yield null; continue; }
        if (!node || typeof node !== 'object') { yield null; continue; }
        const kind = types(node);
        const nested = [node['@graph']];
        if (kind.includes('listitem')) nested.push(node.item);
        if (kind.includes('itemlist')) nested.push(node.itemListElement);
        if (kind.includes('collectionpage')) nested.push(node.hasPart, node.mainEntity);
        if (nested.some(Boolean)) stack.push([nested, 0]);
        yield candidate(node);
    }
}

function runWorker() {
    let records;
    onmessage = ({data}) => {
        try {
            if (data.raw != null) records = walkJson(JSON.parse(data.raw));
            const nodes = [];
            const end = performance.now() + 16;
            do {
                const next = records.next();
                if (next.done) { postMessage({nodes, done: true}); return; }
                if (next.value) nodes.push(next.value);
            } while (nodes.length < 16 && performance.now() < end);
            postMessage({nodes, done: false});
        } catch (error) {
            postMessage({nodes: [], done: true, error: 'Не удалось прочитать JSON-LD'});
        }
    };
}

function* workerRecords(raw, errors) {
    let worker;
    let reply;
    const code = `${walkJson.toString()}\n(${runWorker.toString()})();`;
    const path = URL.createObjectURL(new Blob([code], {type: 'text/javascript'}));
    try {
        worker = new Worker(path);
        worker.onmessage = event => { reply = event.data; };
        worker.onerror = () => { reply = {nodes: [], done: true, error: 'Фоновое чтение JSON-LD недоступно'}; };
        worker.postMessage({raw});
        raw = null;
        while (true) {
            if (!reply) { yield ASYNC; continue; }
            const batch = reply;
            reply = null;
            if (batch.error) errors.push(batch.error);
            if (batch.nodes.length) yield* batch.nodes;
            else yield null; // An empty batch can still have advanced through non-video records.
            if (batch.done) break;
            worker.postMessage({});
        }
    } catch (error) {
        errors.push('Фоновое чтение JSON-LD недоступно');
    } finally {
        if (worker) worker.terminate();
        URL.revokeObjectURL(path);
    }
}

function* jsonRecords(root, errors) {
    for (const script of root.querySelectorAll('script[type="application/ld+json"]')) {
        const raw = script.textContent;
        if (!raw) { yield null; continue; }
        if (raw.length > inlineSize) yield* workerRecords(raw, errors);
        else {
            try { yield* walkJson(JSON.parse(raw)); }
            catch (error) { errors.push('Не удалось прочитать JSON-LD'); }
        }
        yield null;
    }
}
Object.assign(core, {jsonRecords, ASYNC});
}
