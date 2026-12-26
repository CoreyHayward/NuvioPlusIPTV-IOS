package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.parental.ParentalControls
import org.junit.After
import org.junit.Test
import kotlin.test.*

class ParentalRelockTest {
    private val settings = LiveTvSettings(parentalPin = "1234")
    private fun locked() = ParentalControls.isLocked("g", "Films", settings, setOf("g"))

    @After fun cleanup() = ParentalControls.relock()

    @Test fun anUnlockedGroupLocksAgainAfterFiveMinutesAway() {
        assertTrue(ParentalControls.unlock("g", "1234", settings))
        ParentalControls.appVisible(false, 1_000_000L)
        ParentalControls.appVisible(true, 1_000_000L + 299_000L)
        assertFalse(locked())
        ParentalControls.appVisible(false, 2_000_000L)
        ParentalControls.appVisible(true, 2_000_000L + 300_000L)
        assertTrue(locked())
    }
}
