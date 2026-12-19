/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsPlayingTest {
    private val game = SportsEvent("a", "nhl", 100, true, GameState.LIVE, "Kings at Penguins", null, null, null, null)
    private val feed = LiveChannel("espn", "p", "Provider", "ESPN", null, null, null, "g", "Sports", 1, "")
    private val guide = ChannelMatch(feed, 95, MatchReason.Guide(game.title), EpgProgram(100, 200, game.title), null, false)
    private val named = guide.copy(how = MatchReason.ChannelName, program = null)

    private val games = listOf(game, game.copy(id = "b"))
    private fun resolve(one: ChannelMatch, two: ChannelMatch = named, pick: String? = null, now: Long = 150) =
        playingEventId(feed.key, games, mapOf("a" to listOf(one), "b" to listOf(two)), now, pick)

    @Test fun requiresUniqueLiveEvidence() {
        assertNull(resolve(named, named))
        assertNull(resolve(guide, guide))
        assertNull(resolve(named.copy(how = MatchReason.ListedByEspn("ESPN")), guide.copy(program = null)))
        assertNull(resolve(guide.copy(score = 52), named.copy(score = 52)))
        assertEquals("a", resolve(guide, named, now = 100))
        assertEquals("b", resolve(guide, named, now = 200))
        assertEquals("b", resolve(guide, named, pick = "b"))
        assertNull(playingEventId(feed.key, listOf(game.copy(state = GameState.POST)), emptyMap(), 220, "a"))
    }
}
