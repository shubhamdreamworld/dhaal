package app.dhaal

import app.dhaal.browser.Prompts
import app.dhaal.ui.dayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PromptsTest {
    private val known = mapOf("pdf" to "application/pdf", "jpg" to "image/jpeg", "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    private fun types(vararg accept: String) = Prompts.mimeTypes(accept.toList(), known::get)

    @Test fun endingsBecomeTypes() {
        assertEquals(listOf("application/pdf"), types(".pdf"))
        assertEquals(listOf("application/pdf", "image/jpeg"), types(".PDF, .jpg"))
        assertEquals(listOf("image/*", "application/pdf"), types("image/*", ".pdf"))
    }

    @Test fun nothingAskedMeansAnyFile() {
        assertEquals(emptyList<String>(), types())
        assertEquals(emptyList<String>(), types(""))
    }

    /** One ending Android doesn't know: showing only the others would hide the right file. */
    @Test fun anUnknownEndingAllowsEverything() {
        assertEquals(emptyList<String>(), types(".pdf", ".xyz123"))
        assertEquals(emptyList<String>(), types("nonsense"))
    }

    @Test fun sameTypeOnce() = assertEquals(listOf("image/jpeg"), types(".jpg", "image/jpeg"))

    @Test fun datesAMonthOrAWeekStandsFor() {
        assertEquals("2026-12-16", dayIn("2026-12-16", last = false)?.toString())
        assertEquals("2026-12-16", dayIn("2026-12-16T10:30", last = true)?.toString())
        assertEquals("2027-02-01", dayIn("2027-02", last = false)?.toString())
        assertEquals("2027-02-28", dayIn("2027-02", last = true)?.toString())
        assertEquals("2026-12-21", dayIn("2026-W52", last = false)?.toString())
        assertEquals("2026-12-27", dayIn("2026-W52", last = true)?.toString())
        assertNull(dayIn("", last = false))
        assertNull(dayIn("soon", last = false))
    }
}
