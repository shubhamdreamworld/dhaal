// Dhaal reader: foliate-js (MIT) renders the book; this file is the reader around it.
// Talks to the app through background.js (port "reader:<rid>"): the app sends the book's bytes,
// keeps positions, bookmarks, highlights and settings in its own database on the phone, speaks
// with Android's text-to-speech, and runs Dhaal AI on the phone. Nothing goes to a server.
import './frame-loader.js'
import './lib/foliate/view.js'
import { Overlayer } from './lib/foliate/overlayer.js'
import * as CFI from './lib/foliate/epubcfi.js'
import { makeTextBook, makeHtmlBook } from './text-book.js'

const $ = s => document.querySelector(s)
addEventListener("error", e => console.error("reader error: " + e.message + " " + e.filename + ":" + e.lineno))
addEventListener("unhandledrejection", e => console.error("reader rejection: " + (e.reason?.stack || e.reason)))
const rid = new URLSearchParams(location.search).get('rid') || '0'
let port
try { port = browser.runtime.connect({ name: 'reader:' + rid }) }
catch (e) {
    // The page can load while Gecko is still (re)starting the extension after an app update.
    setTimeout(() => location.reload(), 700)
    throw e
}
const send = m => { try { port.postMessage(m) } catch (e) { console.warn(e) } }

// ---- icons (Material Symbols shapes, Apache-2.0) ---------------------------------------------
const ICONS = {
    back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
    search: 'M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z',
    bookmark: 'M17 3H7c-1.1 0-2 .9-2 2v16l7-3 7 3V5c0-1.1-.9-2-2-2zm0 15-5-2.18L7 18V5h10v13z',
    bookmarked: 'M17 3H7c-1.1 0-1.99.9-1.99 2L5 21l7-3 7 3V5c0-1.1-.9-2-2-2z',
    more: 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z',
    toc: 'M3 13h2v-2H3v2zm0 4h2v-2H3v2zm0-8h2V7H3v2zm4 4h14v-2H7v2zm0 4h14v-2H7v2zM7 7v2h14V7H7z',
    note: 'M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z',
    speak: 'M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z',
    format: 'M2.5 4v3h5v12h3V7h5V4h-13zm19 5h-9v3h3v7h3v-7h3V9z',
    play: 'M8 5v14l11-7z',
    pause: 'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
    next: 'M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z',
    prev: 'M6 6h2v12H6zm3.5 6 8.5 6V6z',
    close: 'M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
    ai: 'M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z',
    scroll: 'M12 5.83 15.17 9l1.41-1.41L12 3 7.41 7.59 8.83 9 12 5.83zm0 12.34L8.83 15l-1.41 1.41L12 21l4.59-4.59L15.17 15 12 18.17z',
    save: 'M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z',
    info: 'M11 7h2v2h-2zm0 4h2v6h-2zm1-9C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z',
    library: 'M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-1 9H9V9h10v2zm-4 4H9v-2h6v2zm4-8H9V5h10v2z',
    start: 'M18.41 16.59 13.82 12l4.59-4.59L17 6l-6 6 6 6zM6 6h2v12H6z',
}
const svg = name => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[name]}"/></svg>`
const setIcon = (el, name) => {
    const old = el.querySelector('svg')
    if (old) old.outerHTML = svg(name)
    else el.insertAdjacentHTML('afterbegin', svg(name))
}
for (const el of document.querySelectorAll('[data-i]')) setIcon(el, el.dataset.i)

// ---- settings --------------------------------------------------------------------------------
const DEFAULTS = {
    theme: 'day', font: 'publisher', size: 100, spacing: 1.5, margin: 6, align: 'justify',
    flow: 'paginated', twoPage: true, animated: true, tapZones: true, volumeKeys: true,
    keepOn: true, hyphenate: true, brightness: -1, ttsRate: 1, ttsPitch: 1, autoSpeed: 3,
    locPerMin: 1,
}
let S = { ...DEFAULTS }
const THEMES = {
    day: { bg: '#ffffff', fg: '#1b1b1f', link: '#1a5fb4', label: 'Day' },
    sepia: { bg: '#f4ecd8', fg: '#5b4636', link: '#8a4b0f', label: 'Sepia' },
    night: { bg: '#1d1e22', fg: '#d7d7db', link: '#8ab4f8', label: 'Night' },
    amoled: { bg: '#000000', fg: '#c9c9cf', link: '#8ab4f8', label: 'Black' },
}
const FONTS = {
    publisher: ['Book', null],
    serif: ['Serif', '"Noto Serif", "Droid Serif", Georgia, serif'],
    sans: ['Sans', 'Roboto, "Noto Sans", system-ui, sans-serif'],
    mono: ['Mono', '"Droid Sans Mono", "Noto Sans Mono", monospace'],
}
let saveT
const saveSettings = () => { clearTimeout(saveT); saveT = setTimeout(() => send({ type: 'settings', settings: S }), 400) }

const bookCSS = () => {
    const t = THEMES[S.theme] ?? THEMES.day
    const dark = S.theme === 'night' || S.theme === 'amoled'
    const font = FONTS[S.font]?.[1]
    return `
    @namespace epub "http://www.idpf.org/2007/ops";
    html { color-scheme: ${dark ? 'dark' : 'light'}; font-size: ${S.size}% !important; }
    html, body { background: ${t.bg} !important; color: ${t.fg} !important; }
    ${S.theme !== 'day' ? `body *:not(a):not(img):not(svg):not(image):not(video) { color: inherit !important; background-color: transparent !important; }` : ''}
    a:link, a:visited { color: ${t.link} !important; }
    ${font ? `body, body p, body li, body div, body span, body blockquote, body td, body h1, body h2, body h3, body h4, body h5, body h6 { font-family: ${font} !important; }` : ''}
    p, li, blockquote, dd, div { line-height: ${S.spacing} !important; }
    p, li, blockquote, dd {
        text-align: ${S.align === 'justify' ? 'justify' : 'start'} !important;
        hyphens: ${S.hyphenate ? 'auto' : 'manual'}; -webkit-hyphens: ${S.hyphenate ? 'auto' : 'manual'};
        widows: 2; orphans: 2;
    }
    [align="left"] { text-align: left !important; } [align="right"] { text-align: right !important; }
    [align="center"], center { text-align: center !important; }
    pre { white-space: pre-wrap !important; }
    img, svg, video { max-width: 100%; height: auto; }
    ${dark ? 'img { filter: brightness(.88); }' : ''}
    ::selection { background: rgba(139, 124, 255, .38); }
    aside[epub|type~="endnote"], aside[epub|type~="footnote"], aside[epub|type~="note"], aside[epub|type~="rearnote"] { display: none; }`
}

