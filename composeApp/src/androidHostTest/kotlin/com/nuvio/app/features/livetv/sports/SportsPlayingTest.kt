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

    @Test fun aBackupShowsThePickedGameNotWhatElseIsOnThatChannel() {
        // The reported case: a network's channel is listed for Packers at Bears and Bengals at Colts.
        val packers = game.copy(id = "packers", title = "Packers at Bears", state = GameState.PRE, startMs = 100_000_000)
        val bengals = game.copy(id = "bengals", title = "Bengals at Colts")
        fun station(key: String, how: MatchReason) =
            ChannelMatch(feed.copy(key = key, name = key), 90, how, null, null, false)
        val network = station("nfl", MatchReason.ChannelName)
        val networkHint = station("nfl", MatchReason.ListedByEspn("NFL Network"))
        val colts = station("colts", MatchReason.ChannelName)
        val matches = mapOf("bengals" to listOf(networkHint, colts), "packers" to listOf(network, station("bears", MatchReason.ChannelName)))
        val events = listOf(bengals, packers)

        assertEquals("packers", backupGame("nfl", events, matches, "packers", 1_000)?.id)
        assertEquals("bears", sameGameBackup(packers, "nfl", matches, emptySet())?.key)
        // No other channel shows the picked game: nothing, never one named for the other game.
        val only = matches + ("packers" to listOf(network, station("colts", MatchReason.ListedByEspn("NFL Network"))))
        assertNull(sameGameBackup(packers, "nfl", only, emptySet()))
        // Nothing picked and one game on: that one. Two on, neither named by the channel: none.
        assertEquals("bengals", backupGame("nfl", events, matches, null, 1_000)?.id)
        val both = mapOf("bengals" to listOf(networkHint), "packers" to listOf(networkHint))
        assertNull(backupGame("nfl", listOf(bengals, packers.copy(state = GameState.LIVE)), both, null, 1_000))
    }
}
