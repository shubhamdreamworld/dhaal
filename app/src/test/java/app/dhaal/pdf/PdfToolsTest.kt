package app.dhaal.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The tools that need no Android graphics; each page is told apart by its width (100, 101, 102…). */
class PdfToolsTest {
    @get:Rule val dir = TemporaryFolder()
    private val out get() = File(dir.root, "out-${System.nanoTime()}.pdf")

    private fun make(pages: Int, from: Int = 100, protect: ((PDDocument) -> Unit)? = null): File = out.also { f ->
        PDDocument().use { d -> repeat(pages) { d.addPage(PDPage(PDRectangle(from + it.toFloat(), 200f))) }; protect?.invoke(d); d.save(f) }
    }
    private fun widths(f: File, pw: String = "") = PDDocument.load(f, pw).use { d -> d.pages.map { it.mediaBox.width.toInt() } }
    private fun turns(f: File) = PDDocument.load(f).use { d -> d.pages.map { it.rotation } }
    private fun problem(block: () -> Unit): String { try { block() } catch (e: PdfProblem) { return e.message!! }; fail("should have refused"); return "" }

    @Test fun reordersTurnsAndDeletes() {
        val o = out
        PdfTools.arrange(make(4), null, listOf(PagePick(3), PagePick(0, 90), PagePick(2, 270)), o)
        assertEquals(listOf(103, 100, 102), widths(o))
        assertEquals(listOf(0, 90, 270), turns(o))
        val again = out
        PdfTools.arrange(o, null, listOf(PagePick(1, 270)), again) // turned back
        assertEquals(listOf(0), turns(again))
        assertTrue(problem { PdfTools.arrange(o, null, emptyList(), out) }.contains("at least one page"))
    }

    @Test fun rotationFromAParentStaysWithThePage() {
        val f = out
        PDDocument().use { d ->
            repeat(2) { d.addPage(PDPage(PDRectangle(100f + it, 200f)).apply { cosObject.removeItem(com.tom_roush.pdfbox.cos.COSName.ROTATE) }) }
            d.documentCatalog.pages.cosObject.setInt(com.tom_roush.pdfbox.cos.COSName.ROTATE, 90); d.save(f)
        }
        val o = out
        PdfTools.arrange(f, null, listOf(PagePick(1), PagePick(0)), o)
        assertEquals(listOf(90, 90), turns(o))
    }

    @Test fun splitsAndJoins() {
        val parts = PdfTools.split(make(5), null, 2) { File(dir.root, "part$it.pdf") }
        assertEquals(listOf(listOf(100, 101), listOf(102, 103), listOf(104)), parts.map { widths(it) })
        val o = out
        PdfTools.merge(listOf(parts[2] to null, parts[0] to null), o)
        assertEquals(listOf(104, 100, 101), widths(o))
        assertTrue(problem { PdfTools.merge(listOf(parts[0] to null), out) }.contains("two"))
    }

    @Test fun passwords() {
        val f = make(2); val locked = out; val open = out
        PdfTools.setPassword(f, null, "s3cret", locked)
        assertTrue(problem { PdfTools.pageCount(locked) }.contains("locked"))
        assertTrue(problem { PdfTools.pageCount(locked, "wrong") }.contains("doesn't open"))
        assertEquals(2, PdfTools.pageCount(locked, "s3cret"))
        // A change to a locked file stays locked with the same password.
        val changed = out
        PdfTools.arrange(locked, "s3cret", listOf(PagePick(1)), changed)
        assertTrue(problem { PdfTools.pageCount(changed) }.contains("locked"))
        assertEquals(listOf(101), widths(changed, "s3cret"))
        PdfTools.setPassword(locked, "s3cret", "", open)
        assertEquals(2, PdfTools.pageCount(open))
        val joined = out
        PdfTools.merge(listOf(locked to "s3cret", f to null), joined)
        assertTrue(PdfTools.opensWith(joined, null)); assertFalse(PdfTools.opensWith(locked, null)); assertFalse(PdfTools.opensWith(locked, "no")); assertTrue(PdfTools.opensWith(locked, "s3cret"))
        // Pages added to a locked document leave it locked.
        val still = File(joined.parentFile, "still.pdf")
        PdfTools.merge(listOf(locked to "s3cret", f to null), still, "s3cret")
        assertFalse(PdfTools.opensWith(still, null)); assertEquals(PdfTools.pageCount(joined), PdfTools.pageCount(still, "s3cret"))
        assertEquals(listOf(100, 101, 100, 101), widths(joined))
    }

    @Test fun keepsToTheAuthorsLimits() {
        val f = make(2) { d ->
            d.protect(StandardProtectionPolicy("owner", "", AccessPermission().apply { setCanModify(false); setCanAssembleDocument(false) }).apply { encryptionKeyLength = 128 })
        }
        assertEquals(2, PdfTools.pageCount(f)) // reading is fine
        assertTrue(problem { PdfTools.arrange(f, null, listOf(PagePick(0)), out) }.contains("author"))
        assertTrue(problem { PdfTools.setPassword(f, null, "", out) }.contains("author"))
        PdfTools.arrange(f, "owner", listOf(PagePick(0)), out) // the author's own password allows it
    }

