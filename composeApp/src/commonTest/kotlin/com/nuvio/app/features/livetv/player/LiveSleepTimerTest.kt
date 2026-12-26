package com.nuvio.app.features.livetv.player

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveSleepTimerTest {
    private val now = 1_800_000_000_000L
    private val min = 60_000L

    @AfterTest
    fun off() = LiveSleepTimer.set(null, now)

    @Test
    fun itComesDueOnceAfterTheMinutesPicked() {
        LiveSleepTimer.set(30, now)
        assertEquals(30, LiveSleepTimer.minutesLeft(now))
        assertEquals(1, LiveSleepTimer.minutesLeft(now + 29 * min + 1))
        assertFalse(LiveSleepTimer.takeIfDue(now + 30 * min - 1))
        assertTrue(LiveSleepTimer.takeIfDue(now + 30 * min))
        assertFalse(LiveSleepTimer.takeIfDue(now + 31 * min))
        assertNull(LiveSleepTimer.minutesLeft(now))
    }

    @Test
    fun offNeverComesDue() {
        LiveSleepTimer.set(15, now)
        LiveSleepTimer.set(null, now)
        assertFalse(LiveSleepTimer.takeIfDue(now + 60 * min))
    }
}
