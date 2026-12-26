package com.nuvio.app.features.livetv

import android.app.Application
import com.nuvio.app.features.livetv.model.*
import com.nuvio.app.features.livetv.parental.ParentalControls
import com.nuvio.app.features.livetv.parental.pinGroupFor
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ParentalChannelCheckTest {
    private val channel = LiveChannel("ch", "source", "Source", "Channel", null, null, null, "group", "Group", 1, "https://example.invalid/live")
    private val settings = LiveTvSettings(parentalPin = "1234")

    @Before fun lockAgain() = ParentalControls.relock()

    @Test fun aChannelInALockedGroupNeedsThePinUntilItIsEntered() {
        val user = LiveUserState(lockedGroups = setOf("group"))
        assertEquals("group" to "Group", pinGroupFor(channel, settings, user))
        assertTrue(ParentalControls.unlock("group", "1234", settings))
        assertNull(pinGroupFor(channel, settings, user))
        ParentalControls.relock()
    }

    @Test fun withoutAPinOrALockNothingIsAsked() {
        assertNull(pinGroupFor(channel, settings, LiveUserState()))
        assertNull(pinGroupFor(channel, LiveTvSettings(), LiveUserState(lockedGroups = setOf("group"))))
    }
}