    /** Drawn on pages turned every way; the files stay in build/pdf-samples to be looked at. */
    @Test fun drawsOnTurnedPages() {
        val keep = File("build/pdf-samples").apply { mkdirs() }
        val f = File(dir.root, "sample.pdf").apply { writeBytes(PdfToolsTest::class.java.getResourceAsStream("/sample.pdf")!!.readBytes()) }
        val turned = out
        PdfTools.arrange(f, null, listOf(PagePick(0), PagePick(1, 90), PagePick(3, 180), PagePick(4, 270), PagePick(2)), turned)
        val marked = out; val numbered = out; val done = File(keep, "drawn.pdf")
        PdfTools.mark(turned, null, (0..4).map { PageMark(it, listOf(floatArrayOf(99.8f, 457f, 174.5f, 473.4f))) }, MarkKind.Highlight, 0xFFD54F, marked)
        PdfTools.pageNumbers(marked, null, numbered)
        PdfTools.watermark(numbered, null, "DRAFT", done)
        PDDocument.load(done).use { d ->
            assertEquals(5, d.numberOfPages)
            assertTrue(d.pages.all { p -> p.annotations.any { it.subtype == "Highlight" && it.appearance != null } })
        }
    }

    @Test fun marksAndTheirRemoval() {
        val f = make(2); val box = floatArrayOf(10f, 20f, 60f, 32f); val other = floatArrayOf(10f, 80f, 60f, 92f)
        val kinds = mapOf(MarkKind.Highlight to "Highlight", MarkKind.Underline to "Underline", MarkKind.CrossOut to "StrikeOut")
        for ((kind, type) in kinds) {
            val one = out; val two = out; val gone = out
            PdfTools.mark(f, null, listOf(PageMark(1, listOf(box))), kind, 0xD32F2F, one)
            PdfTools.mark(one, null, listOf(PageMark(1, listOf(other))), kind, 0xD32F2F, two)
            PDDocument.load(two).use { d -> assertEquals(listOf(type, type), d.getPage(1).annotations.map { it.subtype }); assertTrue(d.getPage(1).annotations.all { it.appearance != null }) }
            // The box as it is in the file: drawing the mark widens it a little.
            val (first, second) = PDDocument.load(two).use { d -> d.getPage(1).annotations.map { a -> a.rectangle.let { floatArrayOf(it.lowerLeftX, it.lowerLeftY, it.upperRightX, it.upperRightY) } } }
            PdfTools.removeNote(two, null, 1, first, gone)
            PDDocument.load(gone).use { d -> assertEquals(listOf(second[1]), d.getPage(1).annotations.map { it.rectangle.lowerLeftY }) }
        }
        assertTrue(problem { PdfTools.removeNote(f, null, 0, box, out) }.contains("can't be removed"))
    }

    /** A pen line, a marker line and words, on an upright page and a turned one; kept to be looked at. */
    @Test fun writesOnThePage() {
        val f = File(dir.root, "sample.pdf").apply { writeBytes(PdfToolsTest::class.java.getResourceAsStream("/sample.pdf")!!.readBytes()) }
        val turned = out; val once = out; val done = File(File("build/pdf-samples").apply { mkdirs() }, "written.pdf")
        PdfTools.arrange(f, null, listOf(PagePick(0), PagePick(1, 90)), turned)
        val wave = FloatArray(80) { i -> if (i % 2 == 0) 0.1f + i / 100f else 0.2f + 0.05f * Math.sin(i / 6.0).toFloat() }
        val lines = listOf(PenLine(wave, 0.004f, 0x1565C0), PenLine(floatArrayOf(0.1f, 0.4f, 0.9f, 0.4f), 0.03f, 0xFFD54F, marker = true), PenLine(floatArrayOf(0.5f, 0.5f), 0.02f, 0xD32F2F))
        val words = listOf(PageWords("Asha Rao\n31/12/2026", 0.1f, 0.6f, 0.035f, 0x202124))
        PdfTools.write(turned, null, 0, lines, words, once)
        PdfTools.write(once, null, 1, lines, words, done)
        PDDocument.load(done).use { d ->
            val text = com.tom_roush.pdfbox.text.PDFTextStripper()
            for (p in 1..2) { text.startPage = p; text.endPage = p; assertTrue(text.getText(d).let { "Asha Rao" in it && "31/12/2026" in it }) }
        }
    }

    @Test fun damagedFileIsExplained() {
        val f = out.apply { writeText("not a pdf") }
        assertTrue(problem { PdfTools.pageCount(f) }.contains("damaged"))
    }

    @Test fun theOriginalIsNeverTouched() {
        val f = make(3); val before = f.readBytes()
        PdfTools.arrange(f, null, listOf(PagePick(2)), out)
        assertTrue(before.contentEquals(f.readBytes()))
        assertFalse(widths(f).size == 1)
    }
}
