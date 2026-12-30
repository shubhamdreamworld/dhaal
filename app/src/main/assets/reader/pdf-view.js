// Dhaal's PDF viewer: every page under the last, sharp at any zoom, with the real text over the
// picture so it can be selected, copied and searched (owner, 30 Dec 2026: "make inbuilt pdf
// reader in it where we can select text from pdf"). pdf.js (Mozilla, Apache-2.0) draws.
//
// The app (pdf/PdfActivity.kt) has the buttons. It talks to this page through background.js, as
// the book reader does: port "reader:<rid>", the file's bytes arrive in pieces. Nothing is sent
// anywhere else.
import './lib/foliate/vendor/pdfjs/pdf.mjs'
const lib = globalThis.pdfjsLib
const at = p => new URL('lib/foliate/vendor/pdfjs/' + p, import.meta.url).href
lib.GlobalWorkerOptions.workerSrc = at('pdf.worker.mjs')

const rid = new URLSearchParams(location.search).get('rid') || '0'
const port = browser.runtime.connect({ name: 'reader:' + rid })
const send = m => { try { port.postMessage(m) } catch (e) { console.warn(e) } }

const root = document.getElementById('pages')
let pdf = null, views = [], chunks = [], expected = 0, start = 0, generation = 0
let passwordAnswer = null

// ---- one page --------------------------------------------------------------------------------
class PageView {
    constructor(i, size) {
        this.i = i
        this.el = document.createElement('div')
        this.el.className = 'page'
        this.el.dataset.page = i
        this.el.setAttribute('role', 'region')
        this.el.setAttribute('aria-label', 'Page ' + (i + 1))
        this.drawn = 0 // the sharpness it was drawn at (0 = not drawn)
        this.task = null
        this.layer = null
        this.resize(size)
    }
    resize(size) {
        this.size = size // {width, height} at scale 1, turned as the page is
        this.scale = fitWidth() / size.width
        this.el.style.width = Math.floor(size.width * this.scale) + 'px'
        this.el.style.height = Math.floor(size.height * this.scale) + 'px'
        this.el.style.setProperty('--scale-factor', this.scale)
    }
    async draw() {
        const sharp = sharpness(this.size.width * this.scale, this.size.height * this.scale)
        if (this.drawn >= sharp - 0.01 || this.busy) return
        this.busy = true
        const gen = generation
        try {
            const page = this.page ??= await pdf.getPage(this.i + 1)
            if (gen !== generation) return
            const real = page.getViewport({ scale: 1 })
            if (Math.abs(real.width - this.size.width) > 0.5 || Math.abs(real.height - this.size.height) > 0.5) this.resize(real)
            const viewport = page.getViewport({ scale: this.scale * sharp })
            const canvas = document.createElement('canvas')
            canvas.width = Math.floor(viewport.width)
            canvas.height = Math.floor(viewport.height)
            canvas.setAttribute('aria-hidden', 'true')
            this.task = page.render({ canvas, canvasContext: canvas.getContext('2d', { alpha: false }), viewport })
            await this.task.promise
            if (gen !== generation) return
            this.el.querySelector('canvas')?.remove()
            this.el.prepend(canvas)
            this.drawn = sharp
            if (!this.layer) await this.text(page)
        } catch (e) {
            if (e?.name !== 'RenderingCancelledException') console.error('pdf: page ' + (this.i + 1), e)
        } finally { this.busy = false; this.task = null }
    }
    async text(page) {
        const viewport = page.getViewport({ scale: this.scale })
        const div = document.createElement('div')
        div.className = 'textLayer'
        const layer = new lib.TextLayer({ textContentSource: await page.getTextContent(), container: div, viewport })
        await layer.render()
        // Dragging past the last word would select the whole page without this (pdf.js's own viewer does the same).
        const end = document.createElement('div')
        end.className = 'endOfContent'
        div.append(end)
        this.el.append(div)
        this.layer = layer
        this.markHits()
        for (const a of await page.getAnnotations().catch(() => [])) this.link(a, viewport)
    }
    link(a, viewport) {
        if (a.subtype !== 'Link' || !(a.url || a.dest)) return
        const [x1, y1, x2, y2] = viewport.convertToViewportRectangle(a.rect)
        const el = document.createElement('a')
        Object.assign(el.style, { left: Math.min(x1, x2) + 'px', top: Math.min(y1, y2) + 'px', width: Math.abs(x2 - x1) + 'px', height: Math.abs(y2 - y1) + 'px' })
        el.href = '#'
        el.setAttribute('aria-label', a.url || 'Go to another page')
        el.addEventListener('click', async e => {
            e.preventDefault()
            if (a.url) { if (/^https?:/i.test(a.url)) send({ type: 'pdf.link', url: a.url }) } else goTo(await pageOf(a.dest))
        })
        this.el.append(el)
    }
    /** Shows this page's found words. Matches are counted over the page's text items, as [find] did. */
    markHits() {
        if (!this.layer) return
        const divs = this.layer.textDivs
        for (const d of this.el.querySelectorAll('.hit')) d.classList.remove('hit', 'now')
        found.forEach((h, n) => {
            if (h.page !== this.i) return
            for (let k = h.from; k <= h.to; k++) divs[k]?.classList.add('hit', ...(n === foundAt ? ['now'] : []))
        })
    }
    /** Far from the screen: its picture (several MB) goes, its place stays. */
    forget() {
        this.task?.cancel()
        if (!this.drawn && !this.layer) return
        this.el.replaceChildren()
        this.drawn = 0
        this.layer = null
        this.page?.cleanup()
    }
}