// ---- state -----------------------------------------------------------------------------------
let view, book, init, lastLoc, isFixed = false, ephemeral = false
let marks = []          // {id, kind: 'bookmark'|'highlight', cfi, text, note, color, chapter, created}
let lastAct = Date.now()
const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 8)

const toast = (text, ms = 2200) => {
    const t = $('#toast')
    t.textContent = text
    t.hidden = false
    clearTimeout(toast.t)
    toast.t = setTimeout(() => t.hidden = true, ms)
}

const fmtLang = x => !x ? '' : typeof x === 'string' ? x : x[Object.keys(x)[0]] ?? ''
const fmtContrib = c => Array.isArray(c) ? c.map(fmtContrib).filter(Boolean).join(', ')
    : typeof c === 'string' ? c : fmtLang(c?.name)

// ---- receiving the book ----------------------------------------------------------------------
let chunks = [], waiting = 0
const H = {}
port.onMessage.addListener(m => { try { H[m.type]?.(m) } catch (e) { console.error('reader: ' + m.type, e) } })
port.onDisconnect.addListener(() => console.error('reader: port closed', browser.runtime.lastError))

H.init = m => {
    if (init) return
    init = m
    S = { ...DEFAULTS, ...(m.settings || {}) }
    marks = m.marks || []
    ephemeral = !!m.book.private
    H.insets({ top: m.insetTop })
    chunks = new Array(m.chunks)
    waiting = m.chunks
    applyChrome()
    $('#t-title').textContent = m.book.title || m.book.name
    $('#loading-text').textContent = `Opening ${m.book.title || m.book.name}…`
    if (!waiting) fail('This file is empty.')
}
const fromB64 = s => Uint8Array.fromBase64 ? Uint8Array.fromBase64(s) : Uint8Array.from(atob(s), c => c.charCodeAt(0))
H.chunk = m => {
    chunks[m.i] = fromB64(m.data)
    if (--waiting === 0) openBook().catch(e => { console.error(e); fail(String(e?.message || e)) })
}
H.error = m => fail(m.text)
let insetTop = 0
H.insets = m => {
    insetTop = Number(m.top) || 0
    document.documentElement.style.setProperty('--safe-top', `${insetTop}px`)
    // Android's navigation bar, when it shows with the reader's bars: the bottom toolbar sits above it.
    const topChanged = (Number(m.top) || 0) !== Number(document.documentElement.dataset.top ?? -1)
    document.documentElement.dataset.top = String(insetTop)
    if (m.bottom !== undefined) document.documentElement.style.setProperty('--safe-bottom', `${Number(m.bottom) || 0}px`)
    if (m.left !== undefined) document.documentElement.style.setProperty('--nav-left', `${Number(m.left) || 0}px`)
    if (m.right !== undefined) document.documentElement.style.setProperty('--nav-right', `${Number(m.right) || 0}px`)
    // Only a change at the top moves the text; the bottom bar alone needs no new layout.
    if (view && topChanged) applySettings()
}

const fail = text => {
    $('#loading').hidden = false
    $('#loading .spinner').hidden = true
    $('#loading-text').textContent = `Couldn't open this document. ${text}`
    // A way out, always (26 Nov 2026: a file that couldn't be read left a white page with no Close).
    if (!$('#fail-close')) {
        const b = document.createElement('button')
        b.id = 'fail-close'
        b.className = 'closebtn'
        b.style.margin = '18px auto 0'
        b.textContent = 'Close and go back to browsing'
        b.onclick = () => send({ type: 'exit' })
        $('#loading').appendChild(b)
    }
    send({ type: 'chrome', visible: true }) // Android's Back button shows too
}

async function openBook() {
    const size = chunks.reduce((a, c) => a + c.length, 0)
    const bytes = new Uint8Array(size)
    let o = 0
    for (const c of chunks) { bytes.set(c, o); o += c.length }
    chunks = []
    const { name, format, mime } = init.book
    view = document.createElement('foliate-view')
    $('#book').append(view)
    if (format === 'txt') await view.open(makeTextBook(bytes, name))
    else if (format === 'html') await view.open(makeHtmlBook(bytes, name))
    else await view.open(new File([bytes], name, { type: mime || '' }))
    book = view.book
    isFixed = view.isFixedLayout

    view.addEventListener('relocate', e => onRelocate(e.detail))
    view.addEventListener('load', e => onDocLoad(e.detail))
    view.addEventListener('create-overlay', e => {
        const { index } = e.detail
        for (const h of marks) if (h.kind === 'highlight')
            Promise.resolve(view.resolveNavigation(h.cfi)).then(r => {
                if (r?.index === index) view.addAnnotation({ value: h.cfi, color: h.color })
            }).catch(() => {})
    })
    view.addEventListener('draw-annotation', e => {
        const { draw, annotation } = e.detail
        draw(Overlayer.highlight, { color: annotation.color || '#f5d33b' })
    })
    view.addEventListener('show-annotation', e => { annoAt = Date.now(); openHighlight(e.detail.value) })
    view.addEventListener('external-link', e => { e.preventDefault(); send({ type: 'openUrl', url: e.detail.a.href }) })
    book.transformTarget?.addEventListener('data', ({ detail }) => {
        detail.data = Promise.resolve(detail.data).catch(() => '')
    })

    applySettings()
    const md = book.metadata ?? {}
    const title = fmtLang(md.title) || init.book.title || name
    $('#t-title').textContent = title
    $('#t-sub').textContent = fmtContrib(md.author)
    document.title = title

    const last = init.last
    const lastLocation = last?.cfi || (last?.fraction > 0 ? { fraction: last.fraction } : null)
    setTimeout(() => { $("#loading").hidden = true }, 8000)
    try { await view.init({ lastLocation, showTextStart: !lastLocation }) }
    catch (e) { console.warn(e); await view.init({ showTextStart: true }) }
    $('#loading').hidden = true
    sendMeta(title, fmtContrib(md.author), fmtLang(md.language)).catch(e => console.warn(e))
    // The bar with Close (back to the browser) shows for a few seconds on every open, so the way
    // out is seen (owner, 26 Nov 2026: "there is no feature to go back ... close the document and
    // start using the browser"). It hides by itself unless it is being used.
    setUI(true)
    const shownAt = uiChangedAt
    setTimeout(() => { if (document.body.classList.contains('ui') && uiChangedAt === shownAt && !sheetOpen()) setUI(false) }, 4000)
    if (!init.seenHint) { toast('Tap the middle of the page for the menu and Close. Tap the sides to turn pages.', 3500); send({ type: 'hintSeen' }) }
}

