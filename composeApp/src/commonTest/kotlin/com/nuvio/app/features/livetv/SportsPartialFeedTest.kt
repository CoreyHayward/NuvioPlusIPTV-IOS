package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.sports.FeedReply
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.feedGames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SportsPartialFeedTest {
    private fun game(id: String, day: Long) =
        SportsEvent(id, "nba", day, true, GameState.PRE, id, null, null, null, null)

    // A game's "start time" doubles as its day, and a reply is the ids of its games.
    private val day = { ms: Long -> ms.toString() }
    private fun parse(raw: String): List<SportsEvent> {
        require(raw != "broken")
        return raw.split(",").filter { it.isNotEmpty() }.map { game(it, it.substringBefore('-').toLong()) }
    }

    private val wanted = listOf("1", "2", "3")
    private val before = listOf(game("1-a", 1), game("2-a", 2), game("3-a", 3))

    @Test
    fun allDaysAnsweringReplacesWhatWasThere() {
        val read = feedGames(listOf(FeedReply("1", "1-b"), FeedReply("2", ""), FeedReply("3", "3-b")), wanted, before, day, ::parse)
        assertEquals(listOf("1-b", "3-b"), read.events.map { it.id })
        assertTrue(read.complete)
    }

    @Test
    fun aDayThatFailedOrDidNotParseKeepsItsGames() {
        val read = feedGames(listOf(FeedReply("1", "1-b"), FeedReply("3", "broken")), wanted, before, day, ::parse)
        assertEquals(listOf("1-b", "2-a", "3-a"), read.events.map { it.id })
        assertTrue(read.answered)
        assertFalse(read.complete)
    }

    @Test
    fun nothingReadableIsNotAnAnswer() {
        val read = feedGames(listOf(FeedReply("1", "broken")), wanted, before, day, ::parse)
        assertFalse(read.answered)
        assertEquals(before.map { it.id }, read.events.map { it.id })
    }

    @Test
    fun theFeedsOwnChoiceOfDaysCoversOnlyTheDaysItHas() {
        val read = feedGames(listOf(FeedReply(null, "2-b")), wanted, before, day, ::parse)
        assertEquals(listOf("1-a", "2-b", "3-a"), read.events.map { it.id })
    }
}
