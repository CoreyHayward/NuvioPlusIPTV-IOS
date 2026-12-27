package com.nuvio.app.features.livetv.data

import android.app.Application
import android.database.sqlite.SQLiteOpenHelper
import com.nuvio.app.features.livetv.model.EpgProgram
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GuideReadingTest {
    private val helperField get() = EpgStore::class.java.getDeclaredField("helper").apply { isAccessible = true }
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L

    private fun reset() {
        (helperField.get(null) as? SQLiteOpenHelper)?.close()
        helperField.set(null, null)
    }

    private fun store(vararg programs: EpgProgram) =
        EpgStore.replaceChannels("test", setOf("one"), mapOf("one" to programs.toList()), emptyMap())

    @Before fun setup() {
        reset()
        RuntimeEnvironment.getApplication().deleteDatabase("livetv_guide.db")
        EpgStore.initialize(RuntimeEnvironment.getApplication())
    }

    @After fun cleanup() = reset()

    @Test fun aDayLongBlockIsStillOnNearItsEnd() {
        store(EpgProgram(now - 23 * hour, now + hour, "All day"))
        assertEquals(listOf("All day"), EpgStore.range(now, now + hour, light = false)["one"]?.map { it.title })
    }
}
