package com.nuvio.app.features.livetv.sports

import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/** The TV app's rules for the point spread (its SportsSpreadsTest), on the phone's own reading of the feeds. */
class SportsSpreadsTest {
    private val nfl = SportsCatalog.league("football/nfl")!!
    private val nhl = SportsCatalog.league("hockey/nhl")!!

    /** KC at home to DEN. Each test uses its own [id]: the lines are kept for the whole app. */
    private fun board(id: String, odds: String?, state: String = "pre", home: String = "0", away: String = "0", detail: String = "x") = """{"events":[{"id":"$id","date":"2026-12-27T18:00Z","name":"Denver at Kansas City",
        "status":{"type":{"name":"STATUS","state":"$state","shortDetail":"$detail"}},
        "competitions":[{"id":"$id","status":{"type":{"name":"STATUS","state":"$state","shortDetail":"$detail"}},
        "competitors":[{"homeAway":"home","score":"$home","team":{"id":"12","name":"Chiefs","displayName":"Kansas City Chiefs","abbreviation":"KC"}},
        {"homeAway":"away","score":"$away","team":{"id":"7","name":"Broncos","displayName":"Denver Broncos","abbreviation":"DEN"}}]
        ${if (odds == null) "" else ",\"odds\":$odds"}}]}]}"""

    private fun game(id: String, state: String, home: String = "0", away: String = "0", detail: String = "x", league: League = nfl): SportsEvent =
        SportsFeeds.parseScoreboard(league, board(id, null, state, home, away, detail)).single()

    private fun shown(id: String, odds: String?, state: String = "pre", league: League = nfl): String? {
        val game = SportsFeeds.parseScoreboard(league, board(id, odds, state)).single()
        return SportsSpreads.lines.value[game.id]?.let { SportsSpreads.label(game, it) }
    }

    private fun book(details: String?, spread: String?) = """[{"provider":{"name":"DraftKings"},
        ${details?.let { "\"details\":\"$it\"," }.orEmpty()}${spread?.let { "\"spread\":$it," }.orEmpty()}
        "pointSpread":{"home":{"open":{"line":"-2.5","odds":"-115"},"close":{"line":"-3.5"}}}}]"""

    @Test
    fun `the favourite and its points are shown`() {
        assertEquals("KC -3.5", shown("1", book("KC -3.5", "-3.5")))
        assertEquals("DEN -3", shown("2", book("DEN -3.0", "3.0")))
        assertEquals("DEN -7", shown("3", book("DEN -7", "-7.0")))
        assertEquals("KC -10", shown("5", book(null, "-10")))
        assertEquals("PK", shown("6", book("EVEN", "0.0")))
        assertEquals("KC -1.5", shown("11", book("KC -162", "-1.5"), league = nhl))
        assertNull(shown("13", book("KC -162", null), league = nhl))
        assertNull(shown("21", null))
        assertEquals("KC -4", shown("25", """[null,{"spread":-4.0}]"""))
    }

    @Test
    fun `the last line from before the start stays`() {
        assertEquals("KC -4.5", shown("31", book("KC -4.5", "-4.5")))
        assertEquals("KC -4.5", shown("31", null, state = "in"))
        assertEquals("KC -4.5", shown("31", book("DEN -9.5", "9.5"), state = "in"))
        val before = SportsSpreads.lines.value
        shown("31", book("KC -4.5", "-4.5"))
        assertSame(before, SportsSpreads.lines.value)
        assertNull(shown("32", book("KC -3.5", "-3.5"), state = "in"))
    }

