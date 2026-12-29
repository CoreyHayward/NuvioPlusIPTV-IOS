package com.nuvio.app.features.livetv.sync

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class GuidePickMergeTest {
    private fun setup(picks: String): JsonObject = buildJsonObject {
        putJsonObject("epg_overrides") { put("t", "s"); put("v", picks) }
    }

    private fun merged(base: String, here: String, there: String): String =
        LiveTvDriveSync.merge(setup(base), setup(here), setup(there), localWinsWithoutBase = true, removedHere = emptySet())
            .getValue("epg_overrides").toString()

    @Test fun picksFromBothDevicesAreKept() {
        val out = merged("{}", """{"one":"g|1"}""", """{"two":"g|2"}""")
        assertTrue("one" in out && "two" in out)
    }

    @Test fun aPickTakenBackHereGoes() {
        val out = merged("""{"one":"g|1","two":"g|2"}""", """{"two":"g|2"}""", """{"one":"g|1","two":"g|2"}""")
        assertFalse("one" in out)
        assertTrue("two" in out)
    }
}
