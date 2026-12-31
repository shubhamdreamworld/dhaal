package app.dhaal.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    private val types = mapOf("pdf" to "application/pdf", "jpg" to "image/jpeg", "zip" to "application/zip", "csv" to "text/csv", "apk" to "application/vnd.android.package-archive", "xls" to "application/vnd.ms-excel", "html" to "text/html")
    private fun name(url: String, disposition: String? = null, mime: String? = null) =
        FileNames.of(url, disposition, mime, { t -> types.entries.firstOrNull { it.value == t }?.key }, types::get)

    @Test fun whatTheSiteCallsIt() {
        assertEquals("Fee receipt.pdf", name("https://a.in/get?id=5", "attachment; filename=\"Fee receipt.pdf\"", "application/pdf"))
        assertEquals("a;b.zip", name("https://a.in/x", "attachment; filename=\"a;b.zip\"; size=5"))
        assertEquals("plain.zip", name("https://a.in/x", "attachment;filename=plain.zip"))
        assertEquals("Marksheet.pdf", name("https://a.in/x", "attachment; filename=Marksheet", "application/pdf"))
    }

    @Test fun namesInOtherScripts() {
        assertEquals("आवेदन.pdf", name("https://a.in/x", "attachment; filename=\"x.pdf\"; filename*=UTF-8''%E0%A4%86%E0%A4%B5%E0%A5%87%E0%A4%A6%E0%A4%A8.pdf"))
        val sent = String("आवेदन.pdf".toByteArray(), Charsets.ISO_8859_1)
        assertEquals("आवेदन.pdf", name("https://a.in/x", "attachment; filename=\"$sent\""))
        assertEquals("my file.zip", name("https://a.in/x", "attachment; filename=my%20file.zip"))
        assertEquals("आवेदन.pdf", name("https://a.in/%E0%A4%86%E0%A4%B5%E0%A5%87%E0%A4%A6%E0%A4%A8.pdf?x=1"))
    }

    @Test fun anEndingThatFits() {
        assertEquals("image.jpg", name("https://a.in/image.php?id=3", null, "image/jpeg"))
        assertEquals("5.pdf", name("https://a.in/papers/5", null, "application/pdf; charset=x"))
        assertEquals("v1.2.zip", name("https://a.in/v1.2", null, "application/zip"))
        assertEquals("marks.csv", name("https://a.in/marks.csv", null, "application/vnd.ms-excel"))
        assertEquals("setup.bin", name("https://a.in/setup.bin", null, "application/octet-stream"))
        assertEquals("Download.zip", name("blob:https://a.in/1234-5678", null, "application/zip"))
        assertEquals("Download", name("https://a.in/"))
    }

    /** A site must not be able to write outside the folder or hide the real ending. */
    @Test fun nothingNasty() {
        assertEquals("etc passwd", name("https://a.in/x", "attachment; filename=\"../../etc/passwd\""))
        assertEquals("invoicefdp.apk", name("https://a.in/x", "attachment; filename=\"invoice\u202efdp.apk\"").replace(" ", ""))
        assertTrue(name("https://a.in/" + "x".repeat(900) + ".pdf").let { it.length < 200 && it.endsWith(".pdf") })
        assertTrue(name("https://a.in/x", "attachment; filename*=UTF-8''" + "%E0%A4%86".repeat(300) + ".pdf").toByteArray().size < 200)
    }

    @Test fun appsAreKnown() {
        assertTrue(FileNames.installsApp("Game.APK", null))
        assertTrue(FileNames.installsApp("file", "application/vnd.android.package-archive"))
        assertFalse(FileNames.installsApp("apk.pdf", "application/pdf"))
    }

    @Test fun typeOfTheSavedFile() {
        assertEquals("application/pdf", FileNames.mime("a.pdf", "application/octet-stream", types::get))
        assertEquals("application/x-odd", FileNames.mime("a.odd", "application/x-odd; v=1", types::get))
        assertEquals("application/octet-stream", FileNames.mime("a", null, types::get))
    }
}
