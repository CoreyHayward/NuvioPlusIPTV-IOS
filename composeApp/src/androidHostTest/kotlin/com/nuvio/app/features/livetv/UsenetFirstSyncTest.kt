package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A phone that already synced, before its Usenet logins did, must not replace the TV's with its own. */
class UsenetFirstSyncTest {
    private val key = "usenet_sources_v1_p1"

    private fun setup(vararg hosts: String) = buildJsonObject {
        put(key, buildJsonObject {
            put("t", "str")
            put("v", """{"providers":[${hosts.joinToString(",") { """{"id":"$it","name":"$it","host":"$it.test"}""" }}]}""")
        })
    }

    private fun hosts(data: JsonObject): String = data.getValue(key).jsonObject.getValue("v").jsonPrimitive.content

    @Test fun bothSidesLoginsAreKeptTheFirstTime() {
        val older = buildJsonObject { put("sports", buildJsonObject { put("t", "str"); put("v", JsonPrimitive("{}")) }) }
        for (base in listOf(null, older)) {
            val merged = hosts(LiveTvDriveSync.merge(base, setup("phone"), setup("tv"), false, emptySet()))
            assertTrue("tv.test" in merged && "phone.test" in merged)
        }
    }

    @Test fun laterOnlyTheSideThatChangedCounts() {
        val base = setup("tv", "phone")
        assertEquals(setup("tv"), LiveTvDriveSync.merge(base, setup("tv"), base, false, emptySet()))
        assertEquals(setup("tv"), LiveTvDriveSync.merge(base, base, setup("tv"), false, emptySet()))
    }
}
