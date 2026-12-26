package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.parental.ParentalControls
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RenameGroupLockTest {
    private val pin = LiveTvSettings(parentalPin = "0000", lockAdultContent = true)

    private fun needs(old: String, new: String?, s: LiveTvSettings = pin, locked: Boolean = false) =
        ParentalControls.renameNeedsOwnLock(old, new, s, locked)

    @Test fun aGroupLockedForItsNameKeepsALockWhenRenamed() {
        assertTrue(needs("Adults", "Late Night"))
        // Still locked for its name, locked by hand already, or never locked.
        assertFalse(needs("Adults", "Adults 2"))
        assertFalse(needs("Adults", "Late Night", locked = true))
        assertFalse(needs("News", "Late Night"))
        assertFalse(needs("Adults", " "))
        assertFalse(needs("Adults", null))
        assertFalse(needs("Adults", "Late Night", pin.copy(lockAdultContent = false)))
        assertFalse(needs("Adults", "Late Night", pin.copy(parentalPin = "")))
    }

    @Test fun aGroupOpenedWithThePinStillKeepsALockWhenRenamed() {
        try {
            assertTrue(ParentalControls.unlock("custom:opened", "0000", pin))
            assertTrue(needs("Adults", "Late Night"))
        } finally {
            ParentalControls.relock()
        }
    }
}
