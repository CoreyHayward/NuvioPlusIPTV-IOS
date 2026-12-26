package com.nuvio.app.features.livetv

import android.app.Application
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SyncedLocksTest {
    private fun setup(vararg ids: String) = JsonObject(mapOf("locked_groups" to buildJsonObject {
        put("t", "s"); put("v", JsonArray(ids.map { JsonPrimitive(it) }))
    }))

    @Test fun groupsLockedOnEitherDeviceStayLockedAndAnUnlockStillCarries() {
        for (localWins in listOf(true, false)) {
            val merged = LiveTvDriveSync.merge(setup("old"), setup("old", "phone"), setup("tv"), localWins, emptySet())
            val locked = (merged["locked_groups"] as JsonObject).getValue("v").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(setOf("phone", "tv"), locked.toSet())
        }
    }
}
