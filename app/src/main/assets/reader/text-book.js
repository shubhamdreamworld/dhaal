// Books foliate-js does not open itself: plain text (.txt) and single HTML pages (Reader view
// articles, saved pages). Both become a foliate "book" object (sections + toc), so they get the
// same paging, themes, search, highlights and read-aloud as an EPUB.

const esc = s => s.replace(/[&<>"]/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]))

const page = (title, body, lang = "", dir = "") => `<!DOCTYPE html>
<html lang="${esc(lang)}" dir="${esc(dir)}"><head><meta charset="utf-8"><title>${esc(title)}</title>
<style>img,video,svg{max-width:100%;height:auto} figure{margin:1em 0} pre{white-space:pre-wrap}
.dhaal-byline{opacity:.7;font-style:italic} h1.dhaal-title{line-height:1.25}</style>
</head><body>${body}</body></html>`

const decode = bytes => {
    try { return new TextDecoder("utf-8", { fatal: true }).decode(bytes) }
    catch { return new TextDecoder("windows-1252").decode(bytes) }
}

const makeSections = (parts, urls) => parts.map(({ html }, index) => {
    const blob = new Blob([html], { type: "text/html" })
    const url = URL.createObjectURL(blob)
    urls.push(url)
    return {
        id: index,
        load: () => url,
        createDocument: () => new DOMParser().parseFromString(html, "text/html"),
        size: blob.size,
        linear: "yes",
    }
})

const finish = (book, sections, toc, urls) => {
    book.sections = sections
    book.toc = toc
    book.resolveHref = href => {
        const [a, b] = String(href).split("#")
        const index = a ? Number(a) : 0
        return { index, anchor: doc => (b ? doc.getElementById(b) : null) ?? doc.body }
    }
    book.splitTOCHref = href => {
        const [a, b] = String(href).split("#")
        return [Number(a || 0), b ?? null]
    }
    book.getTOCFragment = (doc, id) => (id ? doc.getElementById(id) : null) ?? doc.body
    book.isExternal = uri => /^\w+:/i.test(uri)
    book.getCover = () => null
    book.destroy = () => urls.forEach(u => URL.revokeObjectURL(u))
    return book
}

/** Lines wrapped at ~70 letters (as in Project Gutenberg files) flow again; short lines (verse, lists) keep their breaks. */
const paragraph = p => {
    const lines = p.split("\n")
    const long = lines.filter(l => l.trim().length > 45).length
    return lines.length > 1 && long >= lines.length / 2
        ? esc(lines.map(l => l.trim()).join(" "))
        : esc(p).replace(/\n/g, "<br>")
}

const CHAPTER =/^\s{0,8}((chapter|book|part|section|act|letter|canto|stave)\s+([0-9]+|[ivxlcdm]+|[a-z-]+)\b.*|(chapitre|kapitel|capítulo|capitolo|अध्याय|ਅਧਿਆਇ)\s*.*|[IVXLC]{1,7}\.?\s*)$/i

/** A .txt file: chapters by their headings (or every ~40 000 letters), paragraphs by blank lines. */
export const makeTextBook = (bytes, name) => {
    const text = decode(bytes).replace(/\r\n?/g, "\n").replace(/^﻿/, "")
    const lines = text.split("\n")
    // Chapter starts: a heading-like line with a blank line before it.
    const starts = []
    for (let i = 0; i < lines.length; i++) {
        const l = lines[i]
        if (l.trim().length && l.trim().length < 70 && CHAPTER.test(l) && (i === 0 || !lines[i - 1].trim())) starts.push(i)
    }
    let chunks = []
    if (starts.length >= 2) {
        if (starts[0] > 0) chunks.push({ title: "Start", lines: lines.slice(0, starts[0]) })
        starts.forEach((s, k) => {
            const body = lines.slice(s + 1, starts[k + 1] ?? lines.length)
            // A "chapter" with almost no text is a table of contents line: it stays in the part before.
            const prev = chunks[chunks.length - 1]
            if (prev && k < starts.length - 1 && body.join("").replace(/\s+/g, "").length < 500) prev.lines.push(lines[s], ...body)
            else {
                // "CHAPTER I." followed by its name on the next line: one title.
                let title = lines[s].trim()
                const i = body.findIndex(l => l.trim())
                if (title.length < 16 && i >= 0 && i < 3 && body[i].trim().length < 60 && !/[.,;:]$/.test(body[i].trim()) && !body[i + 1]?.trim()) {
                    title = `${title} ${body[i].trim()}`
                    body.splice(0, i + 1)
                }
                chunks.push({ title, lines: body, heading: true })
            }
        })
    } else {
        let cur = [], size = 0, n = 1
        for (const l of lines) {
            cur.push(l); size += l.length + 1
            if (size > 40000 && !l.trim()) { chunks.push({ title: `Part ${n++}`, lines: cur }); cur = []; size = 0 }
        }
        if (cur.length) chunks.push({ title: `Part ${n}`, lines: cur })
    }
    const blankParas = /\n\s*\n/.test(text)
    const parts = chunks.map(({ title, lines, heading }) => {
        const body = lines.join("\n")
        const paras = (blankParas ? body.split(/\n\s*\n/) : body.split("\n"))
            .map(p => p.trim()).filter(Boolean)
            .map(p => `<p>${paragraph(p)}</p>`).join("\n")
        return { html: page(title, (heading ? `<h2>${esc(title)}</h2>` : "") + paras) }
    })
    const urls = []
    // Project Gutenberg files name the book and author near the top.
    const head = lines.slice(0, 80)
    const field = k => head.find(l => l.startsWith(`${k}:`))?.slice(k.length + 1).trim()
    const book = {
        metadata: { title: field("Title") || name.replace(/\.txt$/i, "").replace(/[_-]+/g, " "), author: field("Author") || "" },
        dir: "ltr",
    }
    const toc = chunks.map(({ title }, i) => ({ label: title, href: `${i}` }))
    return finish(book, makeSections(parts, urls), toc, urls)
}

/** One HTML page (a Reader view article): the headings make the table of contents. */
export const makeHtmlBook = (bytes, name) => {
    const html = decode(bytes)
    const doc = new DOMParser().parseFromString(html, "text/html")
    const meta = n => doc.querySelector(`meta[name="${n}"]`)?.getAttribute("content") ?? ""
    const title = doc.title || name
    const toc = []
    let n = 0
    for (const h of doc.body.querySelectorAll("h1, h2, h3")) {
        if (!h.id) h.id = `dhaal-h${n++}`
        const label = h.textContent.trim()
        if (label) toc.push({ label, href: `0#${h.id}` })
    }
    const lang = doc.documentElement.lang || ""
    const dir = doc.documentElement.dir || ""
    const out = page(title, doc.body.innerHTML, lang, dir)
    const urls = []
    const book = {
        metadata: { title, author: meta("author"), language: lang, publisher: meta("site") },
        dir: dir || "ltr",
    }
    return finish(book, makeSections([{ html: out }], urls), toc.length ? toc : [{ label: title, href: "0" }], urls)
}
