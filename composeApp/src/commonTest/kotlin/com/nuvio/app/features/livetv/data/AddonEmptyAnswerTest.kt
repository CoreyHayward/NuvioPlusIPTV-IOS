package com.nuvio.app.features.livetv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A list that had channels and now answers with none: kept at first, believed once it goes on. */
class AddonEmptyAnswerTest {
    private val start = 1_767_000_000_000L
    private val minute = 60_000L

    @Test fun anEmptyListIsBelievedOnTheThirdAnswerAfterAnHour() {
        val first = AddonChannels.emptyAnswer(null, start)
        assertEquals("1|$start", first)
        val second = AddonChannels.emptyAnswer(first, start + 40 * minute)
        assertEquals("2|$start", second)
        assertNull(AddonChannels.emptyAnswer(second, start + 80 * minute))
    }

    @Test fun aFewQuickAnswersAreNotEnough() {
        var kept: String? = null
        for (i in 0..5) kept = AddonChannels.emptyAnswer(kept, start + i * minute)
        assertEquals("6|$start", kept)
    }
}
