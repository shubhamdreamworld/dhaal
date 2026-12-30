package app.dhaal.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tom_roush.harmony.awt.geom.AffineTransform
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.security.SecureRandom
import java.util.IdentityHashMap
import kotlin.math.max

/** Something about a PDF the user can act on; [message] is shown as it is. */
open class PdfProblem(message: String) : Exception(message)
/** It opens only with a password, and [message] says whether the one that was tried was wrong. */
class PdfLocked(message: String) : PdfProblem(message)

/** One page of a new arrangement: which page of the document, and how much to turn it (0, 90, 180, 270). */
data class PagePick(val index: Int, val turn: Int = 0)

/** Selected words on one page: boxes [x1, y1, x2, y2] in the page's own points. */
data class PageMark(val page: Int, val rects: List<FloatArray>)

/** What to do with selected words. */
enum class MarkKind(internal val type: String) {
    Highlight(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT), Underline(PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE), CrossOut(PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT)
}

/** A line drawn with a finger. [xy]: x, y, x, y… as parts (0..1) of the page as you see it, from its top left; [width] is a part of its width. */
data class PenLine(val xy: FloatArray, val width: Float, val rgb: Int, val marker: Boolean = false)

/** Words written on a page: [x], [y] is their top left (0..1), [size] the height of a line as a part of the page's height. */
data class PageWords(val text: String, val x: Float, val y: Float, val size: Float, val rgb: Int)

/**
 * Dhaal's PDF tools (owner, 30 Dec 2026: "in which we can do all pdf operations"). Each reads one
 * file and writes another; the original is never touched. All on the phone, with PdfBox-Android
 * (Apache-2.0), the library Patra uses. Page data lives in a temporary file, not in memory, so a
 * long document doesn't run the phone out of it.
 */
object PdfTools {
    private fun <T> open(file: File, password: String?, block: (PDDocument) -> T): T {
        val doc = try {
            PDDocument.load(file, password.orEmpty(), MemoryUsageSetting.setupTempFileOnly())
        } catch (e: InvalidPasswordException) {
            throw PdfLocked(if (password.isNullOrEmpty()) "This PDF is locked with a password." else "That password doesn't open this PDF.")
        } catch (e: java.io.IOException) {
            throw PdfProblem("This file is damaged or is not a PDF.")
        }
        return doc.use(block)
    }

    /** Opens it to change it. An author can lock a PDF against changes; Dhaal keeps to that. */
    private fun <T> edit(file: File, password: String?, block: (PDDocument) -> T): T = open(file, password) { doc ->
        val may = doc.currentAccessPermission
        if (!may.isOwnerPermission && !(may.canModify() && may.canAssembleDocument() && may.canExtractContent())) {
            throw PdfProblem("The author of this PDF doesn't allow changes to it.")
        }
        block(doc)
    }

    /** Saves with the protection it had: PdfBox keeps the password only when told to protect again. */
    private fun save(doc: PDDocument, out: File, password: String?) {
        if (doc.isEncrypted) {
            if (password.isNullOrEmpty()) doc.isAllSecurityToBeRemoved = true else protect(doc, password)
        }
        doc.save(out)
    }

    private fun protect(doc: PDDocument, password: String) {
        // The owner password is random and forgotten: the one you chose opens the file, and allows everything.
        val owner = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        doc.protect(StandardProtectionPolicy(owner, password, AccessPermission()).apply { encryptionKeyLength = 256 })
    }

    fun pageCount(file: File, password: String? = null): Int = open(file, password) { it.numberOfPages }
    fun opensWith(file: File, password: String?): Boolean = try { open(file, password) { }; true } catch (e: PdfLocked) { false }

