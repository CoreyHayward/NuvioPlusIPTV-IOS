package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.EpgAssignment
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuidePicksTest {
    private val pick = EpgAssignment("mine", "news.tv")

    @Test
    fun aPickCountsWhileItsGuideIsInUse() {
        assertTrue(guidePickCounts(pick, setOf("mine", "other")))
    }

    @Test
    fun aPickFromADeletedOrSwitchedOffGuideDoesNot() {
        assertFalse(guidePickCounts(pick, setOf("other")))
    }

    @Test
    fun noGuideStaysNoGuide() {
        assertTrue(guidePickCounts(EpgAssignment.None, setOf("other")))
    }

    @Test
    fun nothingIsThrownAwayBeforeTheGuidesAreKnown() {
        assertTrue(guidePickCounts(pick, emptySet()))
    }
}
