/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicPicksTest {
    private fun song(id: String) = Song(id, id, "Artist", null)

    @Test fun aSongPickedWhileTypingPlaysFromTheSongsShown() {
        val old = MusicSearchState(
            query = "new",
            submitted = false,
            rows = listOf(SearchResult.Track(song("old"))),
            typeahead = listOf(SearchResult.Track(song("a")), SearchResult.Track(song("b"))),
        )
        assertEquals(listOf(song("a"), song("b")) to 1, old.queueFrom(song("b")))
        assertEquals(listOf(song("old")) to 0, old.copy(submitted = true).queueFrom(song("old")))
        assertEquals(listOf(song("gone")) to 0, old.queueFrom(song("gone")))
    }
}
