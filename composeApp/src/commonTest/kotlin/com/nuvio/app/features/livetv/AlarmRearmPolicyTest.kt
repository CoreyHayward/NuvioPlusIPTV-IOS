package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.record.shouldSuppressAlreadyDueAlarmRearm
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlarmRearmPolicyTest {
    @Test
    fun suppressesImmediateCatchUpAfterThePriorTriggerPassed() {
        val now = 1_800_000_000_000L

        assertTrue(shouldSuppressAlreadyDueAlarmRearm(now - 60_000L, now + 1_000L, now))
    }

    @Test
    fun permitsFirstSchedulesAndFutureReschedules() {
        val now = 1_800_000_000_000L

        assertFalse(shouldSuppressAlreadyDueAlarmRearm(null, now + 1_000L, now))
        assertFalse(shouldSuppressAlreadyDueAlarmRearm(now + 60_000L, now + 60_000L, now))
        assertFalse(shouldSuppressAlreadyDueAlarmRearm(now - 60_000L, now + 60_000L, now))
    }
}