async function sendMeta(title, author, language) {
    let cover = null
    if (!init.book.hasCover && !ephemeral && init.book.id) {
        const blob = await Promise.resolve(book.getCover?.()).catch(() => null)
        if (blob) cover = await shrink(blob)
    }
    send({ type: 'meta', title, author, language, cover, sections: book.sections?.length ?? 0 })
}

async function shrink(blob) {
    try {
        const bmp = await createImageBitmap(blob)
        const w = 360, h = Math.round(bmp.height * w / bmp.width)
        const c = document.createElement('canvas')
        c.width = w; c.height = Math.min(h, 720)
        c.getContext('2d').drawImage(bmp, 0, 0, w, h)
        return c.toDataURL('image/jpeg', 0.82).split(',')[1]
    } catch (e) { return null }
}

// ---- display settings ------------------------------------------------------------------------
function applyChrome() {
    const b = document.body
    for (const k of Object.keys(THEMES)) b.classList.toggle('theme-' + k, S.theme === k)
    // PDFs get the theme by a colour filter; comic pages keep their colours.
    const tint = isFixed && init?.book?.format === 'pdf'
    b.classList.toggle('fxl-night', tint && (S.theme === 'night' || S.theme === 'amoled'))
    b.classList.toggle('fxl-sepia', tint && S.theme === 'sepia')
}

function applySettings() {
    applyChrome()
    const r = view?.renderer
    if (!r) return
    if (!isFixed) {
        r.setStyles?.(bookCSS())
        r.setAttribute('flow', S.flow)
        r.setAttribute('gap', `${S.margin}%`)
        r.setAttribute('margin', `${Math.max(S.flow === 'scrolled' ? 24 : 40, insetTop + 24)}px`)
        r.setAttribute('max-inline-size', '720px')
        r.setAttribute('max-column-count', S.twoPage ? '2' : '1')
        if (S.animated) r.setAttribute('animated', ''); else r.removeAttribute('animated')
    }
    send({ type: 'display', keepOn: S.keepOn, volumeKeys: S.volumeKeys, brightness: S.brightness })
}

// ---- moving around ---------------------------------------------------------------------------
const sheetOpen = () => !$('#sheet').hidden
function turn(dir) {
    lastAct = Date.now()
    clearSearchMarks()
    if (!view) return
    if (dir > 0) view.next(); else view.prev()
}
// Search hits stay outlined on the page you jumped to, until you move on.
let searchMarks = false
const clearSearchMarks = () => { if (searchMarks) { searchMarks = false; view?.clearSearch() } }
function tapSide(left) {
    clearSearchMarks()
    if (!view) return
    lastAct = Date.now()
    if (left) view.goLeft(); else view.goRight()
}
let uiChangedAt = 0
function setUI(on) {
    uiChangedAt++
    document.body.classList.toggle('ui', on)
    send({ type: 'chrome', visible: on })
}
const toggleUI = () => setUI(!document.body.classList.contains('ui'))

let annoAt = 0
function onDocLoad({ doc, index }) {
    doc.addEventListener('click', e => {
        if (e.defaultPrevented || e.button) return
        const sx = e.screenX
        setTimeout(() => {
            if (Date.now() - annoAt < 500) return
            const sel = doc.getSelection()
            if (sel && !sel.isCollapsed) return
            if (!$('#selbar').hidden) { hideSelbar(); return }
            const w = window.innerWidth
            const x = sx - (window.mozInnerScreenX ?? 0)
            if (document.body.classList.contains('ui')) { setUI(false); return }
            if (!S.tapZones || isFinite(x) === false) { toggleUI(); return }
            if (x < w * 0.3) tapSide(true)
            else if (x > w * 0.7) tapSide(false)
            else toggleUI()
        }, 30)
    })
    doc.addEventListener('keydown', e => {
        if (e.key === 'ArrowLeft') view.goLeft()
        else if (e.key === 'ArrowRight') view.goRight()
    })
    let selT
    doc.addEventListener('selectionchange', () => {
        clearTimeout(selT)
        selT = setTimeout(() => checkSelection(doc, index), 350)
    })
}

H.turn = m => { if (!sheetOpen()) turn(m.dir) }
H.back = () => {
    if (sheetOpen()) closeSheet()
    else if (!$('#selbar').hidden) { hideSelbar(); view?.deselect() }
    else if (document.body.classList.contains('ui')) setUI(false)
    else send({ type: 'exit' })
}

// ---- progress and time left ------------------------------------------------------------------
let progT, prevLoc = null, prevLocAt = 0
const fmtMin = m => m < 1 ? 'under a minute' : m < 60 ? `${Math.round(m)} min` : `${Math.floor(m / 60)} h ${Math.round(m % 60)} min`

function onRelocate(d) {
    lastLoc = d
    lastAct = Date.now()
    const { location, tocItem, pageItem, section } = d
    const fraction = Number.isFinite(d.fraction) ? d.fraction : 0
    $('#slider').value = fraction
    const pct = Math.round(fraction * 100)
    $('#p-pct').textContent = `${pct}%`
    let left = ''
    if (location?.total && !isFixed) {
        const now = Date.now()
        if (prevLoc != null && location.current > prevLoc && location.current - prevLoc <= 4) {
            const dt = (now - prevLocAt) / 60000
            if (dt > 0.08 && dt < 6) {
                const inst = (location.current - prevLoc) / dt
                S.locPerMin = Math.min(6, Math.max(0.25, S.locPerMin * 0.85 + inst * 0.15))
                saveSettings()
            }
        }
        prevLoc = location.current
        prevLocAt = now
        left = `${fmtMin((location.total - location.current) / S.locPerMin)} left`
    } else if (section?.total) left = `Page ${section.current + 1} of ${section.total}`
    $('#p-left').textContent = left
    const chapter = tocItem?.label?.trim() || ''
    $('#m-chapter').textContent = chapter
    $('#m-info').textContent = [pageItem ? `p. ${pageItem.label}` : '', `${pct}%`, left].filter(Boolean).join(' · ')
    $('#t-sub').textContent = chapter || fmtContrib(book?.metadata?.author)
    updateMarkButton()
    clearTimeout(progT)
    progT = setTimeout(() => {
        if (!ephemeral) send({ type: 'progress', cfi: d.cfi, fraction, chapter, loc: location?.current ?? 0, total: location?.total ?? 0 })
    }, 700)
}

$('#slider').addEventListener('change', e => {
    const f = parseFloat(e.target.value)
    if (view.getSectionFractions().length) view.goToFraction(f)
    else view.goTo(Math.min(book.sections.length - 1, Math.floor(f * book.sections.length)))
})

setInterval(() => {
    if (!ephemeral && view && document.visibilityState === 'visible' && Date.now() - lastAct < 180000) send({ type: 'time', ms: 30000 })
}, 30000)

