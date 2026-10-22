// GeckoView refuses to load blob: (and srcdoc) documents into frames of an extension page: the
// frame fires "error" and stays about:blank. foliate-js shows every chapter as a blob: document
// in an iframe, so here a frame asked to load a blob: URL loads the extension's empty frame.html
// instead (same origin, allowed), and the chapter is parsed and put into it. foliate-js's "load"
// listeners only run once the chapter (and its stylesheets) are in place, exactly as before.
const FRAME_URL = new URL('frame.html', import.meta.url).href
const srcDesc = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, 'src')
const realAdd = EventTarget.prototype.addEventListener
const realRemove = EventTarget.prototype.removeEventListener
const pending = new WeakSet()
const wrappers = new WeakMap()

HTMLIFrameElement.prototype.addEventListener = function (type, fn, opts) {
    if (type !== 'load' || typeof fn !== 'function') return realAdd.call(this, type, fn, opts)
    const once = !!(opts && typeof opts === 'object' && opts.once)
    const frame = this
    const w = function (e) {
        if (pending.has(frame)) return // the placeholder page: wait for the chapter
        if (once) realRemove.call(frame, 'load', w)
        return fn.call(this, e)
    }
    wrappers.set(fn, w)
    const o = typeof opts === 'object' ? { ...opts, once: false } : opts
    return realAdd.call(this, type, w, o)
}
HTMLIFrameElement.prototype.removeEventListener = function (type, fn, opts) {
    return realRemove.call(this, type, (type === 'load' && wrappers.get(fn)) || fn, opts)
}

const whenLoaded = el => new Promise(resolve => {
    realAdd.call(el, 'load', resolve, { once: true })
    realAdd.call(el, 'error', resolve, { once: true })
    setTimeout(resolve, 4000)
})

async function loadInto(frame, url) {
    pending.add(frame)
    try {
        const blob = await (await fetch(url)).blob()
        const text = await blob.text()
        const xml = /xml/.test(blob.type)
        let parsed = new DOMParser().parseFromString(text, xml ? 'application/xhtml+xml' : 'text/html')
        if (xml && parsed.querySelector('parsererror')) parsed = new DOMParser().parseFromString(text, 'text/html')
        const placeholder = whenLoaded(frame)
        srcDesc.set.call(frame, FRAME_URL)
        await placeholder
        const doc = frame.contentDocument
        if (!doc) throw new Error('no frame document')
        doc.documentElement.replaceWith(doc.importNode(parsed.documentElement, true))
        // Like a real load: stylesheets and pictures first.
        const waits = [...doc.querySelectorAll('link[rel~="stylesheet"], img')].filter(el => !(el.complete === true))
            .map(el => whenLoaded(el))
        await Promise.race([Promise.all(waits), new Promise(r => setTimeout(r, 3000))])
    } catch (e) {
        console.error('reader: frame load failed', e)
    }
    pending.delete(frame)
    frame.dispatchEvent(new Event('load'))
}

Object.defineProperty(HTMLIFrameElement.prototype, 'src', {
    configurable: true,
    enumerable: srcDesc.enumerable,
    get() { return srcDesc.get.call(this) },
    set(v) {
        if (typeof v === 'string' && v.startsWith('blob:')) loadInto(this, v)
        else srcDesc.set.call(this, v)
    },
})
