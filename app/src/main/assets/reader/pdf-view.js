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
        const was = this.scale
        this.scale = fitWidth() * zoom / size.width
        if (was) this.drawn *= was / this.scale // a stretched picture is less sharp: [draw] makes a new one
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
            // The boxes of a form are laid over the paper to be typed in ([forms]): not drawn twice.
            this.task = page.render({ canvas, canvasContext: canvas.getContext('2d', { alpha: false }), viewport, annotationMode: lib.AnnotationMode.ENABLE_FORMS })
            await this.task.promise
            if (gen !== generation) return
            this.el.querySelector('canvas')?.remove()
            this.el.prepend(canvas)
            this.drawn = sharp
            if (!this.layer) await this.text(page)
        } catch (e) {
            if (e?.name === 'RenderingCancelledException') return
            console.warn(`pdf: page ${this.i + 1}: ${e?.name} ${e?.message}`)
            if (gen === generation) this.failed(sharp)
        } finally { this.busy = false; this.task = null }
    }
    /** White paper would look like an empty page: say what is wrong. */
    failed(sharp) {
        const p = document.createElement('p')
        p.className = 'bad'
        p.textContent = `Page ${this.i + 1} can't be shown. This file may be damaged.`
        this.el.replaceChildren(p)
        this.drawn = sharp // not again and again while it is on the screen
    }
    async text(page) {
        const viewport = page.getViewport({ scale: this.scale })
        const div = document.createElement('div')
        div.className = 'textLayer'
        const layer = new lib.TextLayer({ textContentSource: await wordsOf(page), container: div, viewport })
        await layer.render()
        // Dragging past the last word would select the whole page without this (pdf.js's own viewer does the same).
        const end = document.createElement('div')
        end.className = 'endOfContent'
        div.append(end)
        this.el.append(div)
        this.layer = layer
        paintHits()
        this.notes = await page.getAnnotations().catch(() => [])
        for (const a of this.notes) this.link(a, viewport)
        await this.forms(page, viewport)
    }
    link(a, viewport) {
        if (a.subtype !== 'Link' || !(a.url || a.dest)) return
        const [x1, y1, x2, y2] = viewport.convertToViewportRectangle(a.rect)
        const el = document.createElement('a')
        const w = n => n / viewport.width * 100 + '%', h = n => n / viewport.height * 100 + '%'
        Object.assign(el.style, { left: w(Math.min(x1, x2)), top: h(Math.min(y1, y2)), width: w(Math.abs(x2 - x1)), height: h(Math.abs(y2 - y1)) })
        el.href = '#'
        el.setAttribute('aria-label', a.url || 'Go to another page')
        el.addEventListener('click', async e => {
            e.preventDefault()
            if (a.url) { if (/^https?:/i.test(a.url)) send({ type: 'pdf.link', url: a.url }) } else goTo(await pageOf(a.dest))
        })
        this.el.append(el)
    }
    /** A form's boxes, to type in and tick. What is filled in is kept by pdf.js and saved by [filledFile]. */
    async forms(page, viewport) {
        // Buttons that run a script or send the form somewhere do nothing here: they are left out.
        const fields = this.notes.filter(a => a.subtype === 'Widget' && ['Tx', 'Btn', 'Ch'].includes(a.fieldType) && !a.pushButton)
        if (!fields.length) return
        const div = document.createElement('div')
        div.className = 'annotationLayer'
        this.el.append(div)
        await new lib.AnnotationLayer({ div, page, viewport: viewport.clone({ dontFlip: true }), linkService: {}, annotationStorage: pdf.annotationStorage })
            .render({ annotations: fields, renderForms: true, enableScripting: false })
        // For TalkBack: the words the form's maker wrote for a box, or its name in the file.
        for (const a of fields) {
            const box = div.querySelector(`[data-annotation-id="${CSS.escape(a.id)}"] :is(input, textarea, select)`)
            const name = a.alternativeText || (a.fieldName || '').split('.').pop().replace(/\[\d+\]$/, '').replace(/[_-]+/g, ' ')
            if (box && name && !box.ariaLabel) box.ariaLabel = a.radioButton && a.buttonValue ? `${name}: ${a.buttonValue}` : name
        }
    }
    /** The boxes again, with what is kept for them now. */
    async reform() {
        const old = this.el.querySelector('.annotationLayer')
        if (!old) return
        await this.forms(this.page, this.page.getViewport({ scale: this.scale }))
        old.remove()
    }
    /** The highlight, line, drawing or note at a point of the screen, or null. */
    noteAt(x, y) {
        const box = this.el.getBoundingClientRect()
        const [px, py] = this.page.getViewport({ scale: this.scale }).convertToPdfPoint(x - box.left, y - box.top)
        const over = ([x1, y1, x2, y2]) => px >= x1 - 2 && px <= x2 + 2 && py >= y1 - 2 && py <= y2 + 2
        return this.notes?.findLast(a => MARKS.includes(a.subtype) && over(a.rect) && inQuads(a.quadPoints, over)) || null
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

const MARKS = ['Highlight', 'Underline', 'StrikeOut', 'Squiggly', 'Ink', 'FreeText', 'Text', 'Stamp', 'Line', 'Square', 'Circle', 'Polygon', 'PolyLine']
/** Highlighted words are several boxes (eight numbers each); between them is not a hit. */
function inQuads(q, over) {
    if (!q?.length) return true
    for (let i = 0; i + 7 < q.length; i += 8) {
        const xs = [q[i], q[i + 2], q[i + 4], q[i + 6]], ys = [q[i + 1], q[i + 3], q[i + 5], q[i + 7]]
        if (over([Math.min(...xs), Math.min(...ys), Math.max(...xs), Math.max(...ys)])) return true
    }
    return false
}

/** Double tap: pages twice as wide as the screen, or as wide. Pinching is the engine's own, on top of it. */
let zoom = 1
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
let asked = -1 // the page that was gone to or tapped: it counts until the paper is moved by hand
let depth = 0 // how far down the current page the screen begins, as a part of it
async function drawNear() {
    if (!views.length) return
    const h = innerHeight, mid = h / 2, all = document.scrollingElement
    let best = -1, middle = 0, dist = Infinity
    const near = [], inSight = i => { const r = views[i]?.el.getBoundingClientRect(); return !!r && r.bottom > 1 && r.top < h - 1 }
    views.forEach((v, i) => {
        const r = v.el.getBoundingClientRect()
        const d = r.top > mid ? r.top - mid : r.bottom < mid ? mid - r.bottom : 0
        if (d < dist) { dist = d; middle = i }
        // The first page that is mostly in sight (slides show several at once); the last one at the very end.
        if (best < 0 && Math.min(r.bottom, h) - Math.max(r.top, 0) > r.height / 2) best = i
        if (r.bottom > -h && r.top < 2 * h) near.push([d, v])
        else if (r.bottom < -4 * h || r.top > 5 * h) v.forget()
    })
    if (inSight(asked)) best = asked
    else if (all.scrollTop > 2 && all.scrollTop + h > all.scrollHeight - 2) best = views.length - 1
    else if (best < 0) best = middle
    const now = views[best].el.getBoundingClientRect()
    depth = Math.max(0, -now.top / now.height)
    if (best !== current) { current = best; send({ type: 'pdf.page', page: best, pages: views.length }) }
    near.sort((a, b) => a[0] - b[0])
    for (const [, v] of near) await v.draw()
}
addEventListener('scroll', update, { passive: true })
for (const by of ['touchmove', 'wheel']) addEventListener(by, () => { asked = -1 }, { passive: true })
window.visualViewport?.addEventListener('resize', () => { clearTimeout(drawNear.t); drawNear.t = setTimeout(update, 200) })
let lastWidth = 0
addEventListener('resize', () => {
    if (document.documentElement.clientWidth === lastWidth) return // only the bars or the keyboard moved
    lastWidth = document.documentElement.clientWidth
    const keep = Math.max(0, current), down = depth
    views.forEach(v => { v.forget(); v.resize(v.size) })
    goTo(keep)
    if (down) scrollBy({ top: down * views[keep].el.getBoundingClientRect().height, behavior: 'instant' })
})
// A tap on the paper shows or hides the app's bars; on a highlight or a note it opens that. Not one
// that ends a selection, follows a link or fills in a form. Two quick taps zoom there, or back out.
let tapTimer = 0
addEventListener('mousedown', e => { if (e.detail > 1 && !e.target.closest('.annotationLayer')) e.preventDefault() }) // or the second tap selects a word
addEventListener('click', e => {
    if (e.target.closest('a, .annotationLayer') || !getSelection().isCollapsed) return
    clearTimeout(tapTimer)
    if (e.detail > 1) { if (e.detail === 2) zoomAt(e.clientX, e.clientY); return }
    const v = views[e.target.closest('.page')?.dataset.page]
    const a = v?.page && v.noteAt(e.clientX, e.clientY)
    if (a) send({ type: 'pdf.note', page: v.i, json: JSON.stringify({ kind: a.subtype, rect: a.rect, text: a.contentsObj?.str || '', by: a.titleObj?.str || '' }) })
    else tapTimer = setTimeout(() => { if (v) { asked = v.i; update() } send({ type: 'pdf.tap' }) }, 280)
})
function zoomAt(x, y) {
    if ((visualViewport?.scale || 1) > 1.05) {
        // Pinched in: a page can't undo that itself, but it can say that it may not be larger for a moment.
        const meta = document.querySelector('meta[name=viewport]'), was = meta.content
        meta.content = was.replace(/maximum-scale=[\d.]+/, 'maximum-scale=1')
        setTimeout(() => { meta.content = was; update() }, 250)
        if (zoom === 1) return
    }
    const v = views.find(v => { const r = v.el.getBoundingClientRect(); return y <= r.bottom + 8 })
    if (!v) return
    const r = v.el.getBoundingClientRect(), fx = (x - r.left) / r.width, fy = (y - r.top) / r.height
    zoom = zoom === 1 ? 2 : 1
    views.forEach(v => v.resize(v.size))
    const n = v.el.getBoundingClientRect()
    scrollBy({ left: n.left + fx * n.width - x, top: n.top + fy * n.height - y, behavior: 'instant' }) // the spot stays under the finger
    update()
}
let selTimer = 0
let pressed = false
document.addEventListener('pointerdown', e => { pressed = e.pointerType !== 'mouse' }, true)
document.addEventListener('selectionchange', () => {
    if (pressed && !getSelection().isCollapsed) { pressed = false; wholeWord().catch(() => {}) }
    clearTimeout(selTimer)
    selTimer = setTimeout(() => send({ type: 'pdf.selected', chars: getSelection().toString().trim().length }), 150)
})
/**
 * A long press selects a word, but a PDF may keep a word in pieces ("ad" "mission"; in Hindi often each
 * syllable), and the engine takes one piece. The selection grows to the whole word, also over the end of a
 * line. The handles that are dragged afterwards stay where they are put.
 */
async function wholeWord() {
    const sel = getSelection(), was = sel.getRangeAt(0).cloneRange()
    const v = views.find(v => v.layer && v.el.contains(was.startContainer))
    const k1 = v?.layer.textDivs.indexOf(was.startContainer.parentElement), k2 = v?.layer.textDivs.indexOf(was.endContainer.parentElement)
    if (!(k1 >= 0 && k2 >= 0)) return
    const { all, owner } = await flow(v.i)
    const letters = [...owner.keys()].filter(n => all[n] !== ' ')
    let at = letters.filter(n => { const [k, from, to] = owner[n]; return (k > k1 || (k === k1 && to > was.startOffset)) && (k < k2 || (k === k2 && from < was.endOffset)) })
    if (!at.length) at = letters.filter(n => owner[n][0] <= k1).slice(-1) // a gap was pressed: the word before it
    if (!at.length) return
    let a = Math.min(...at), b = Math.max(...at) + 1
    for (const w of new Intl.Segmenter(undefined, { granularity: 'word' }).segment(all)) {
        const end = w.index + w.segment.length
        if (w.isWordLike && w.index < b && end > a) { a = Math.min(a, w.index); b = Math.max(b, end) }
    }
    const now = sel.rangeCount && sel.getRangeAt(0)
    if (!now || now.compareBoundaryPoints(Range.START_TO_START, was) || now.compareBoundaryPoints(Range.END_TO_END, was)) return
    const parts = rangesOf(v.i, owner, a, b), first = parts[0], last = parts.at(-1)
    if (!first) return
    sel.setBaseAndExtent(first.startContainer, first.startOffset, last.endContainer, last.endOffset)
    // While the finger is still down the engine moves its handles (and the bar with Copy) only when something is laid out again.
    nudge.style.width = nudge.style.width === '1px' ? '2px' : '1px'
}
const nudge = document.body.appendChild(document.createElement('i'))
nudge.style.cssText = 'position:fixed;left:0;top:0;height:0;visibility:hidden'

function goTo(i, behavior = 'instant') {
    const v = views[Math.max(0, Math.min(views.length - 1, i))]
    if (v) { asked = v.i; v.el.scrollIntoView({ block: 'start', behavior }); update() }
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
    found = []; foundAt = -1; texts = []; current = -1; saying = null
    paintHits()
    watchForm(pdf.annotationStorage)
    lastWidth = document.documentElement.clientWidth
    zoom = 1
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
    return texts[i] ??= (await wordsOf(await pdf.getPage(i + 1))).items.filter(x => x.str !== undefined)
}
/** What pdf.js reads on a page. A shape without a letter is an empty character, which other apps choke on (screen readers, the clipboard): an invisible one instead. */
async function wordsOf(page) {
    const words = await page.getTextContent()
    for (const x of words.items) if (x.str) x.str = x.str.replace(/[\0-\x08]/g, '\u200b')
    return words
}
// ---- Indian letters. Some PDFs say where each shape stands, not how the word is spelt: the short "\u093f" comes
// before its letter. Put right for searching, reading aloud and copying; the picture stays as it is. (Browsers
// store the spelling too, and pdf.js as changed for Dhaal reads it. Word names some letters wrongly in its PDFs:
// nothing can be done about those.)
const INDIAN = /[\u200b\u0900-\u0dff]/
const EARLY = '[\u093f\u09bf\u09c7\u09c8\u0a3f\u0abf\u0b47\u0bc6-\u0bc8\u0d46-\u0d48]' // vowel signs written before their letter
const LETTER = '[\u0915-\u0939\u0958-\u095f\u0995-\u09b9\u09dc-\u09df\u0a15-\u0a39\u0a59-\u0a5e\u0a95-\u0ab9\u0b15-\u0b39\u0b5c\u0b5d\u0b95-\u0bb9\u0d15-\u0d39]'
const DOT = '[\u093c\u09bc\u0a3c\u0abc\u0b3c]', JOIN = '[\u094d\u09cd\u0a4d\u0acd\u0b4d\u0bcd\u0d4d]'
const WRONG = new RegExp(`(?<!${LETTER}|${DOT})${EARLY}`, 'g'), RIGHT = new RegExp(`${EARLY}(?!${LETTER})`, 'g')
const INNER = new RegExp(`(?!${EARLY})[\\p{M} ]`, 'u')
const SYLLABLE = new RegExp(`(${EARLY})(${LETTER}${DOT}?(?:${JOIN}${LETTER}${DOT}?)*)`, 'g')
/** The letters of [all] in the order they are spelt, as their places in it; null when there is nothing to put right. */
function spelling(all) {
    if (!INDIAN.test(all)) return null
    const real = [...Array(all.length).keys()].filter(i => all[i] !== '\u200b')
    // No word starts with a sign that belongs on a letter: that gap isn't one.
    const order = real.filter((i, n) => all[i] !== ' ' || !INNER.test(all[real[n + 1]] ?? ''))
    const text = order.map(i => all[i]).join('')
    if ((text.match(WRONG) || []).length > (text.match(RIGHT) || []).length) for (const m of text.matchAll(SYLLABLE)) order.splice(m.index, m[0].length, ...order.slice(m.index + 1, m.index + m[0].length), order[m.index])
    return order
}
const spelt = text => { const o = spelling(text); return o ? o.map(i => text[i]).join('') : text }
/**
 * The words of page [i] as one line, and for each letter where it came from: [text item, from, to].
 * [clean] turns each letter into what is compared. A word cut in two at the end of a line is one word again.
 */
async function flow(i, clean = c => c, join = true, blocks = null) {
    const items = await textOf(i)
    const ended = blocks && lineEnds(items)
    let all = '', owner = []
    const add = (s, o) => { for (const c of s) { if (c === ' ' && (!all || all.endsWith(' '))) continue; all += c; for (let n = 0; n < c.length; n++) owner.push(o) } }
    items.forEach((it, k) => {
        let o = 0
        for (const c of it.str) { add(clean(c), [k, o, o + c.length]); o += c.length }
        if (!it.hasEOL) return
        const next = items.slice(k + 1, k + 4).find(x => x.str.trim())?.str.trim()
        if (join && /\p{L}[-\u00ad\u2010]$/u.test(all) && next && /^\p{Ll}/u.test(next)) { all = all.slice(0, -1); owner.pop() } else add(' ', [k, o, o])
        if (ended?.has(k)) blocks.push(all.length)
    })
    const order = spelling(all)
    if (order) {
        blocks?.forEach((b, k) => { blocks[k] = order.filter(i => i < b).length })
        all = order.map(i => all[i]).join(''); owner = order.map(i => owner[i])
    }
    return { all, owner }
}
/** The letters [a, b) of a [flow], as ranges in page [i]'s text on the screen (none when it isn't drawn). */
function rangesOf(i, owner, a, b) {
    const divs = views[i]?.layer?.textDivs
    if (!divs || !owner[a] || !owner[b - 1]) return []
    let [k1, o1] = owner[a], [k2, , o2] = owner[b - 1]
    // Hindi's "ि" is spelt after its letter and stands before it: the ends are not always the outermost.
    for (let n = a; n < b; n++) {
        const [k, from, to] = owner[n]
        if (k < k1 || (k === k1 && from < o1)) { k1 = k; o1 = from }
        if (k > k2 || (k === k2 && to > o2)) { k2 = k; o2 = to }
    }
    const out = []
    for (let k = k1; k <= k2; k++) {
        const t = divs[k]?.firstChild
        if (!t || t.nodeType !== Node.TEXT_NODE) continue
        const r = document.createRange()
        r.setStart(t, Math.min(k === k1 ? o1 : 0, t.length))
        r.setEnd(t, Math.min(k === k2 ? o2 : t.length, t.length))
        if (!r.collapsed) out.push(r)
    }
    return out
}
/** Colours the found words, and the sentence being read aloud (pdf.css has the colours). */
function paintHits() {
    const hits = [], now = []
    found.forEach((h, n) => (n === foundAt ? now : hits).push(...rangesOf(h.page, h.owner, h.a, h.b)))
    CSS.highlights.set('hit', new Highlight(...hits))
    CSS.highlights.set('now', new Highlight(...now))
    CSS.highlights.set('say', new Highlight(...(saying ? rangesOf(saying.page, saying.owner, saying.a, saying.b) : [])))
}
/** Capitals and accents don't matter; every kind of space is one space. */
const plain = s => s.normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/\s/g, ' ')
async function find(q) {
    const id = ++searchId
    const from = Math.max(0, current)
    found = []; foundAt = -1
    q = plain(q).replace(/ +/g, ' ').trim()
    if (q) for (let p = 0; p < views.length; p++) {
        const { all, owner } = await flow(p, plain, !q.includes('-'))
        if (id !== searchId) return
        for (let a = all.indexOf(q); a >= 0 && found.length < 2000; a = all.indexOf(q, a + q.length)) found.push({ page: p, owner, a, b: a + q.length })
    }
    if (found.length) { foundAt = found.findIndex(h => h.page >= from); if (foundAt < 0) foundAt = 0 }
    await showHit()
}
let showing = 0
async function showHit() {
    const turn = ++showing // Next tapped quickly: only the last one moves the page
    paintHits()
    send({ type: 'pdf.found', at: foundAt + 1, total: found.length })
    const h = found[foundAt]
    if (!h) return
    await bring(h, () => turn === showing)
}
/** Brings the letters of [h] {page, owner, a, b} onto the screen, drawing their page first if need be. */
async function bring(h, still) {
    const v = views[h.page]
    if (!v.layer) { goTo(h.page); for (let n = 0; n < 40 && !v.layer && still(); n++) await new Promise(r => setTimeout(r, 100)) }
    if (!still()) return
    asked = h.page
    paintHits()
    v.layer?.textDivs[h.owner[h.a]?.[0]]?.scrollIntoView({ block: 'center' })
}

