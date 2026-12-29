package com.nuvio.app.features.livetv.ondemand

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class SeriesDetailsTest {
    private val day = 24 * 3_600_000L

    @Test fun seasonsSentAsAListAreNumberedByTheirPlace() {
        val list = Json.parseToJsonElement("""{"episodes":[[{"id":"1"}],[{"id":"2"},{"id":"3"}]]}""").jsonObject
        assertEquals(setOf("0", "1"), xtreamSeasons(list)?.keys)
        val usual = Json.parseToJsonElement("""{"episodes":{"4":[{"id":"1"}]}}""").jsonObject
        assertEquals(setOf("4"), xtreamSeasons(usual)?.keys)
    }

    @Test fun aSeriesIsAskedForAgainAfterADayAndAMovieIsNot() {
        assertTrue(detailsStale(VodKind.SERIES, 0L, day))
        assertFalse(detailsStale(VodKind.SERIES, 1L, day))
        assertFalse(detailsStale(VodKind.MOVIE, 0L, 10 * day))
    }

    @Test fun aSavedPlaceNamesItsProviderTitle() {
        assertEquals("movie:pl:7", OnDemandPlayback.uidOf("livetv-ondemand:movie:pl:7"))
        assertEquals("series:pl:7", OnDemandPlayback.uidOf("livetv-ondemand:series:pl:7:2:5"))
        assertNull(OnDemandPlayback.uidOf("tt1234567:2:5"))
    }
}