const fitWidth = () => Math.max(120, document.documentElement.clientWidth - 12)
/** Pixels per CSS pixel: the screen's, more when zoomed in, within what a phone can hold (~16 MP). */
function sharpness(w, h) {
    const zoom = Math.min(window.visualViewport?.scale || 1, 4)
    return Math.min(devicePixelRatio * zoom, Math.sqrt(16e6 / Math.max(1, w * h)))
}

// ---- which pages are drawn ---------------------------------------------------------------------
let queued = 0
function update() { if (!queued) queued = requestAnimationFrame(() => { queued = 0; drawNear() }) }
let current = -1
async function drawNear() {
    if (!views.length) return
    const h = innerHeight, mid = h / 2
    let best = 0, dist = Infinity
    const near = []
    views.forEach((v, i) => {
        const r = v.el.getBoundingClientRect()
        const d = r.top > mid ? r.top - mid : r.bottom < mid ? mid - r.bottom : 0
        if (d < dist) { dist = d; best = i }
        if (r.bottom > -h && r.top < 2 * h) near.push([d, v])
        else if (r.bottom < -4 * h || r.top > 5 * h) v.forget()
    })
    if (best !== current) { current = best; send({ type: 'pdf.page', page: best, pages: views.length }) }
    near.sort((a, b) => a[0] - b[0])
    for (const [, v] of near) await v.draw()
}
addEventListener('scroll', update, { passive: true })
window.visualViewport?.addEventListener('resize', () => { clearTimeout(drawNear.t); drawNear.t = setTimeout(update, 200) })
let lastWidth = 0
addEventListener('resize', () => {
    if (document.documentElement.clientWidth === lastWidth) return // only the bars or the keyboard moved
    lastWidth = document.documentElement.clientWidth
    const keep = Math.max(0, current)
    views.forEach(v => { v.forget(); v.resize(v.size) })
    goTo(keep)
})
// A tap on the paper shows or hides the app's bars; not one that ends a selection or hits a link.
addEventListener('click', e => { if (!e.target.closest('a') && getSelection().isCollapsed) send({ type: 'pdf.tap' }) })
let selTimer = 0
document.addEventListener('selectionchange', () => {
    clearTimeout(selTimer)
    selTimer = setTimeout(() => send({ type: 'pdf.selected', chars: getSelection().toString().trim().length }), 150)
})