    @Test
    fun `a started game's line is the one it closed at`() {
        fun at(p: String) = """{"pointSpread":{"american":"$p"}}"""
        fun odds(g: SportsEvent, vararg books: String) = SportsSpreads.readOdds(JSONObject("""{"items":[${books.joinToString(",")}]}"""), g)
        val live = game("81", "in")
        val dk = """{"provider":{"name":"DraftKings"},"homeTeamOdds":{"open":${at("-2.5")},"close":${at("-3.5")}}}"""
        val inGame = """{"provider":{"name":"DraftKings - Live Odds"},"homeTeamOdds":{"close":${at("-13.5")}}}"""
        assertEquals(SportsSpreads.Line(-3.5, live.startMs, -2.5, closed = true), odds(live, inGame, dk))
        assertNull(odds(live, inGame))
        assertEquals(SportsSpreads.Line(-3.5, live.startMs, 0.0, closed = true), odds(live, """{"homeTeamOdds":{},"awayTeamOdds":{"close":${at("+3.5")},"open":${at("EVEN")}}}"""))
        assertEquals(false, odds(game("84", "pre"), dk)?.closed)
        assertNull(SportsSpreads.readOdds(JSONObject("{}"), live))
    }

    @Test
    fun `who covers`() {
        fun cover(line: Double, home: String, away: String, state: String = "in") = SportsSpreads.cover(game("101", state, home, away), SportsSpreads.Line(line, 0))
        assertEquals(SportsSpreads.Cover.YES, cover(-3.5, "24", "20", "post"))
        assertEquals(SportsSpreads.Cover.NO, cover(-3.5, "23", "20", "post"))
        assertEquals(SportsSpreads.Cover.PUSH, cover(-3.0, "23", "20", "post"))
        assertEquals(SportsSpreads.Cover.YES, cover(7.0, "10", "20"))
        assertNull(cover(0.0, "14", "20"))
        assertNull(cover(-3.5, "0", "0", "pre"))
        val soccer = SportsCatalog.league("soccer/eng.1")!!
        fun soccer(state: String, detail: String) = SportsSpreads.cover(game("111", state, "2", "1", detail, soccer), SportsSpreads.Line(-0.5, 0))
        assertEquals(SportsSpreads.Cover.YES, soccer("in", "90'+4'"))
        assertNull(soccer("post", "AET"))
        assertNull(soccer("in", "105'"))
    }

    @Test
    fun `lines outlive a restart, without games long over`() {
        val day = 24 * 3_600_000L
        val now = 1_800_000_000_000L
        val line = SportsSpreads.Line(2.0, now, open = -1.0, closed = true)
        SportsSpreads.load(SportsSpreads.encode(mapOf("v2" to line, "v3" to SportsSpreads.Line(-3.5, now), "old" to SportsSpreads.Line(-1.0, now - 30 * day))), now)
        assertEquals(line, SportsSpreads.lines.value["v2"])
        assertEquals(SportsSpreads.Line(-3.5, now), SportsSpreads.lines.value["v3"])
        assertFalse("old" in SportsSpreads.lines.value)
    }

    @Test
    fun `off until it is switched on`() {
        assertFalse(SportsSettings.fromJson("{}").showSpread)
        assertTrue(SportsSettings.fromJson(SportsSettings(showSpread = true).toJson()).showSpread)
    }

    @Test
    fun `a game is asked for once, and again only later when that failed`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob())
        val asked = AtomicInteger()
        var clock = 1_800_000_000_000L
        try {
            val good = game("201", "in", "3", "0")
            val lookup = SportsSpreadLookup(scope, { clock }) { asked.incrementAndGet(); SportsSpreads.Line(-3.5, it.startMs, closed = true) }
            repeat(3) { lookup.want(good) }
            delay(900)
            assertEquals(1, asked.get())
            assertEquals(-3.5, SportsSpreads.lines.value[good.id]?.home)
            lookup.want(good)
            delay(100)
            assertEquals(1, asked.get())

            val bad = game("202", "in", "3", "0")
            val failing = SportsSpreadLookup(scope, { clock }) { asked.incrementAndGet(); throw IllegalStateException("timed out") }
            failing.want(bad)
            delay(200)
            failing.want(bad)
            delay(200)
            assertEquals(2, asked.get())
            clock += 3 * 60_000L
            failing.want(bad)
            delay(200)
            assertEquals(3, asked.get())
        } finally {
            scope.cancel()
        }
    }
}