// ---- bookmarks -------------------------------------------------------------------------------
function pageBounds() {
    const r = lastLoc?.range
    const idx = lastLoc?.section?.current
    if (!r || idx == null) return null
    const a = r.cloneRange(); a.collapse(true)
    const b = r.cloneRange(); b.collapse(false)
    return { start: view.getCFI(idx, a), end: view.getCFI(idx, b), text: r.toString() }
}
const inPage = (cfi, p) => { try { return CFI.compare(cfi, p.start) >= 0 && CFI.compare(cfi, p.end) <= 0 } catch { return false } }
function pageBookmark() {
    const p = pageBounds()
    return p ? marks.find(m => m.kind === 'bookmark' && inPage(m.cfi, p)) : null
}
function updateMarkButton() {
    const on = !!pageBookmark()
    const b = $('#b-mark')
    b.classList.toggle('on', on)
    setIcon(b, on ? 'bookmarked' : 'bookmark')
}
const saveMark = m => { if (!ephemeral) send({ type: 'mark.save', mark: m }) }
const deleteMark = m => {
    marks = marks.filter(x => x.id !== m.id)
    if (!ephemeral) send({ type: 'mark.delete', id: m.id })
}
$('#b-mark').onclick = () => {
    const existing = pageBookmark()
    if (existing) { deleteMark(existing); toast('Bookmark removed') }
    else {
        const p = pageBounds()
        if (!p) return
        const m = { id: uid(), kind: 'bookmark', cfi: p.start, text: p.text.trim().replace(/\s+/g, ' ').slice(0, 140), note: '', color: '', chapter: lastLoc?.tocItem?.label?.trim() || '', created: Date.now() }
        marks.push(m)
        saveMark(m)
        toast('Bookmarked')
    }
    updateMarkButton()
}

// ---- selection: highlight, note, copy, AI ------------------------------------------------------
let selection = null
function checkSelection(doc, index) {
    if (tts.on) return
    const sel = doc.getSelection()
    const text = sel?.toString() ?? ''
    if (!sel || sel.isCollapsed || !text.trim()) {
        if (selection?.doc === doc) hideSelbar()
        return
    }
    const range = sel.getRangeAt(0).cloneRange()
    selection = { doc, index, range, text }
    const bar = $('#selbar')
    let low = false
    try {
        const rect = range.getBoundingClientRect()
        const y = rect.bottom + ((doc.defaultView.mozInnerScreenY ?? 0) - (window.mozInnerScreenY ?? 0))
        low = y > window.innerHeight * 0.55
    } catch {}
    bar.classList.toggle('top', low)
    bar.hidden = false
}
function hideSelbar() { $('#selbar').hidden = true; selection = null }

function addHighlight(color) {
    if (!selection) return null
    const { index, range, text } = selection
    const cfi = view.getCFI(index, range)
    const m = { id: uid(), kind: 'highlight', cfi, text: text.trim().slice(0, 4000), note: '', color, chapter: lastLoc?.tocItem?.label?.trim() || '', created: Date.now() }
    marks.push(m)
    view.addAnnotation({ value: cfi, color })
    saveMark(m)
    return m
}

for (const dot of document.querySelectorAll('#selbar .dot')) {
    dot.style.background = dot.dataset.color
    dot.onclick = () => { addHighlight(dot.dataset.color); view.deselect(); hideSelbar() }
}
$('#selbar .acts').onclick = e => {
    const act = e.target.closest('button')?.dataset.act
    if (!act || !selection) return
    const text = selection.text.trim()
    const range = selection.range
    if (act === 'note') { const m = addHighlight('#f5d33b'); if (m) openHighlight(m.cfi, true) }
    else if (act === 'copy') { send({ type: 'copy', text }); toast('Copied') }
    else if (act === 'share') send({ type: 'share', text: `“${text}”\n— ${document.title}` })
    else if (act === 'search') openSearch(text.slice(0, 80))
    else if (act === 'speak') { hideSelbar(); view.deselect(); ttsStart(range); return }
    else openAi(act, text)
    view.deselect()
    hideSelbar()
}

function openHighlight(cfi, focusNote) {
    const m = marks.find(x => x.kind === 'highlight' && x.cfi === cfi)
    if (!m) return
    const body = openSheet('Highlight')
    body.innerHTML = `<div class="quote"></div>
        <div class="themes" id="h-colors"></div>
        <div class="label">Note</div><textarea id="h-note" placeholder="Write a note…"></textarea>
        <div class="row" style="margin-top:12px;flex-wrap:wrap;gap:8px">
          ${init.ai === false ? '' : '<button class="chipbtn" id="h-ai">✦ Explain</button>'}
          <button class="chipbtn" id="h-copy">Copy</button>
          <button class="chipbtn" id="h-del">Delete</button>
        </div>`
    body.querySelector('.quote').textContent = m.text
    const colors = body.querySelector('#h-colors')
    for (const c of ['#f5d33b', '#5fd38a', '#5aa9f5', '#f57ab0']) {
        const b = document.createElement('button')
        b.style.background = c
        b.classList.toggle('sel', c === m.color)
        b.setAttribute('aria-label', 'Colour')
        b.onclick = () => {
            m.color = c
            view.addAnnotation({ value: m.cfi, color: c })
            saveMark(m)
            for (const x of colors.children) x.classList.toggle('sel', x === b)
        }
        colors.append(b)
    }
    const note = body.querySelector('#h-note')
    note.value = m.note || ''
    let t
    note.oninput = () => { clearTimeout(t); t = setTimeout(() => { m.note = note.value; saveMark(m) }, 400) }
    if (init.ai !== false) body.querySelector('#h-ai').onclick = () => openAi('explain', m.text)
    body.querySelector('#h-copy').onclick = () => { send({ type: 'copy', text: m.text }); toast('Copied') }
    body.querySelector('#h-del').onclick = () => {
        view.deleteAnnotation({ value: m.cfi })
        deleteMark(m)
        closeSheet()
        toast('Highlight deleted')
    }
    if (focusNote) setTimeout(() => note.focus(), 200)
}

// ---- sheets ----------------------------------------------------------------------------------
function openSheet(title, tall = false) {
    $('#sheet-title').textContent = title
    $('#sheet').classList.toggle('tall', tall)
    $('#sheet').hidden = false
    $('#scrim').hidden = false
    const body = $('#sheet-body')
    body.replaceChildren()
    body.scrollTop = 0
    return body
}
function closeSheet() {
    $('#sheet').hidden = true
    $('#scrim').hidden = true
    onSheetClose?.()
    onSheetClose = null
}
let onSheetClose = null
$('#sheet-close').onclick = closeSheet
$('#scrim').onclick = closeSheet
const li = (html, onclick, cls = '') => {
    const el = document.createElement('li')
    if (cls) el.className = cls
    const b = document.createElement('button')
    b.innerHTML = html
    b.onclick = onclick
    el.append(b)
    return el
}
const esc = s => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]))

