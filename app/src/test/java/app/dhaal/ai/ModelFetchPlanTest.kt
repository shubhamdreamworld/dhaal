package app.dhaal.ai

import app.dhaal.ai.ModelFetchPlan.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The resume decisions of the AI model download (ai/ModelDownload.kt). */
class ModelFetchPlanTest {
    @Test fun firstRequestAsksForTheWholeFile() {
        assertNull(ModelFetchPlan.resumeRange(0))
        assertEquals(1000L..Long.MAX_VALUE, ModelFetchPlan.resumeRange(1000))
    }

    @Test fun rangeHeaders() {
        assertEquals("bytes=1000-", ModelFetchPlan.rangeHeader(1000L..Long.MAX_VALUE))
        assertEquals("bytes=0-99", ModelFetchPlan.rangeHeader(0L..99L))
    }

    @Test fun contentRangeParsing() {
        assertEquals(1000L, ModelFetchPlan.rangeStart("bytes 1000-5999/6000"))
        assertEquals(6000L, ModelFetchPlan.rangeTotal("bytes 1000-5999/6000"))
        assertEquals(6000L, ModelFetchPlan.rangeTotal("bytes */6000"))
        assertNull(ModelFetchPlan.rangeStart("bytes */6000"))
        assertNull(ModelFetchPlan.rangeStart(null))
        assertEquals(-1L, ModelFetchPlan.rangeTotal(null))
        assertEquals(-1L, ModelFetchPlan.rangeTotal("bytes 0-9/*"))
    }

    @Test fun partialAnswerFromTheRightOffsetIsAppended() {
        assertEquals(Step.Append, ModelFetchPlan.plan(1000, 206, "bytes 1000-5999/6000"))
    }

    @Test fun wrongOffsetOrIgnoredRangeStartsAgain() {
        assertEquals(Step.Restart, ModelFetchPlan.plan(1000, 206, "bytes 0-5999/6000"))
        assertEquals(Step.Restart, ModelFetchPlan.plan(1000, 200, null))
        assertEquals(Step.Restart, ModelFetchPlan.plan(0, 200, null))
        // 416 with a part file bigger than the file now on the server: the file changed.
        assertEquals(Step.Restart, ModelFetchPlan.plan(7000, 416, "bytes */6000"))
    }

    @Test fun partAlreadyWholeIsComplete() {
        assertEquals(Step.Complete, ModelFetchPlan.plan(6000, 416, "bytes */6000"))
    }

    @Test fun errorsFail() {
        assertEquals(Step.Fail(404), ModelFetchPlan.plan(0, 404, null))
        assertEquals(Step.Fail(503), ModelFetchPlan.plan(1000, 503, null))
    }

    @Test fun completenessNeedsTheWholeAnnouncedSizeAndAPlausibleModel() {
        assertTrue(ModelFetchPlan.complete(6000, 6000, 100))
        assertTrue(ModelFetchPlan.complete(6000, -1, 100)) // size unknown: trust the end of the body
        assertFalse(ModelFetchPlan.complete(5999, 6000, 100))
        assertFalse(ModelFetchPlan.complete(50, -1, 100)) // an error page, not a model
    }
}
