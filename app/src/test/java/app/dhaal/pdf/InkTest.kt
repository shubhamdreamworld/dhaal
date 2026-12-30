package app.dhaal.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkTest {
    private val w = 400
    private val h = 240

    /** Paper that gets darker to the right, as under a hand's shadow, with a little noise. */
    private fun paper() = IntArray(w * h) { i -> val v = 235 - (i % w) / 4 + (i * 7919 % 7); rgb(v, v, v - 12) }
    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
    private fun IntArray.box(x: Int, y: Int, bw: Int, bh: Int, c: Int = rgb(30, 40, 110)) = apply { for (yy in y until y + bh) for (xx in x until x + bw) this[yy * w + xx] = c }
    private fun Ink.at(x: Int, y: Int) = px[y * w + x] ushr 24

    @Test fun `finds the ink and leaves the paper out`() {
        val ink = inkOf(paper().box(100, 100, 180, 5).box(150, 60, 5, 90), w, h, 0x10204A)!!
        assertEquals(180 + 6, ink.w); assertEquals(90 + 6, ink.h)
        assertEquals(255, ink.at(60, 45)); assertEquals(0x10204A, ink.px[45 * ink.w + 60] and 0xFFFFFF)
        assertEquals(0, ink.at(120, 10))
    }

    @Test fun `a dot belongs to the signature, dust does not`() {
        val ink = inkOf(paper().box(100, 120, 150, 5).box(120, 90, 7, 7).box(300, 30, 2, 2), w, h, 0)!!
        assertEquals(150 + 6, ink.w)
        assertTrue(ink.at(3 + 23, 3 + 3) > 200)
    }

    @Test fun `the edge of the sheet is not ink`() {
        val ink = inkOf(paper().box(0, 0, w, 25, rgb(60, 40, 30)).box(120, 120, 140, 6), w, h, 0)!!
        assertEquals(140 + 6, ink.w); assertEquals(6 + 6, ink.h)
    }

    @Test fun `nothing written gives nothing`() {
        assertNull(inkOf(paper(), w, h, 0))
        assertNull(inkOf(IntArray(9), 3, 3, 0))
        assertNotNull(inkOf(paper().box(100, 100, 180, 5), w, h, 0))
    }

    @Test fun `page numbers as people type them`() {
        assertEquals(listOf(0, 1, 2, 7), pageList("1-3, 8", 10))
        assertEquals(listOf(4, 3, 2), pageList("5-3", 10))
        assertEquals(listOf(0, 9), pageList(" 1 10 1 ", 10))
        assertNull(pageList("0-2", 10)); assertNull(pageList("11", 10)); assertNull(pageList("two", 10)); assertNull(pageList("", 10)); assertNull(pageList("1-2-3", 10))
    }
}
