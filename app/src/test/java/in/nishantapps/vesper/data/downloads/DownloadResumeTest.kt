package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class DownloadResumeTest {
    /** A CDN media response may carry neither ETag nor Last-Modified; that must stay null, not throw. */
    @Test fun validatorSelectionToleratesMissingHeaders() {
        assertNull(resumeValidator(null,null))
        assertNull(resumeValidator("   ",""))
        assertNull(resumeValidator(null,"\t"))
        assertEquals("\"v1\"",resumeValidator("\"v1\"",null))
        assertEquals("Mon, 01 Jan 2026 00:00:00 GMT",resumeValidator(null,"Mon, 01 Jan 2026 00:00:00 GMT"))
        assertEquals("\"v1\"",resumeValidator("\"v1\"","Mon, 01 Jan 2026 00:00:00 GMT"))
    }

    /** Without a validator the plan is still a plain range request, so resume keeps working. */
    @Test fun resumeWithoutValidatorStillAsksForTheRemainingBytes() {
        val plan=resumePlan(500L,2000L,null)
        assertTrue(plan.resuming)
        assertEquals("bytes=500-",plan.range)
        assertNull(plan.ifRange)
        assertEquals(ResumeDecision.APPEND,resumeDecision(500L,206,500L,2000L))
        assertEquals(ResumeDecision.RESTART,resumeDecision(500L,200,500L,2000L))
    }

    @Test fun freshDownloadAsksForTheWholeFile() {
        val plan=resumePlan(0L,1000L,"etag-1")
        assertFalse(plan.resuming)
        assertNull(plan.range)
        assertNull(plan.ifRange)
    }
    @Test fun partialDownloadResumesFromTheExactByte() {
        val plan=resumePlan(4096L,10000L,"etag-1")
        assertTrue(plan.resuming)
        assertEquals(4096L,plan.offset)
        assertEquals("bytes=4096-",plan.range)
        assertEquals("etag-1",plan.ifRange)
    }
    @Test fun completedPartialFileIsNotRequestedAgain() {
        assertFalse(resumePlan(1000L,1000L,"etag").resuming)
        assertFalse(resumePlan(-5L,null,null).resuming)
        assertNull(resumePlan(10L,null," ").ifRange)
    }
    @Test fun contentRangeStartIsParsedStrictly() {
        assertEquals(4096L,parseContentRangeStart("bytes 4096-9999/10000"))
        assertEquals(0L,parseContentRangeStart("bytes 0-99/100"))
        assertNull(parseContentRangeStart("items 1-2/3"))
        assertNull(parseContentRangeStart(null))
        assertNull(parseContentRangeStart("bytes */1000"))
    }
    @Test fun appendOnlyWhenTheServerContinuesTheSameFile() {
        assertEquals(ResumeDecision.APPEND,resumeDecision(4096L,206,4096L,5904L))
        assertEquals(ResumeDecision.RESTART,resumeDecision(4096L,200,10000L,10000L))
        assertEquals(ResumeDecision.RESTART,resumeDecision(4096L,416,null,null))
        assertEquals(ResumeDecision.FAIL,resumeDecision(4096L,500,null,null))
        assertEquals(ResumeDecision.FAIL,resumeDecision(4096L,206,2048L,7952L))
    }
    @Test fun freshRequestTreatsAnySuccessAsWholeFile() {
        assertEquals(ResumeDecision.APPEND,resumeDecision(0L,200,null,1000L))
        assertEquals(ResumeDecision.FAIL,resumeDecision(0L,404,null,null))
    }
}