function goTo(i, behavior = 'instant') {
    const v = views[Math.max(0, Math.min(views.length - 1, i))]
    if (v) { v.el.scrollIntoView({ block: 'start', behavior }); update() }
}
async function pageOf(dest) {
    try {
        const d = typeof dest === 'string' ? await pdf.getDestination(dest) : dest
        return typeof d?.[0] === 'number' ? d[0] : await pdf.getPageIndex(d[0])
    } catch (e) { return Math.max(0, current) }
}

// ---- opening -----------------------------------------------------------------------------------
async function open(data) {
    generation++
    views.forEach(v => v.task?.cancel())
    const old = pdf
    pdf = null
    let task
    try {
        task = lib.getDocument({ data, cMapUrl: at('cmaps/'), cMapPacked: true, standardFontDataUrl: at('standard_fonts/'), isEvalSupported: false })
        task.onPassword = (answer, reason) => { passwordAnswer = answer; send({ type: 'pdf.password', wrong: reason === lib.PasswordResponses.INCORRECT_PASSWORD }) }
        pdf = await task.promise
    } catch (e) {
        send({ type: 'pdf.error', text: e?.name === 'InvalidPDFException' ? 'This file is damaged or is not a PDF.' : 'This PDF could not be opened.' })
        return
    }
    old?.destroy()
    found = []; foundAt = -1; texts = []; current = -1
    lastWidth = document.documentElement.clientWidth
    const first = (await pdf.getPage(1)).getViewport({ scale: 1 })
    views = Array.from({ length: pdf.numPages }, (_, i) => new PageView(i, first))
    root.replaceChildren(...views.map(v => v.el))
    goTo(start)
    const info = (await pdf.getMetadata().catch(() => null))?.info
    send({ type: 'pdf.ready', pages: pdf.numPages, title: info?.Title || '' })
    drawNear()
    // Mixed page sizes: learn the real ones quietly, so going to a page lands on it.
    const gen = generation
    for (const v of views) {
        if (gen !== generation || views.length > 600) break
        const s = (await pdf.getPage(v.i + 1)).getViewport({ scale: 1 })
        if (gen === generation && !v.drawn && (Math.abs(s.width - v.size.width) > 0.5 || Math.abs(s.height - v.size.height) > 0.5)) v.resize(s)
    }
}

// ---- searching ---------------------------------------------------------------------------------
let texts = [], found = [], foundAt = -1, searchId = 0
async function textOf(i) {
    return texts[i] ??= (await (await pdf.getPage(i + 1)).getTextContent()).items.filter(x => x.str !== undefined)
}
/** Capitals and accents don't matter; every kind of space is one space. */
const plain = s => s.normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/\s/g, ' ')
async function find(q) {
    const id = ++searchId
    const from = Math.max(0, current)
    found = []; foundAt = -1
    q = plain(q).replace(/ +/g, ' ').trim()
    if (q) for (let p = 0; p < views.length; p++) {
        const items = await textOf(p)
        if (id !== searchId) return
        let all = ''
        const owner = [] // for each letter of `all`, the text item it came from
        items.forEach((it, k) => {
            const t = plain(it.str) + (it.hasEOL ? ' ' : '')
            for (const c of t) { if (c === ' ' && all.endsWith(' ')) continue; all += c; owner.push(k) }
        })
        for (let a = all.indexOf(q); a >= 0 && found.length < 2000; a = all.indexOf(q, a + q.length)) found.push({ page: p, from: owner[a], to: owner[a + q.length - 1] })
    }
    if (found.length) { foundAt = found.findIndex(h => h.page >= from); if (foundAt < 0) foundAt = 0 }
    await showHit()
}
let showing = 0
async function showHit() {
    const turn = ++showing // Next tapped quickly: only the last one moves the page
    views.forEach(v => v.markHits())
    send({ type: 'pdf.found', at: foundAt + 1, total: found.length })
    const h = found[foundAt]
    if (!h) return
    const v = views[h.page]
    if (!v.layer) { goTo(h.page); for (let n = 0; n < 40 && !v.layer && turn === showing; n++) await new Promise(r => setTimeout(r, 100)) }
    if (turn !== showing) return
    v.markHits()
    v.layer?.textDivs[h.from]?.scrollIntoView({ block: 'center' })
}