// ---- reading aloud ---------------------------------------------------------------------------------
let saying = null, spoken = [] // spoken: the sentences of the page being read
/**
 * The lines after which something new starts though no full stop says so: a heading, a list or table
 * line, the end of a paragraph. Without it a heading was read as one sentence with the text under it.
 * A line ended on purpose when the next word would still have fitted on it.
 */
function lineEnds(items) {
    const out = new Set(), lines = []
    let line = null
    items.forEach((it, k) => {
        if (it.str.trim() && Math.abs(it.transform[1]) < .01) {
            const x = it.transform[4], size = it.height || Math.abs(it.transform[3])
            line ??= { a: x, b: x, y: it.transform[5], size, first: it, text: '' }
            line.text += it.str
            line.a = Math.min(line.a, x); line.b = Math.max(line.b, x + it.width); line.size = Math.max(line.size, size)
        }
        if (it.hasEOL && line) { line.eol = k; lines.push(line); line = null }
    })
    lines.forEach((l, n) => {
        const next = lines[n + 1] || line
        if (!next) return
        if (PAGE_NO.test(l.text) || PAGE_NO.test(next.text)) { out.add(l.eol); return }
        const word = next.first.str.trimStart().split(/\s/)[0]
        if (/^\p{Ll}/u.test(word)) return // goes on
        const edge = Math.max(...lines.slice(Math.max(0, n - 8), n + 9).filter(o => o.a < l.b && o.b > l.a).map(o => o.b))
        const width = next.first.width * word.length / (next.first.str.length || 1)
        const size = Math.max(l.size, next.size) / Math.min(l.size, next.size)
        if (size > 1.12 || l.y - next.y > 1.9 * l.size || l.b + width + l.size * 1.5 < edge) out.add(l.eol)
    })
    return out
}
/** "Dr. Rao" and "Ph.D. programme" are not cut at the full stop, nor "1. Eligibility". */
const SHORT = /(^|[\s(])(Dr|Mr|Mrs|Ms|Prof|Sh|Smt|St|No|Nos|Rs|Fig|Sec|Art|Vol|vs|viz|e\.g|i\.e|Ph\. ?D|LL\. ?[BMD]|[BM]\. ?(A|Sc|Com|Tech|Ed|Phil)|\p{Lu}(\.\p{Lu})*)\.$/iu
const NUMBER = /^[•\s]*\(?(\p{N}{1,3}|[ivxlc]{1,5}|\p{L})[.)]$/iu
/** "Page 2 of 4", or a number alone at the top or the bottom: not read out in the middle of a text. */
const PAGE_NO = /^[\s\-–—|([]*((?:page|पृष्ठ|पेज)\s*)?[\d०-९]{1,4}(?:\s*(?:of|\/)\s*[\d०-९]{1,4})?[\s\-–—|)\]]*$/i
/** Page [i] as sentences; the app speaks them and says which one it is at. */
async function sentences(i) {
    const blocks = []
    const { all, owner } = await flow(i, undefined, undefined, blocks)
    spoken = []
    const cut = new Intl.Segmenter(undefined, { granularity: 'sentence' })
    let start = 0
    for (const end of new Set([...blocks, all.length])) {
        let from = start
        for (const s of cut.segment(all.slice(start, end))) {
            const to = start + s.index + s.segment.length, text = all.slice(from, to).trim()
            if (to < end && (SHORT.test(text) || NUMBER.test(text))) continue
            if (/[\p{L}\p{N}]/u.test(text)) spoken.push({ page: i, owner, a: from, b: from + all.slice(from, to).trimEnd().length, text })
            from = to
        }
        start = end
    }
    spoken = spoken.filter((s, n) => { const m = PAGE_NO.exec(s.text); return !m || !(m[1] || n === 0 || n === spoken.length - 1) })
    return { sentences: spoken.map(s => s.text), lang: script(all) }
}
/** The language of a page's letters, for the voice; '' for Latin letters (the phone's own language). */
function script(text) {
    const kinds = { hi: /\p{Script=Devanagari}/gu, bn: /\p{Script=Bengali}/gu, pa: /\p{Script=Gurmukhi}/gu, gu: /\p{Script=Gujarati}/gu, or: /\p{Script=Oriya}/gu, ta: /\p{Script=Tamil}/gu, te: /\p{Script=Telugu}/gu, kn: /\p{Script=Kannada}/gu, ml: /\p{Script=Malayalam}/gu, ur: /\p{Script=Arabic}/gu }
    let best = '', most = (text.match(/\p{Script=Latin}/gu) || []).length
    for (const [k, re] of Object.entries(kinds)) { const n = (text.match(re) || []).length; if (n > most) { most = n; best = k } }
    return best
}
async function say(n) {
    const s = saying = spoken[n] || null
    paintHits()
    if (!s) return
    const box = rangesOf(s.page, s.owner, s.a, s.b)[0]?.getBoundingClientRect()
    if (!box || box.top < 40 || box.bottom > innerHeight - 40) await bring(s, () => saying === s)
}

// ---- filling in a form --------------------------------------------------------------------------------
/** Every box that was typed in or ticked, the last one last, with what it held before: Undo takes back one at a time. */
let steps = [], writing = null
document.addEventListener('focusout', () => { writing = null })
const tellSteps = () => send({ type: 'pdf.filled', steps: steps.length })
function watchForm(store) {
    steps = []; writing = null
    store.onSetModified = tellSteps
    const set = store.setValue
    store.setValue = function (key, value) {
        // pdf.js writes here while it draws, too: only what a person types or ticks is a step.
        const e = globalThis.event
        if (e?.type === 'input' || e?.type === 'change') {
            const more = writing?.event === e || (writing?.box === e.target && e.target.matches('textarea, input:not([type=checkbox], [type=radio])'))
            if (!more) { steps.push(writing = { box: e.target, before: new Map() }); tellSteps() }
            writing.event = e
            if (!writing.before.has(key)) { const had = store.getRawValue(key); writing.before.set(key, had ? { ...had } : null) }
        }
        return set.call(this, key, value)
    }
}
async function unfill() {
    const last = steps.pop()
    if (!last) return
    document.activeElement?.blur?.() // taking a box away with the cursor in it makes the keyboard come and go
    writing = null
    const store = pdf.annotationStorage
    for (const [key, had] of last.before) { store.remove(key); if (had) store.setValue(key, had) }
    tellSteps()
    await Promise.all(views.map(v => v.reform()))
}
/** The form as a file. */
async function filledFile(id) {
    const bytes = await pdf.saveDocument()
    pdf.annotationStorage.resetModified() // so the next letter typed is a change again
    const size = 768 * 1024, n = Math.max(1, Math.ceil(bytes.length / size))
    for (let i = 0; i < n; i++) {
        const part = bytes.subarray(i * size, (i + 1) * size)
        let s = ''
        for (let o = 0; o < part.length; o += 32768) s += String.fromCharCode(...part.subarray(o, o + 32768))
        send({ type: 'pdf.saved', id, i, n, data: btoa(s) })
    }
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
    return { text: spelt(sel.toString()), marks }
}
/** The words of the document from page [from], a blank line between pages; stops after [max] letters. */
async function allText(from = 0, max = Infinity) {
    const out = []
    for (let i = from, n = 0; i < views.length && n < max; n += out.at(-1).length, i++) out.push(spelt((await textOf(i)).map(t => t.str + (t.hasEOL ? '\n' : '')).join('')).trim())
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

document.addEventListener('copy', e => {
    if (e.target?.closest?.('input, textarea')) return
    const raw = getSelection().toString(), text = spelt(raw)
    if (text !== raw) { e.clipboardData.setData('text/plain', text); e.preventDefault() }
})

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
    'pdf.selection?': m => answer(m, 'pdf.selection', selection),
    'pdf.unselect': () => getSelection().removeAllRanges(),
    'pdf.text?': m => answer(m, 'pdf.text', async () => ({ text: await allText(m.from || 0, m.max) })),
    'pdf.outline?': m => answer(m, 'pdf.outline', async () => ({ rows: await outline() })),
    'pdf.sentences?': m => answer(m, 'pdf.sentences', () => sentences(m.page)),
    'pdf.say': m => say(m.n),
    'pdf.unfill': () => unfill(),
    'pdf.filled?': m => filledFile(m.id).catch(e => send({ type: 'pdf.saved', id: m.id, n: 0, i: 0, data: '', why: String(e?.message || e) })),
}
/** GeckoView drops a message that has a list inside a list without a word, so answers go as text. */
async function answer(m, type, make) {
    let json = '{}'
    try { json = JSON.stringify(await make()) } catch (e) { console.warn(`pdf: ${type}: ${e?.message || e}`) }
    send({ type, id: m.id, json })
}
port.onMessage.addListener(m => { try { H[m.type]?.(m) } catch (e) { console.error('pdf: ' + m.type, e) } })
send({ type: 'hello' })
