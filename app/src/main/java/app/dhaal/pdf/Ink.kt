package app.dhaal.pdf

import kotlin.math.max

/** A signature's ink: [px] in ARGB, [w] wide and [h] high. */
class Ink(val px: IntArray, val w: Int, val h: Int)

/**
 * The ink of a signature photographed on paper, without the paper, in the colour [rgb]. What is ink is
 * told from the paper right around it, so a shadow over the sheet or a yellow lamp makes no difference.
 * Null when there is no writing to find (a plain wall, a portrait).
 */
fun inkOf(photo: IntArray, w: Int, h: Int, rgb: Int): Ink? {
    if (w < 16 || h < 16) return null
    val light = IntArray(w * h) { i -> val c = photo[i]; ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10 }
    // How light the paper is around each place: sums over any box in one step.
    val sums = LongArray((w + 1) * (h + 1))
    for (y in 0 until h) {
        var row = 0L
        for (x in 0 until w) { row += light[y * w + x]; sums[(y + 1) * (w + 1) + x + 1] = sums[y * (w + 1) + x + 1] + row }
    }
    val r = max(w, h) / 14
    val dark = IntArray(w * h) // 0 = paper, 255 = surely ink
    for (y in 0 until h) for (x in 0 until w) {
        val x0 = max(0, x - r); val x1 = minOf(w, x + r + 1); val y0 = max(0, y - r); val y1 = minOf(h, y + r + 1)
        val mean = (sums[y1 * (w + 1) + x1] - sums[y0 * (w + 1) + x1] - sums[y1 * (w + 1) + x0] + sums[y0 * (w + 1) + x0]).toFloat() / ((x1 - x0) * (y1 - y0))
        dark[y * w + x] = (((1 - light[y * w + x] / max(mean, 1f)) - 0.14f) / 0.22f * 255).toInt().coerceIn(0, 255)
    }
    // Ink in one piece: specks are dust, and what runs off the photo is the table or the sheet's edge.
    val keep = BooleanArray(w * h); val seen = BooleanArray(w * h); val todo = IntArray(w * h)
    val least = max(8, w * h / 40_000)
    var count = 0
    for (first in dark.indices) {
        if (seen[first] || dark[first] < STRONG) continue
        var n = 0; var end = 0; var out = false
        todo[end++] = first; seen[first] = true
        while (n < end) {
            val i = todo[n++]; val x = i % w; val y = i / w
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) out = true
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx; val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (!seen[j] && dark[j] >= STRONG) { seen[j] = true; todo[end++] = j }
            }
        }
        if (!out && end >= least) { count += end; for (k in 0 until end) keep[todo[k]] = true }
    }
    if (count < w * h / 2_500 || count > w * h * 3 / 10) return null
    var left = w; var right = -1; var top = h; var bottom = -1
    for (i in keep.indices) if (keep[i]) { val x = i % w; val y = i / w; left = minOf(left, x); right = max(right, x); top = minOf(top, y); bottom = max(bottom, y) }
    left = max(0, left - 3); top = max(0, top - 3); right = minOf(w - 1, right + 3); bottom = minOf(h - 1, bottom + 3)
    val iw = right - left + 1; val ih = bottom - top + 1
    fun near(x: Int, y: Int): Boolean { // the soft edge of a line belongs to it
        for (dy in -2..2) for (dx in -2..2) { val nx = x + dx; val ny = y + dy; if (nx in 0 until w && ny in 0 until h && keep[ny * w + nx]) return true }
        return false
    }
    return Ink(IntArray(iw * ih) { i -> val x = left + i % iw; val y = top + i / iw; val a = dark[y * w + x]; if (a > 0 && near(x, y)) (a shl 24) or (rgb and 0xFFFFFF) else 0 }, iw, ih)
}

private const val STRONG = 110

/** The page numbers in what was typed, from 0: "1-3, 8" of 10 pages is 0, 1, 2, 7. Null when it isn't a list of pages. */
fun pageList(typed: String, pages: Int): List<Int>? {
    val out = LinkedHashSet<Int>()
    for (part in typed.split(',', ';', ' ', '\n').filter { it.isNotBlank() }) {
        val ends = part.split('-', '–', '—').map { it.trim().toIntOrNull() ?: return null }
        if (ends.size > 2 || ends.any { it !in 1..pages }) return null
        val (a, b) = ends.first() to ends.last()
        (if (a <= b) a..b else a downTo b).forEach { out += it - 1 }
    }
    return out.toList().ifEmpty { null }
}
