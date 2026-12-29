package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SportsAlertAgeTest {
    private val now = 1_767_000_000_000L
    private val minute = 60_000L

    @Test fun lastNightsCopyRaisesNoAlert() {
        assertTrue(SportsAlertAge.recent(now - minute, now, watching = false))
        assertFalse(SportsAlertAge.recent(now - 8 * 60 * minute, now, watching = false))
        assertFalse(SportsAlertAge.recent(now - 8 * 60 * minute, now, watching = true))
        assertFalse(SportsAlertAge.recent(0L, now, watching = false))
    }

    @Test fun aCheckHeldBackWhileWatchingStillAlerts() {
        assertFalse(SportsAlertAge.recent(now - 20 * minute, now, watching = false))
        assertTrue(SportsAlertAge.recent(now - 20 * minute, now, watching = true))
    }

    @Test fun delayedScoresStayQuietUntilTheOldChangeHasPassed() {
        assertEquals(now + 2 * minute, SportsAlertAge.quietUntil(now, minute))
        assertEquals(now + minute, SportsAlertAge.quietUntil(now, -5))
    }
}
