package com.nuvio.app.features.livetv.home

import com.nuvio.app.features.livetv.ondemand.OnDemandTidyList
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyParts
import com.nuvio.app.features.livetv.ondemand.TidySavedCard
import com.nuvio.app.features.livetv.ondemand.TidySavedPage
import com.nuvio.app.features.livetv.ondemand.TidySavedPages
import com.nuvio.app.features.livetv.ondemand.TidySavedRow
import com.nuvio.app.features.livetv.ondemand.VodKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TidyHomeRowsTest {
    /** Rows sync with the TV app, so these texts can't change. */
    @Test fun sourcesAreTheTvAppsOwn() {
        assertEquals("tidy:list:trend:movie", TidyHomeRows.list(OnDemandTidyList.TRENDING, VodKind.MOVIE))
        assertEquals("tidy:list:popular:series", TidyHomeRows.list(OnDemandTidyList.POPULAR, VodKind.SERIES))
        assertEquals("tidy:list:top:movie", TidyHomeRows.list(OnDemandTidyList.TOP_RATED, VodKind.MOVIE))
        assertEquals("tidy:genre:scifi:series", TidyHomeRows.genre("scifi", VodKind.SERIES))
        assertEquals("tidy:dir:525", TidyHomeRows.director(525))
        assertEquals("tidy:genres", TidyHomeRows.GENRES)
        assertEquals("tidy:directors", TidyHomeRows.DIRECTORS)
    }

    @Test fun sourcesReadBackAndOpenTheirOwnPage() {
        assertEquals(TidyHomeRow.Listed(OnDemandTidyList.TOP_RATED, VodKind.SERIES), TidyHomeRows.of("tidy:list:top:series"))
        assertEquals(TidyHomeRow.Genre("horror", VodKind.MOVIE), TidyHomeRows.of("tidy:genre:horror:movie"))
        assertEquals(TidyHomeRow.Director(525), TidyHomeRows.of("tidy:dir:525"))
        assertEquals("list:trend" to VodKind.MOVIE, TidyHomeRows.folderOf("tidy:list:trend:movie"))
        assertEquals("genre:horror" to VodKind.SERIES, TidyHomeRows.folderOf("tidy:genre:horror:series"))
        assertEquals("dir525" to VodKind.MOVIE, TidyHomeRows.folderOf("tidy:dir:525"))
        assertNull(TidyHomeRows.folderOf(TidyHomeRows.GENRES))
    }

    @Test fun anythingUnknownOrAdultShowsNothing() {
        listOf("group:movie:p:1", "tidy:list:newer:movie", "tidy:list:trend", "tidy:genre:__adult:movie", "tidy:genre:horror:other", "tidy:dir:x", "tidy:dir:0", "tidy:future")
            .forEach { assertNull(TidyHomeRows.of(it), it) }
    }

    @Test fun genreTilesCoverMoviesAndSeriesOnceWithOtherLast() {
        val tiles = HomeTidyRowsData.genreTiles(mapOf(VodKind.MOVIE to listOf("action", "__other"), VodKind.SERIES to listOf("action", "reality", "__other")))
        assertEquals(listOf("genre:action", "genre:reality", "genre:__other"), tiles.map { it.folder })
        assertEquals(listOf(VodKind.MOVIE, VodKind.SERIES, VodKind.MOVIE), tiles.map { it.kind })
    }

    @Test fun onlyTheListsARowNeedsAreFetched() {
        val trending = HomeTidyRowsData.notNeeded(listOf(TidyHomeRow.Listed(OnDemandTidyList.TRENDING, VodKind.MOVIE)))
        assertTrue(OnDemandTidyParts.of(OnDemandTidyList.TRENDING) !in trending)
        assertEquals(setOf("part:popular", "part:top", OnDemandTidyParts.GENRES, OnDemandTidyParts.DIRECTORS), trending)
        assertEquals(5, HomeTidyRowsData.notNeeded(listOf(TidyHomeRow.Director(1))).size)
    }

    @Test fun savedPagesKeepTheNewestAndReplaceTheirOwn() {
        fun page(n: Int) = TidySavedPage(rows = mapOf("trend" to TidySavedRow("$n", listOf(TidySavedCard("movie:p:$n")))))
        var pages = TidySavedPages()
        (1..8).forEach { pages = pages.with("s$it", page(it)) }
        assertEquals((3..8).map { "s$it" }, pages.pages.keys.toList())
        pages = pages.with("s3", page(30))
        assertEquals("30", pages.pages["s3"]?.rows?.get("trend")?.stamp)
        assertEquals("s3", pages.pages.keys.last())
        assertEquals(6, pages.pages.size)
    }
}
