package com.nuvio.app.features.livetv.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportRedactionTest {
    @Test fun hidesTheLoginInALink() {
        val safe = redactReportText("Couldn't open http://tv.example.com:8080/live/brian/hunter2/123.ts")
        assertFalse("brian" in safe)
        assertFalse("hunter2" in safe)
        assertTrue("http://tv.example.com:8080/live/" in safe)
    }

    @Test fun hidesLoginsInTheQuery() {
        val safe = redactReportText("http://tv.example.com/get.php?username=brian&password=hunter2&type=m3u_plus")
        assertFalse("brian" in safe)
        assertFalse("hunter2" in safe)
        assertTrue("type=m3u_plus" in safe)
    }

    @Test fun keepsOrdinaryText() {
        assertEquals("Guide \"UK\": 120 channels in 3.2s", redactReportText("Guide \"UK\": 120 channels in 3.2s"))
    }
}