    /** The pages of [picks], in that order, turned as asked: reorders, rotates and deletes in one go. */
    fun arrange(file: File, password: String?, picks: List<PagePick>, out: File) = edit(file, password) { doc ->
        if (picks.isEmpty()) throw PdfProblem("A PDF needs at least one page.")
        val pages = doc.pages.toList()
        // Rotation given by a parent node must stay with the page when it moves.
        pages.forEach { p -> p.rotation = p.rotation; p.mediaBox = p.mediaBox; p.cropBox = p.cropBox; p.resources?.let { r -> p.resources = r } }
        repeat(pages.size) { doc.removePage(0) }
        for (pick in picks) {
            val p = pages[pick.index]
            p.rotation = Math.floorMod(p.rotation + pick.turn, 360)
            doc.addPage(p)
        }
        save(doc, out, password)
    }

    /** One file every [every] pages. Returns the files, written next to [out] by [name] (part number → file). */
    fun split(file: File, password: String?, every: Int, name: (Int) -> File): List<File> {
        val n = pageCount(file, password)
        return (0 until n).chunked(every.coerceAtLeast(1)).mapIndexed { i, part ->
            name(i + 1).also { arrange(file, password, part.map { PagePick(it) }, it) }
        }
    }

    /** [files] one after another (each with its password). The result is locked with [password], if one is given. */
    fun merge(files: List<Pair<File, String?>>, out: File, password: String? = null) {
        if (files.size < 2) throw PdfProblem("Choose at least two PDFs to join.")
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { all ->
            val tool = PDFMergerUtility()
            val sources = ArrayList<PDDocument>()
            try {
                for ((f, pw) in files) edit(f, pw) { } // says what is wrong before any work is done
                for ((f, pw) in files) {
                    val d = PDDocument.load(f, pw.orEmpty(), MemoryUsageSetting.setupTempFileOnly())
                    sources += d
                    d.isAllSecurityToBeRemoved = true
                    tool.appendDocument(all, d)
                }
                if (!password.isNullOrEmpty()) protect(all, password)
                all.save(out) // while the sources are open: their pages are read as they are written
            } finally { sources.forEach { runCatching { it.close() } } }
        }
    }

    /** A new password (AES-256), or none when [new] is empty. */
    fun setPassword(file: File, password: String?, new: String, out: File) = edit(file, password) { doc ->
        doc.isAllSecurityToBeRemoved = true
        if (new.isNotEmpty()) {
            doc.isAllSecurityToBeRemoved = false
            protect(doc, new)
        }
        doc.save(out)
    }

