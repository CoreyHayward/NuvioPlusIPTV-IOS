package com.nuvio.app.features.livetv

import androidx.compose.ui.unit.Constraints
import com.nuvio.app.features.livetv.ui.maxGuideHoursBack
import org.junit.Test
import kotlin.test.*

class GuideSpanTest {
    @Test fun twoWeeksStillFitsWhereItAlreadyDid() {
        for (density in listOf(2.625f, 3f)) assertTrue(maxGuideHoursBack(240 * density) >= 14 * 24, "density $density")
    }

    @Test fun theLongestGuideStillFitsInOneRow() {
        for (density in listOf(2f, 2.625f, 3f, 3.5f, 4f)) {
            val hourPx = 240 * density
            val width = ((maxGuideHoursBack(hourPx) + 25) * hourPx).toInt()
            // The widest row the guide draws, at its tallest (88 dp).
            Constraints.fixed(width, (88 * density).toInt())
            assertTrue(maxGuideHoursBack(hourPx) >= 7 * 24, "a week at density $density")
        }
    }
}
