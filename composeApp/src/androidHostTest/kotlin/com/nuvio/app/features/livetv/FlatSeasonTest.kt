package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.ondemand.VodEpisode
import com.nuvio.app.features.livetv.ondemand.flatListCovers
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A provider copy with one season only must not stand in for a different season. */
class FlatSeasonTest {
    private fun list(season: Int, count: Int) = (1..count).map { VodEpisode(season, it, "$season-$it", "mp4", "", null, null, "") }

    @Test fun onlyAFlatListStandsForAnotherSeason() {
        assertTrue(flatListCovers(list(0, 10), 1))
        assertFalse(flatListCovers(list(1, 10), 3))
        assertFalse(flatListCovers(list(2, 10), 3))
        assertTrue(flatListCovers(list(1, 200), 3))
        assertTrue(flatListCovers(list(2024, 10), 3))
        assertFalse(flatListCovers(list(1, 10) + list(2, 10), 3))
    }
}