// Table of contents
$('#b-toc').onclick = () => {
    const body = openSheet('Contents', true)
    const toc = book?.toc ?? []
    if (!toc.length) { body.innerHTML = '<p class="empty">This book has no table of contents.</p>'; return }
    const cur = lastLoc?.tocItem?.href
    const ul = document.createElement('ul')
    ul.className = 'list'
    let curEl = null
    const add = (items, depth) => {
        for (const item of items) {
            const el = li(esc(item.label?.trim() || '—'), () => { closeSheet(); view.goTo(item.href) }, depth ? 'sub' : '')
            el.style.paddingInlineStart = `${depth * 16}px`
            if (item.href === cur) { el.classList.add('cur'); curEl = el }
            ul.append(el)
            if (item.subitems?.length) add(item.subitems, depth + 1)
        }
    }
    add(toc, 0)
    body.append(ul)
    curEl?.scrollIntoView({ block: 'center' })
}

// Search in book
$('#b-search').onclick = () => openSearch('')
function openSearch(q) {
    const body = openSheet('Search in book', true)
    body.innerHTML = `<form class="search-box"><input id="q" type="search" placeholder="Words to find" enterkeyhint="search"><button class="primary">Find</button></form><div id="results"></div>`
    const input = body.querySelector('#q')
    input.value = q
    body.querySelector('form').onsubmit = e => { e.preventDefault(); input.blur(); runSearch(input.value) }
    if (q) runSearch(q); else setTimeout(() => input.focus(), 150)
}
let searchGen = 0
async function runSearch(query) {
    query = query.trim()
    const out = $('#results')
    if (!query || !out) return
    const gen = ++searchGen
    out.innerHTML = '<p class="empty">Searching…</p>'
    const ul = document.createElement('ul')
    ul.className = 'list'
    let count = 0
    try {
        for await (const r of view.search({ query, matchCase: false, matchDiacritics: false, matchWholeWords: false })) {
            if (gen !== searchGen) return
            if (r === 'done') break
            if (r.progress != null) { if (!count) out.firstChild.textContent = `Searching… ${Math.round(r.progress * 100)}%`; continue }
            const items = r.subitems ?? [r]
            for (const it of items) {
                if (!it.cfi) continue
                count++
                const { pre = '', match = '', post = '' } = it.excerpt ?? {}
                ul.append(li(`<span class="ex">${esc(r.label ?? '')}</span>${esc(pre)}<mark class="q">${esc(match)}</mark>${esc(post)}`, () => { closeSheet(); searchMarks = true; view.goTo(it.cfi) }))
                if (count === 1) out.replaceChildren(ul)
            }
        }
    } catch (e) { console.error(e) }
    if (gen !== searchGen) return
    if (!count) out.innerHTML = `<p class="empty">No matches for “${esc(query)}”.</p>`
    else {
        const p = document.createElement('p')
        p.className = 'note'
        p.textContent = `${count} ${count === 1 ? 'match' : 'matches'}`
        out.prepend(p)
    }
}

// Bookmarks and highlights
$('#b-notes').onclick = () => openNotes('highlight')
function openNotes(tab) {
    const body = openSheet('Notes', true)
    const draw = () => {
        const list = marks.filter(m => m.kind === tab).sort((a, b) => compareCfi(a.cfi, b.cfi))
        body.innerHTML = `<div class="seg"><button data-t="highlight">Highlights</button><button data-t="bookmark">Bookmarks</button></div>`
        for (const b of body.querySelectorAll('.seg button')) {
            b.classList.toggle('sel', b.dataset.t === tab)
            b.onclick = () => { tab = b.dataset.t; draw() }
        }
        if (!list.length) {
            body.insertAdjacentHTML('beforeend', tab === 'bookmark'
                ? '<p class="empty">No bookmarks yet. Tap the bookmark at the top to keep your place.</p>'
                : '<p class="empty">No highlights yet. Select text and pick a colour.</p>')
        } else {
            const ul = document.createElement('ul')
            ul.className = 'list'
            for (const m of list) {
                const el = li(`<span class="ex">${m.color ? `<span class="swatch" style="background:${esc(m.color)}"></span>` : ''}${esc(m.chapter)}</span>${esc(m.text)}${m.note ? `<span class="ex">✎ ${esc(m.note)}</span>` : ''}`,
                    () => { closeSheet(); view.goTo(m.cfi) })
                const acts = document.createElement('div')
                acts.className = 'row-actions'
                const del = document.createElement('button')
                del.className = 'chipbtn'
                del.textContent = 'Delete'
                del.onclick = () => { if (m.kind === 'highlight') view.deleteAnnotation({ value: m.cfi }); deleteMark(m); draw(); updateMarkButton() }
                acts.append(del)
                if (m.kind === 'highlight') {
                    const ed = document.createElement('button')
                    ed.className = 'chipbtn'
                    ed.textContent = 'Edit'
                    ed.onclick = () => openHighlight(m.cfi, true)
                    acts.prepend(ed)
                }
                el.append(acts)
                ul.append(el)
            }
            body.append(ul)
        }
        if (marks.some(m => m.kind === 'highlight' || m.note)) {
            body.insertAdjacentHTML('beforeend', `<div class="row" style="margin-top:14px;gap:8px"><button class="chipbtn" id="ex-md">Export Markdown</button><button class="chipbtn" id="ex-html">Export HTML</button></div>`)
            body.querySelector('#ex-md').onclick = () => exportNotes('md')
            body.querySelector('#ex-html').onclick = () => exportNotes('html')
        }
    }
    draw()
}
const compareCfi = (a, b) => { try { return CFI.compare(a, b) } catch { return 0 } }

