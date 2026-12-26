package com.nuvio.app.features.livetv

import android.app.Application
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.*

/** Combining two setups for the first time must not turn parental controls off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CombineKeepsLocksTest {
    private fun entry(type: String, value: JsonElement) = buildJsonObject { put("t", type); put("v", value) }
    private fun groups(vararg ids: String) = entry("s", JsonArray(ids.map { JsonPrimitive(it) }))
    private fun JsonObject.value(key: String) = (this[key] as JsonObject).getValue("v")

    @Test fun theStricterSideOfEachLockStays() {
        val local = JsonObject(mapOf(
            "parental_pin" to entry("str", JsonPrimitive("1234")),
            "locked_groups" to groups("a"),
        ))
        val remote = JsonObject(mapOf(
            "parental_pin" to entry("str", JsonPrimitive("")),
            "lock_adult_content" to entry("b", JsonPrimitive(false)),
            "locked_groups" to groups("b"),
        ))
        for (localWins in listOf(true, false)) {
            val merged = LiveTvDriveSync.merge(null, local, remote, localWins, emptySet())
            assertEquals("1234", merged.value("parental_pin").jsonPrimitive.content)
            assertTrue(merged.value("lock_adult_content").jsonPrimitive.boolean)
            assertEquals(setOf("a", "b"), merged.value("locked_groups").jsonArray.map { it.jsonPrimitive.content }.toSet())
        }
    }
}