    /** Highlights, underlines or crosses out the selected words, as an annotation other PDF apps can see and remove. */
    fun mark(file: File, password: String?, marks: List<PageMark>, kind: MarkKind, rgb: Int, out: File) = edit(file, password) { doc ->
        val color = PDColor(floatArrayOf((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f), PDDeviceRGB.INSTANCE)
        for (m in marks) {
            if (m.rects.isEmpty()) continue
            val page = doc.getPage(m.page)
            val a = PDAnnotationTextMarkup(kind.type)
            a.rectangle = PDRectangle(m.rects.minOf { it[0] }, m.rects.minOf { it[1] }, m.rects.maxOf { it[2] } - m.rects.minOf { it[0] }, m.rects.maxOf { it[3] } - m.rects.minOf { it[1] })
            // Upper left, upper right, lower left, lower right of each box.
            a.quadPoints = m.rects.flatMap { (x1, y1, x2, y2) -> listOf(x1, y2, x2, y2, x1, y1, x2, y1) }.toFloatArray()
            a.color = color
            a.constantOpacity = if (kind == MarkKind.Highlight) 0.45f else 1f
            a.isPrinted = true
            a.constructAppearances(doc)
            page.annotations = page.annotations + a
        }
        save(doc, out, password)
    }

    /** Takes away the highlight, drawing or note whose box is [rect] on page [index]. */
    fun removeNote(file: File, password: String?, index: Int, rect: FloatArray, out: File) = edit(file, password) { doc ->
        val page = doc.getPage(index)
        val all = page.annotations
        fun sides(x1: Float, y1: Float, x2: Float, y2: Float) = floatArrayOf(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
        val want = sides(rect[0], rect[1], rect[2], rect[3])
        val hit = all.lastOrNull { a ->
            val r = a.rectangle ?: return@lastOrNull false
            if (a.subtype == "Link" || a.subtype == "Widget" || a.subtype == "Popup") return@lastOrNull false
            // A note's box is only its place: other apps draw its picture larger or smaller.
            val b = sides(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY)
            if (a.subtype == "Text") near(b[0], want[0]) && (near(b[1], want[1]) || near(b[3], want[3])) else b.indices.all { near(b[it], want[it]) }
        } ?: throw PdfProblem("This mark can't be removed.")
        val popup = (hit as? PDAnnotationMarkup)?.popup?.cosObject
        page.annotations = all.filter { it !== hit && it.cosObject !== popup }
        save(doc, out, password)
    }

    private fun near(a: Float, b: Float) = Math.abs(a - b) < 1f

    /** Lines drawn with a finger and typed words, on page [index]. */
    fun write(file: File, password: String?, index: Int, lines: List<PenLine>, words: List<PageWords>, out: File) = edit(file, password) { doc ->
        draw(doc, doc.getPage(index)) { w, h ->
            for (l in lines) {
                if (l.xy.size < 2) continue
                saveGraphicsState()
                setGraphicsStateParameters(PDExtendedGraphicsState().apply { strokingAlphaConstant = if (l.marker) 0.4f else 1f; if (l.marker) blendMode = BlendMode.MULTIPLY })
                setStrokingColor((l.rgb shr 16 and 255) / 255f, (l.rgb shr 8 and 255) / 255f, (l.rgb and 255) / 255f)
                setLineWidth(l.width * w); setLineCapStyle(1); setLineJoinStyle(1)
                fun x(i: Int) = l.xy[2 * i] * w
                fun y(i: Int) = h - l.xy[2 * i + 1] * h
                val n = l.xy.size / 2
                moveTo(x(0), y(0))
                if (n == 1) lineTo(x(0) + 0.1f, y(0))
                // Curves through the middles of the steps, as on the screen: no corners.
                var fx = x(0); var fy = y(0)
                for (i in 1 until n) {
                    val last = i == n - 1
                    val tx = if (last) x(i) else (x(i) + x(i + 1)) / 2; val ty = if (last) y(i) else (y(i) + y(i + 1)) / 2
                    curveTo(fx + (x(i) - fx) * 2 / 3, fy + (y(i) - fy) * 2 / 3, tx + (x(i) - tx) * 2 / 3, ty + (y(i) - ty) * 2 / 3, tx, ty)
                    fx = tx; fy = ty
                }
                stroke()
                restoreGraphicsState()
            }
            for (t in words) t.text.lines().forEachIndexed { row, line ->
                if (line.isBlank()) return@forEachIndexed
                val high = t.size * h; val top = h - t.y * h - row * high
                val font = PDType1Font.HELVETICA
                // Real letters where the PDF's own font has them (English and most of Europe). Others,
                // like Hindi, need shaping no PDF library here can do: Android draws them as a picture.
                if (runCatching { font.getStringWidth(line) }.isSuccess) {
                    beginText(); setFont(font, high * 0.8f); setNonStrokingColor((t.rgb shr 16 and 255) / 255f, (t.rgb shr 8 and 255) / 255f, (t.rgb and 255) / 255f)
                    newLineAtOffset(t.x * w, top - high * 0.78f); showText(line); endText()
                } else {
                    val b = letters(line, t.rgb)
                    drawImage(LosslessFactory.createFromImage(doc, b), t.x * w, top - high, high * b.width / b.height, high)
                }
            }
        }
        save(doc, out, password)
    }

    /** One line of words as a sharp picture, exactly one line high. */
    private fun letters(line: String, rgb: Int): Bitmap {
        val high = 160
        val p = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = high * 0.72f; color = 0xFF000000.toInt() or rgb }
        val b = Bitmap.createBitmap((p.measureText(line).toInt() + 4).coerceIn(1, 8000), high, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(b).drawText(line, 0f, high * 0.76f, p)
        return b
    }

    /** "3 / 12" at the foot of every page. */
    fun pageNumbers(file: File, password: String?, out: File) = edit(file, password) { doc ->
        val n = doc.numberOfPages
        doc.pages.forEachIndexed { i, page ->
            val text = "${i + 1} / $n"
            val size = 10f
            val width = PDType1Font.HELVETICA.getStringWidth(text) / 1000 * size
            draw(doc, page) { w, _ ->
                beginText(); setFont(PDType1Font.HELVETICA, size); setNonStrokingColor(0.25f)
                newLineAtOffset((w - width) / 2, 22f); showText(text); endText()
            }
        }
        save(doc, out, password)
    }

    /** Big pale words across every page. */
    fun watermark(file: File, password: String?, words: String, out: File) = edit(file, password) { doc ->
        val font = PDType1Font.HELVETICA_BOLD
        // Letters the PDF's own font doesn't have (Hindi…) are drawn by Android, as a picture.
        val unit = runCatching { font.getStringWidth(words) / 1000 }.getOrNull()
        val picture = if (unit == null) LosslessFactory.createFromImage(doc, letters(words, 0x4D4D4D)) else null
        for (page in doc.pages) draw(doc, page) { w, h ->
            val diagonal = Math.hypot(w.toDouble(), h.toDouble()).toFloat()
            val angle = Math.atan2(h.toDouble(), w.toDouble())
            setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.16f })
            if (picture != null || unit == null) {
                val high = (diagonal * 0.7f * picture!!.height / picture.width).coerceAtMost(130f); val wide = high * picture.width / picture.height
                transform(Matrix.getRotateInstance(angle, w / 2, h / 2))
                drawImage(picture, -wide / 2, -high / 2, wide, high)
                return@draw
            }
            val size = (diagonal * 0.7f / unit).coerceAtMost(96f)
            beginText(); setFont(font, size); setNonStrokingColor(0.3f)
            val half = unit * size / 2
            setTextMatrix(Matrix.getRotateInstance(angle, (w / 2 - half * Math.cos(angle)).toFloat(), (h / 2 - half * Math.sin(angle)).toFloat()))
            showText(words); endText()
        }
        save(doc, out, password)
    }