function exportNotes(kind) {
    const title = document.title
    const author = fmtContrib(book.metadata?.author)
    const list = marks.filter(m => m.kind === 'highlight' || (m.kind === 'bookmark' && m.note)).sort((a, b) => compareCfi(a.cfi, b.cfi))
    let content
    if (kind === 'md') {
        content = `# ${title}\n${author ? `\n*${author}*\n` : ''}\n` + list.map(m =>
            `${m.chapter ? `### ${m.chapter}\n\n` : ''}> ${m.text.replace(/\n+/g, '\n> ')}\n${m.note ? `\n${m.note}\n` : ''}`).join('\n') + '\n'
    } else {
        content = `<!DOCTYPE html><html><head><meta charset="utf-8"><title>${esc(title)} — notes</title>
<style>body{font:16px/1.6 Georgia,serif;max-width:720px;margin:2em auto;padding:0 1em}blockquote{margin:1em 0;padding:.2em 1em;border-left:4px solid #ccc}.n{color:#555}</style></head><body>
<h1>${esc(title)}</h1>${author ? `<p><em>${esc(author)}</em></p>` : ''}
${list.map(m => `${m.chapter ? `<h3>${esc(m.chapter)}</h3>` : ''}<blockquote style="border-color:${esc(m.color || '#ccc')}">${esc(m.text)}</blockquote>${m.note ? `<p class="n">${esc(m.note)}</p>` : ''}`).join('\n')}
</body></html>`
    }
    send({ type: 'export', name: `${title.replace(/[\\/:*?"<>|]+/g, ' ').slice(0, 60)} - notes.${kind}`, mime: kind === 'md' ? 'text/markdown' : 'text/html', content })
}

// Display settings
$('#b-style').onclick = openDisplay
function openDisplay() {
    const body = openSheet('Display', true)
    const fxl = isFixed
    body.innerHTML = `
      <div class="themes" id="d-theme"></div>
      ${fxl ? '<p class="note">This book has fixed pages (PDF or comic): text size and fonts follow the file. Pinch to zoom is not available yet; themes still apply.</p>' : `
      <div class="label"><span>Text size</span><span id="v-size"></span></div>
      <div class="stepper"><button data-k="size" data-d="-10">A−</button><input type="range" id="r-size" min="70" max="220" step="10"><button data-k="size" data-d="10">A+</button></div>
      <div class="label">Font</div><div class="seg" id="d-font"></div>
      <div class="label"><span>Line spacing</span><span id="v-spacing"></span></div>
      <div class="stepper"><button data-k="spacing" data-d="-0.1">−</button><input type="range" id="r-spacing" min="1" max="2.4" step="0.1"><button data-k="spacing" data-d="0.1">+</button></div>
      <div class="label"><span>Margins</span><span id="v-margin"></span></div>
      <div class="stepper"><button data-k="margin" data-d="-1">−</button><input type="range" id="r-margin" min="1" max="16" step="1"><button data-k="margin" data-d="1">+</button></div>
      <div class="label">Alignment</div><div class="seg" id="d-align"></div>
      <div class="label">Layout</div><div class="seg" id="d-flow"></div>`}
      <div class="label"><span>Brightness</span><span id="v-bright"></span></div>
      <div class="stepper"><button id="b-auto">Auto</button><input type="range" id="r-bright" min="0.02" max="1" step="0.02"></div>
      <div id="d-switches"></div>
      <p class="note">Slide up or down on the left edge of the page to change brightness while reading.</p>`
    const seg = (id, key, opts) => {
        const box = body.querySelector(id)
        if (!box) return
        for (const [v, label] of opts) {
            const b = document.createElement('button')
            b.textContent = label
            b.classList.toggle('sel', S[key] === v)
            b.onclick = () => { S[key] = v; for (const x of box.children) x.classList.toggle('sel', x === b); changed() }
            box.append(b)
        }
    }
    const themes = body.querySelector('#d-theme')
    for (const [k, t] of Object.entries(THEMES)) {
        const b = document.createElement('button')
        b.textContent = t.label
        b.style.background = t.bg
        b.style.color = t.fg
        b.classList.toggle('sel', S.theme === k)
        b.onclick = () => { S.theme = k; for (const x of themes.children) x.classList.toggle('sel', x === b); changed() }
        themes.append(b)
    }
    seg('#d-font', 'font', Object.entries(FONTS).map(([k, [l]]) => [k, l]))
    seg('#d-align', 'align', [['start', 'Left'], ['justify', 'Justified']])
    seg('#d-flow', 'flow', [['paginated', 'Pages'], ['scrolled', 'Scroll']])
    const labels = {
        size: v => `${v}%`, spacing: v => Number(v).toFixed(1), margin: v => `${v}%`,
    }
    const sync = () => {
        for (const k of ['size', 'spacing', 'margin']) {
            const r = body.querySelector(`#r-${k}`)
            if (!r) continue
            r.value = S[k]
            body.querySelector(`#v-${k}`).textContent = labels[k](S[k])
        }
        body.querySelector('#r-bright').value = S.brightness < 0 ? 0.5 : S.brightness
        body.querySelector('#v-bright').textContent = S.brightness < 0 ? 'Auto (phone)' : `${Math.round(S.brightness * 100)}%`
        body.querySelector('#b-auto').style.outline = S.brightness < 0 ? '2px solid var(--accent)' : 'none'
    }
    for (const k of ['size', 'spacing', 'margin']) {
        const r = body.querySelector(`#r-${k}`)
        if (r) r.oninput = () => { S[k] = Number(r.value); sync(); changed() }
    }
    for (const b of body.querySelectorAll('.stepper button[data-k]')) {
        b.onclick = () => {
            const k = b.dataset.k
            const r = body.querySelector(`#r-${k}`)
            const v = Math.round((S[k] + Number(b.dataset.d)) * 10) / 10
            S[k] = Math.min(Number(r.max), Math.max(Number(r.min), v))
            sync(); changed()
        }
    }
    body.querySelector('#r-bright').oninput = e => { S.brightness = Number(e.target.value); sync(); changed() }
    body.querySelector('#b-auto').onclick = () => { S.brightness = -1; sync(); changed() }
    const sw = body.querySelector('#d-switches')
    const switches = [
        ['twoPage', 'Two pages side by side in landscape'],
        ['animated', 'Page-turn animation'],
        ['tapZones', 'Tap the sides to turn pages'],
        ['volumeKeys', 'Volume keys turn pages'],
        ['keepOn', 'Keep the screen on'],
        ['hyphenate', 'Hyphenation'],
    ].filter(([k]) => !fxl || ['tapZones', 'volumeKeys', 'keepOn'].includes(k))
    for (const [k, label] of switches) {
        const row = document.createElement('label')
        row.className = 'switch'
        row.innerHTML = `<span>${label}</span><input type="checkbox">`
        const input = row.querySelector('input')
        input.checked = !!S[k]
        input.onchange = () => { S[k] = input.checked; changed() }
        sw.append(row)
    }
    sync()
}
let applyT
function changed() {
    saveSettings()
    clearTimeout(applyT)
    applyT = setTimeout(applySettings, 120)
}

// More menu
$('#b-more').onclick = () => {
    const body = openSheet('More')
    const items = [
        ...(init.ai === false ? [] : [['ai', 'Summarize this chapter', () => summarizeChapter()]]),
        ['scroll', autoTimer ? 'Stop auto-scroll' : 'Auto-scroll', () => { closeSheet(); toggleAuto() }],
        ['start', 'Go to the beginning', () => { closeSheet(); view.goToTextStart?.() ?? view.goTo(0) }],
        ['info', 'About this book', () => showInfo()],
    ]
    if (init.book.canSave) items.push(['save', 'Save for offline reading', () => { closeSheet(); send({ type: 'saveOffline' }) }])
    if (!ephemeral) items.push(['library', 'Library', () => send({ type: 'library' })])
    body.innerHTML = '<div class="menu-grid"></div>'
    const grid = body.querySelector('.menu-grid')
    for (const [icon, label, fn] of items) {
        const b = document.createElement('button')
        b.innerHTML = `${svg(icon)}<span>${esc(label)}</span>`
        b.onclick = fn
        grid.append(b)
    }
}
function showInfo() {
    const md = book.metadata ?? {}
    const body = openSheet('About this book')
    const rows = [
        ['Title', fmtLang(md.title)], ['Author', fmtContrib(md.author)], ['Publisher', fmtContrib(md.publisher)],
        ['Language', fmtLang(md.language)], ['Published', md.published], ['File', init.book.name],
        ['Read', `${Math.round((lastLoc?.fraction ?? 0) * 100)}%`],
    ].filter(([, v]) => v)
    body.innerHTML = `<ul class="list">${rows.map(([k, v]) => `<li><div class="item"><span class="ex">${esc(k)}</span>${esc(v)}</div></li>`).join('')}</ul>`
    if (md.description) {
        const d = document.createElement('p')
        d.className = 'note'
        d.textContent = new DOMParser().parseFromString(md.description, 'text/html').body.textContent
        body.append(d)
    }
}

// ---- Dhaal AI (on the phone) -----------------------------------------------------------------
let aiReq = 0
const AI_TITLES = { explain: 'Explain', define: 'Define', translate: 'Translate', chapter: 'Chapter summary' }
function openAi(task, text) {
    const body = openSheet(`✦ ${AI_TITLES[task] ?? 'Dhaal AI'}`, task === 'chapter')
    body.innerHTML = `<div class="quote"></div><div class="ai-out" id="ai-out">Thinking…</div><p class="note">Dhaal AI runs on this phone. The text is not sent anywhere.</p>`
    body.querySelector('.quote').textContent = task === 'chapter' ? (lastLoc?.tocItem?.label?.trim() || 'This chapter') : text
    if (task === 'translate') {
        const row = document.createElement('div')
        row.className = 'seg'
        for (const [lang, label] of [['English', 'English'], ['Hindi', 'हिंदी'], ['Punjabi', 'ਪੰਜਾਬੀ']]) {
            const b = document.createElement('button')
            b.textContent = label
            b.onclick = () => { for (const x of row.children) x.classList.toggle('sel', x === b); ask(lang) }
            row.append(b)
        }
        body.querySelector('.quote').after(row)
        row.children[0].classList.add('sel')
    }
    const ask = lang => {
        body.querySelector('#ai-out').textContent = 'Thinking…'
        send({ type: 'ai', req: ++aiReq, task, text: text.slice(0, 7000), lang: lang || '', title: document.title })
    }
    ask(task === 'translate' ? 'English' : '')
    onSheetClose = () => { aiReq++; send({ type: 'ai.cancel' }) }
}
H.aiText = m => {
    if (m.req !== aiReq) return
    const out = $('#ai-out')
    if (out) out.textContent = m.text || (m.done ? '' : 'Thinking…')
}
function summarizeChapter() {
    const doc = view.renderer.getContents()[0]?.doc
    const text = (doc?.body?.innerText ?? '').replace(/\s+/g, ' ').trim()
    if (!text) { toast('No text on this page to summarize'); return }
    openAi('chapter', text)
}

// ---- auto-scroll -----------------------------------------------------------------------------
let autoTimer = null, autoBar = null
function toggleAuto() {
    if (autoTimer) { clearInterval(autoTimer); autoTimer = null; autoBar?.remove(); autoBar = null; return }
    setUI(false)
    const tick = () => {
        if (sheetOpen()) return
        if (S.flow === 'scrolled' && !isFixed) view.next(S.autoSpeed * 2)
        else if (Date.now() - autoLast > (26 - S.autoSpeed * 2) * 1000) { autoLast = Date.now(); view.next() }
    }
    let autoLast = Date.now()
    autoTimer = setInterval(tick, S.flow === 'scrolled' && !isFixed ? 120 : 500)
    autoBar = document.createElement('div')
    autoBar.id = 'ttsbar'
    autoBar.innerHTML = `<span style="padding:0 10px;font-weight:600">Auto-scroll</span><button class="pill" id="as-slow">−</button><span id="as-v" style="min-width:24px;text-align:center"></span><button class="pill" id="as-fast">+</button><button class="icon" id="as-stop">${svg('close')}</button>`
    document.body.append(autoBar)
    const show = () => autoBar.querySelector('#as-v').textContent = S.autoSpeed
    show()
    autoBar.querySelector('#as-slow').onclick = () => { S.autoSpeed = Math.max(1, S.autoSpeed - 1); show(); saveSettings() }
    autoBar.querySelector('#as-fast').onclick = () => { S.autoSpeed = Math.min(10, S.autoSpeed + 1); show(); saveSettings() }
    autoBar.querySelector('#as-stop').onclick = toggleAuto
    toast(S.flow === 'scrolled' ? 'Scrolling…' : 'Turning pages by themselves. Use Scroll layout for smooth scrolling.')
}

// ---- read aloud (Android text-to-speech) -----------------------------------------------------
const tts = { on: false, playing: false, gen: 0, sleepChapter: false }
const RATES = [0.8, 1, 1.2, 1.5, 2]
const SLEEPS = [[0, 'Sleep'], [15, '15 min'], [30, '30 min'], [60, '60 min'], ['chapter', 'Chapter end']]
let sleepIdx = 0

function ttsHighlight(range) {
    const c = view.renderer.getContents()[0]
    try {
        c?.overlayer?.remove('tts')
        c?.overlayer?.add('tts', range, Overlayer.highlight, { color: '#8b7cff' })
        view.renderer.scrollToAnchor?.(range)
    } catch (e) { console.warn(e) }
}
function ttsClear() {
    try { view.renderer.getContents()[0]?.overlayer?.remove('tts') } catch {}
}
function ssmlItems(str) {
    const doc = new DOMParser().parseFromString(str, 'application/xml')
    const lang = doc.documentElement.getAttributeNS('http://www.w3.org/XML/1998/namespace', 'lang') || fmtLang(book.metadata?.language) || ''
    const items = []
    let cur = { mark: null, text: '' }
    const walk = n => {
        for (const c of n.childNodes) {
            if (c.nodeType === 3 || c.nodeType === 4) cur.text += c.textContent
            else if (c.nodeType === 1) {
                if (c.localName === 'mark') {
                    if (cur.text.trim()) items.push(cur)
                    cur = { mark: c.getAttribute('name'), text: '' }
                } else if (c.localName === 'break') cur.text += ' '
                else walk(c)
            }
        }
    }
    walk(doc.documentElement)
    if (cur.text.trim()) items.push(cur)
    return { lang, items: items.map(i => ({ mark: i.mark, text: i.text.replace(/\s+/g, ' ').trim() })).filter(i => i.text) }
}
async function ttsSpeak(ssml, depth = 0) {
    if (!tts.on) return
    if (depth > 40) { ttsStop(); return }
    if (!ssml) {
        // End of this section: on to the next one.
        if (tts.sleepChapter) { ttsStop(); toast('Sleep timer: stopped at the end of the chapter'); return }
        const before = view.renderer.getContents()[0]?.index
        await view.renderer.nextSection?.()
        const after = view.renderer.getContents()[0]?.index
        if (after == null || after === before) { ttsStop(); toast('The end of the book'); return }
        await view.initTTS('sentence', ttsHighlight)
        return ttsSpeak(view.tts.start(), depth + 1)
    }
    const { lang, items } = ssmlItems(ssml)
    if (!items.length) return ttsSpeak(view.tts.next(), depth + 1)
    tts.playing = true
    $('#tts-play').setAttribute('aria-label', 'Pause')
    setIcon($('#tts-play'), 'pause')
    send({ type: 'tts.speak', gen: ++tts.gen, lang, items, rate: S.ttsRate, pitch: S.ttsPitch })
}
async function ttsStart(fromRange) {
    if (!view) return
    try {
        await view.initTTS('sentence', ttsHighlight)
    } catch (e) { toast('Read aloud is not available for this book'); return }
    tts.on = true
    $('#ttsbar').hidden = false
    $('#tts-rate').textContent = `${S.ttsRate}×`
    send({ type: 'keepOn', on: true })
    let start = fromRange
    if (!start && lastLoc?.range) { start = lastLoc.range.cloneRange(); start.collapse(true) }
    let ssml = null
    try { ssml = start ? view.tts.from(start) : view.tts.start() } catch (e) { ssml = view.tts.start() }
    ttsSpeak(ssml)
}
function ttsPause() {
    tts.playing = false
    tts.gen++
    send({ type: 'tts.stop', paused: true })
    $('#tts-play').setAttribute('aria-label', 'Play')
    setIcon($('#tts-play'), 'play')
}
function ttsStop() {
    tts.on = false
    tts.playing = false
    tts.gen++
    tts.sleepChapter = false
    sleepIdx = 0
    $('#tts-sleep').textContent = 'Sleep'
    send({ type: 'tts.stop' })
    send({ type: 'tts.sleep', minutes: 0 })
    send({ type: 'keepOn', on: S.keepOn })
    $('#ttsbar').hidden = true
    ttsClear()
}
H['tts.mark'] = m => { if (m.gen === tts.gen) view.tts?.setMark(m.mark) }
H['tts.done'] = m => { if (m.gen === tts.gen && tts.on && tts.playing) ttsSpeak(view.tts.next()) }
// The notification, the lock screen and headphone buttons.
H['tts.control'] = m => {
    if (!tts.on) return
    if (m.do === 'stop') ttsStop()
    else if (m.do === 'next' || m.do === 'prev') $(`#tts-${m.do}`).click()
    else if (tts.playing !== (m.do === 'play')) $('#tts-play').click()
}
H['tts.stopped'] = m => { if (tts.on) { ttsStop(); if (m.why) toast(m.why) } }
$('#b-tts').onclick = () => { setUI(false); tts.on ? ttsStop() : ttsStart() }
$('#tts-play').onclick = () => tts.playing ? ttsPause() : (tts.on = true, ttsSpeak(view.tts.resume()))
$('#tts-next').onclick = () => { ttsPause(); tts.on = true; ttsSpeak(view.tts.next()) }
$('#tts-prev').onclick = () => { ttsPause(); tts.on = true; ttsSpeak(view.tts.prev()) }
$('#tts-stop').onclick = ttsStop
$('#tts-rate').onclick = () => {
    S.ttsRate = RATES[(RATES.indexOf(S.ttsRate) + 1) % RATES.length]
    $('#tts-rate').textContent = `${S.ttsRate}×`
    saveSettings()
    if (tts.playing) { ttsPause(); tts.on = true; ttsSpeak(view.tts.resume()) }
}
$('#tts-sleep').onclick = () => {
    sleepIdx = (sleepIdx + 1) % SLEEPS.length
    const [v, label] = SLEEPS[sleepIdx]
    $('#tts-sleep').textContent = label
    tts.sleepChapter = v === 'chapter'
    send({ type: 'tts.sleep', minutes: typeof v === 'number' ? v : 0 })
    if (v) toast(v === 'chapter' ? 'Stops at the end of this chapter' : `Stops in ${v} minutes`)
}

// ---- brightness on the left edge ------------------------------------------------------------
{
    const edge = $('#edge'), pop = $('#bright-pop')
    let y0 = null, b0 = 0.5, moved = false, lastSend = 0
    edge.addEventListener('pointerdown', e => {
        y0 = e.clientY; moved = false
        b0 = S.brightness < 0 ? (init?.systemBrightness ?? 0.5) : S.brightness
        edge.setPointerCapture(e.pointerId)
    })
    edge.addEventListener('pointermove', e => {
        if (y0 == null) return
        const dy = y0 - e.clientY
        if (Math.abs(dy) > 8) moved = true
        if (!moved) return
        S.brightness = Math.min(1, Math.max(0.02, b0 + dy / (window.innerHeight * 0.6)))
        pop.hidden = false
        pop.textContent = `☀ ${Math.round(S.brightness * 100)}%`
        if (Date.now() - lastSend > 40) { lastSend = Date.now(); send({ type: 'brightness', value: S.brightness }) }
    })
    const end = () => {
        if (y0 == null) return
        y0 = null
        if (moved) { send({ type: 'brightness', value: S.brightness }); saveSettings(); setTimeout(() => pop.hidden = true, 700) }
        else if (S.tapZones) tapSide(true)
    }
    edge.addEventListener('pointerup', end)
    edge.addEventListener('pointercancel', end)
}

$('#b-back').onclick = () => send({ type: 'exit' })
H.saved = m => { init.book.canSave = false; toast(m.text || 'Saved to your library') }
H.toast = m => toast(m.text)

// The app may not be listening yet right after the extension starts: say hello until it answers.
send({ type: 'hello' })
const helloT = setInterval(() => { if (init) clearInterval(helloT); else send({ type: 'hello' }) }, 1200)