// ---- what is selected, as the app's tools need it ----------------------------------------------
/** The selected words, and where they are on each page in the PDF's own points (for highlighting). */
function selection() {
    const sel = getSelection()
    const marks = []
    if (sel.rangeCount && !sel.isCollapsed) {
        const range = sel.getRangeAt(0)
        for (const v of views) {
            if (!v.layer || !range.intersectsNode(v.el)) continue
            const box = v.el.getBoundingClientRect()
            const viewport = v.page.getViewport({ scale: v.scale })
            const rects = []
            for (const d of v.layer.textDivs) {
                if (!range.intersectsNode(d) || !d.firstChild) continue
                const r = document.createRange()
                r.selectNodeContents(d)
                if (range.compareBoundaryPoints(Range.START_TO_START, r) > 0 && d.contains(range.startContainer)) r.setStart(range.startContainer, range.startOffset)
                if (range.compareBoundaryPoints(Range.END_TO_END, r) < 0 && d.contains(range.endContainer)) r.setEnd(range.endContainer, range.endOffset)
                for (const c of r.getClientRects()) {
                    if (c.width < 1 || c.height < 1) continue
                    const a = viewport.convertToPdfPoint(c.left - box.left, c.top - box.top)
                    const b = viewport.convertToPdfPoint(c.right - box.left, c.bottom - box.top)
                    rects.push([Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])])
                }
            }
            if (rects.length) marks.push({ page: v.i, rects })
        }
    }
    return { text: sel.toString(), marks }
}
/** The words of the whole document, a blank line between pages. */
async function allText() {
    const out = []
    for (let i = 0; i < views.length; i++) out.push((await textOf(i)).map(t => t.str + (t.hasEOL ? '\n' : '')).join('').trim())
    return out.join('\n\n')
}
async function outline() {
    const rows = []
    const walk = async (items, depth) => {
        for (const it of items || []) {
            if (rows.length > 500) return
            rows.push({ title: it.title, depth, page: it.dest ? await pageOf(it.dest) : -1 })
            await walk(it.items, depth + 1)
        }
    }
    await walk(await pdf.getOutline().catch(() => null), 0)
    return rows
}

// ---- messages from the app -----------------------------------------------------------------------
const H = {
    'pdf.open': m => { chunks = []; expected = m.chunks; start = m.page || 0 },
    'pdf.chunk': m => {
        const s = atob(m.data), a = new Uint8Array(s.length)
        for (let i = 0; i < s.length; i++) a[i] = s.charCodeAt(i)
        chunks[m.i] = a
        if (chunks.filter(Boolean).length < expected) return
        const all = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0))
        let o = 0
        for (const c of chunks) { all.set(c, o); o += c.length }
        chunks = []
        open(all)
    },
    'pdf.unlock': m => passwordAnswer?.(m.password),
    'pdf.goto': m => goTo(m.page),
    'pdf.night': m => document.body.classList.toggle('night', !!m.on),
    'pdf.below': m => document.documentElement.style.setProperty('--below', m.px + 'px'),
    'pdf.find': m => find(m.q || ''),
    'pdf.next': m => { if (found.length) { foundAt = (foundAt + m.step + found.length) % found.length; showHit() } },
    'pdf.selection?': m => send({ type: 'pdf.selection', id: m.id, ...selection() }),
    'pdf.unselect': () => getSelection().removeAllRanges(),
    'pdf.text?': async m => send({ type: 'pdf.text', id: m.id, text: await allText() }),
    'pdf.outline?': async m => send({ type: 'pdf.outline', id: m.id, rows: await outline() }),
}
port.onMessage.addListener(m => { try { H[m.type]?.(m) } catch (e) { console.error('pdf: ' + m.type, e) } })
send({ type: 'hello' })