    /** [picture] (a signature) on page [index]; the box is a part of the page as you see it, 0..1 from its top left. */
    fun stamp(file: File, password: String?, index: Int, picture: Bitmap, left: Float, top: Float, width: Float, out: File) = edit(file, password) { doc ->
        val img = LosslessFactory.createFromImage(doc, picture)
        draw(doc, doc.getPage(index)) { w, h ->
            val iw = width * w
            val ih = iw * picture.height / picture.width
            drawImage(img, left * w, h - top * h - ih, iw, ih)
        }
        save(doc, out, password)
    }

    /**
     * Draws over [page] as it is seen: (0, 0) is the lower left corner of the page the way it is
     * shown, whatever its rotation and crop; [block] gets its width and height.
     */
    private fun draw(doc: PDDocument, page: PDPage, block: PDPageContentStream.(Float, Float) -> Unit) {
        val box = page.cropBox
        val turn = Math.floorMod(page.rotation, 360)
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.transform(Matrix(seen(box.lowerLeftX, box.lowerLeftY, box.width, box.height, turn)))
            if (turn == 90 || turn == 270) cs.block(box.height, box.width) else cs.block(box.width, box.height)
        }
    }

    private fun seen(x: Float, y: Float, w: Float, h: Float, turn: Int) = when (turn) {
        90 -> AffineTransform(0f, 1f, -1f, 0f, x + w, y)
        180 -> AffineTransform(-1f, 0f, 0f, -1f, x + w, y + h)
        270 -> AffineTransform(0f, -1f, 1f, 0f, x, y + h)
        else -> AffineTransform(1f, 0f, 0f, 1f, x, y)
    }

    /**
     * Smaller: pictures larger than a page needs are made smaller and saved as JPEG. Text and
     * lines stay exactly as they are. False (and no file) when there is nothing worth gaining.
     */
    fun compress(file: File, password: String?, out: File): Boolean = edit(file, password) { doc ->
        val done = IdentityHashMap<Any, PDImageXObject?>()
        for (page in doc.pages) page.resources?.let { shrink(doc, it, done, 0) }
        save(doc, out, password)
        if (out.length() > file.length() * 0.95) { out.delete(); false } else true
    }

    private fun shrink(doc: PDDocument, res: PDResources, done: IdentityHashMap<Any, PDImageXObject?>, depth: Int) {
        if (depth > 4) return
        for (name: COSName in res.xObjectNames.toList()) {
            val x = runCatching { res.getXObject(name) }.getOrNull() ?: continue
            if (x is PDFormXObject) { x.resources?.let { shrink(doc, it, done, depth + 1) }; continue }
            if (x !is PDImageXObject) continue
            val key = x.cosObject
            if (key !in done) done[key] = runCatching { smaller(doc, x) }.getOrNull()
            done[key]?.let { res.put(name, it) }
        }
    }

    private fun smaller(doc: PDDocument, x: PDImageXObject): PDImageXObject? {
        // Black-and-white scans are already tiny; see-through pictures would lose what shows through.
        if (x.isStencil || x.bitsPerComponent == 1 || x.softMask != null || x.mask != null) return null
        if (max(x.width, x.height) < 400) return null
        val before = x.stream.length
        val full = x.image ?: return null
        val k = (MAX_SIDE.toFloat() / max(full.width, full.height)).coerceAtMost(1f)
        val small = if (k < 1f) Bitmap.createScaledBitmap(full, (full.width * k).toInt().coerceAtLeast(1), (full.height * k).toInt().coerceAtLeast(1), true) else full
        val jpeg = JPEGFactory.createFromImage(doc, small, 0.6f)
        if (small !== full) small.recycle()
        full.recycle()
        return jpeg.takeIf { it.stream.length < before * 0.9 }
    }

    /** Photos as a PDF, one to a page: A4, upright or on its side as the photo is. */
    fun fromPhotos(photos: List<() -> Bitmap?>, out: File) {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            for (load in photos) {
                val b = load() ?: continue
                val size = if (b.width > b.height) PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width) else PDRectangle.A4
                val page = PDPage(size)
                doc.addPage(page)
                val k = minOf(size.width / b.width, size.height / b.height)
                val img = JPEGFactory.createFromImage(doc, b, 0.85f)
                PDPageContentStream(doc, page).use { it.drawImage(img, (size.width - b.width * k) / 2, (size.height - b.height * k) / 2, b.width * k, b.height * k) }
                b.recycle()
            }
            if (doc.numberOfPages == 0) throw PdfProblem("None of these pictures could be read.")
            doc.save(out)
        }
    }

    /** A picture file at most [MAX_SIDE]·1.5 across, turned the way its camera held it. */
    fun readPhoto(open: () -> java.io.InputStream?): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) return null
        o.inSampleSize = 1
        while (max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= MAX_SIDE) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        val b = open()?.use { BitmapFactory.decodeStream(it, null, o) } ?: return null
        val turn = when (open()?.use { runCatching { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1) }) {
            3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f
        }
        if (turn == 0f) return b
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(turn) }, true).also { if (it !== b) b.recycle() }
    }

    /** The longest side of a picture in a compressed page: about 150 dots per inch on A4. */
    private const val MAX_SIDE = 1754
}
