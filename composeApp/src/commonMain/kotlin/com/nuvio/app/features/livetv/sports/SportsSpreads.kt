package com.nuvio.app.features.livetv.sports

import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.nuvio.app.features.livetv.model.LiveTvClock

/**
 * The point spread of each game ("KC -3.5"), as in the TV app (dwk001's SportsSpreads: change both together). Kept
 * beside the games rather than in them, so a line that moves is not a changed game; only what shows the line looks
 * here, and only with Point Spread on in Sports settings.
 *
 * Before a game it comes out of the scoreboards the app reads anyway. ESPN takes it off those once the game starts,
 * so for a started game that is on screen ([want]) the line it closed at is asked for, once (see [SportsSpreadLookup]).
 */
internal object SportsSpreads {
    /**
     * [home]: the home team's line, -3.5 when it is favoured by 3.5. [open]: the first line there was, when known.
     * [closed]: the line the game started at, which stays what it is.
     */
    data class Line(val home: Double, val startMs: Long, val open: Double? = null, val closed: Boolean = false)

    private const val KEEP_MS = 30 * 24 * 3_600_000L
    private const val SAME_GAME_MS = 12 * 3_600_000L
    private const val AHEAD_MS = 8 * 24 * 3_600_000L

    private val _lines = MutableStateFlow<Map<String, Line>>(emptyMap())
    /** By event id. */
    val lines: StateFlow<Map<String, Line>> = _lines.asStateFlow()

    /** Games on screen whose line isn't known: started ones the closing line of, others any at all. */
    val wanted = MutableSharedFlow<SportsEvent>(extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** [game] is on screen with its spread. */
    fun want(game: SportsEvent, now: Long = LiveTvClock.nowMs()) {
        if (missing(game, now)) wanted.tryEmit(game)
    }

    fun missing(game: SportsEvent, now: Long): Boolean = when (game.state) {
        GameState.LIVE, GameState.POST -> _lines.value[game.id]?.closed != true
        // No book has a line much further ahead.
        GameState.PRE -> game.id !in _lines.value && game.startMs < now + AHEAD_MS
        else -> false
    }

    /** Lines just read; the same numbers again change nothing. */
    fun learn(found: Map<String, Line>) {
        if (found.isEmpty()) return
        _lines.update { old ->
            val changed = found.mapValues { (id, line) -> newer(old[id], line) }.filter { (id, line) -> old[id] != line }
            if (changed.isEmpty()) old else old + changed
        }
    }

    private fun newer(old: Line?, new: Line): Line = when {
        old == null -> new
        // A scoreboard from before the start that is only read now. (A game moved to another day is a new one.)
        old.closed && !new.closed && abs(old.startMs - new.startMs) < SAME_GAME_MS -> old
        new.open == null -> new.copy(open = old.open)
        else -> new
    }

    /** [game]'s line in the scoreboard's [event] it was read from; null when ESPN gives none (yet), or it has started. */
    fun read(event: JSONObject, game: SportsEvent): Line? {
        if (game.state != GameState.PRE) return null
        val home = game.home?.team ?: return null
        val away = game.away?.team ?: return null
        val books = event.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("odds") ?: return null
        for (book in books.objs()) {
            val line = homeLine(book, home.abbr, away.abbr) ?: continue
            val open = book.optJSONObject("pointSpread")?.optJSONObject("home")?.optJSONObject("open")?.let { points(it, "line") }
            return Line(line, game.startMs, open)
        }
        return null
    }

    /**
     * [game]'s line in ESPN's own page of [odds] for it, which keeps the lines each book opened and closed at.
     * Seasons before 2025 have one line per book, without saying when it was from.
     */
    fun readOdds(odds: JSONObject, game: SportsEvent): Line? {
        val home = game.home?.team ?: return null
        val away = game.away?.team ?: return null
        // Not the lines a book gives during the game, which follow the score.
        val books = odds.optJSONArray("items").objs()
            .filterNot { DURING_GAME.containsMatchIn(it.optJSONObject("provider")?.optString("name").orEmpty()) }
        // Before the start nothing has closed yet, whatever stands there.
        if (game.state != GameState.PRE) for (book in books) {
            val close = moment(book, "close") ?: continue
            return Line(close, game.startMs, moment(book, "open"), closed = true)
        }
        for (book in books) {
            val line = homeLine(book, home.abbr, away.abbr) ?: moment(book, "current") ?: moment(book, "close") ?: continue
            return Line(line, game.startMs, moment(book, "open"), closed = game.state == GameState.POST)
        }
        return null
    }

    /** The home team's line at "open", "close" or "current". */
    private fun moment(book: JSONObject, name: String): Double? {
        fun side(key: String) = book.optJSONObject(key)?.optJSONObject(name)?.optJSONObject("pointSpread")
            ?.let { points(it, "american") ?: points(it, "alternateDisplayValue") }
        return side("homeTeamOdds") ?: side("awayTeamOdds")?.let { 0.0 - it }
    }

    /** "-3.5", "+7", "PK". */
    private fun points(from: JSONObject, name: String): Double? {
        val text = from.optString(name).trim()
        if (EVEN.matches(text)) return 0.0
        return text.removePrefix("+").toDoubleOrNull()?.takeIf { abs(it) < MONEY_LINE }?.plus(0.0)
    }

    /**
     * "spread" is the home team's number. "details" names the favourite ("KC -3.5"), so when it gives the same number
     * it settles whose it is; in hockey, baseball and soccer it is the money line instead ("COL -162").
     */
    private fun homeLine(book: JSONObject, home: String, away: String): Double? {
        val spread = book.optDouble("spread").takeIf { !it.isNaN() && abs(it) < MONEY_LINE }
        val (team, points) = FAVOURITE.matchEntire(book.optString("details").trim())?.destructured ?: return spread
        val number = points.removePrefix("+").toDouble()
        return when {
            abs(number) >= MONEY_LINE || (spread != null && abs(spread) != abs(number)) -> spread
            team.equals(home, ignoreCase = true) -> number
            team.equals(away, ignoreCase = true) -> -number
            else -> spread
        }
    }

    private val FAVOURITE = Regex("""^(\S+) ([+-]\d+(?:\.\d+)?)$""")
    private val EVEN = Regex("PK|PICK|EVEN", RegexOption.IGNORE_CASE)
    private val DURING_GAME = Regex("""\bLive\b""", RegexOption.IGNORE_CASE)
    /** A money line is at least 100 either way, and no spread comes near it. */
    private const val MONEY_LINE = 100.0

    /** "KC -3.5": the favourite and what it gives. "PK" when neither is favoured. */
    fun label(game: SportsEvent, line: Line): String? = label(game, line.home)

    /** What the line opened at, the same way; null when not known. */
    fun openLabel(game: SportsEvent, line: Line): String? = line.open?.let { label(game, it) }

    private fun label(game: SportsEvent, home: Double): String? {
        val favourite = (if (home <= 0) game.home else game.away)?.team ?: return null
        if (home == 0.0) return "PK"
        return "${favourite.abbr.ifBlank { favourite.name }} -${number(home)}"
    }

    /** 3.0 as "3", 3.5 as "3.5"; without its sign. */
    fun number(points: Double): String = abs(points).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }

    /**
     * How many points the home team is past the spread at the score as it stands: below 0 the away team is covering,
     * 0 is a push. Null without a score to go by.
     */
    fun margin(game: SportsEvent, line: Line): Double? {
        if (!game.hasScore) return null
        // Bets on soccer end with the 90 minutes, and a score after extra time no longer says what it was then.
        if (SportsCatalog.league(game.leagueId)?.sport == Sport.FOOTBALL && EXTRA_TIME.containsMatchIn(game.status.orEmpty())) return null
        val home = game.home?.score?.trim()?.toDoubleOrNull() ?: return null
        val away = game.away?.score?.trim()?.toDoubleOrNull() ?: return null
        return home - away + line.home
    }

    /** How the favourite is doing against the spread. */
    enum class Cover { YES, NO, PUSH }

    /** Null without a score to go by, or without a favourite to say it of. */
    fun cover(game: SportsEvent, line: Line): Cover? {
        val margin = margin(game, line) ?: return null
        return when {
            line.home == 0.0 -> null
            margin == 0.0 -> Cover.PUSH
            (margin > 0) == (line.home < 0) -> Cover.YES
            else -> Cover.NO
        }
    }

    /** "AET", "FT-Pens", and the clock during it ("105'"; the end of a normal game is "90'+4'"). */
    private val EXTRA_TIME = Regex("""AET|\bET\b|pen|extra|^(?:9[1-9]|1\d\d)'""", RegexOption.IGNORE_CASE)

    fun encode(lines: Map<String, Line>): String = JSONObject().apply {
        lines.forEach { (id, l) -> put(id, JSONArray().put(l.home).put(l.startMs).put(l.open ?: JSONObject.NULL).put(l.closed)) }
    }.toString()

    /** Lines saved by [encode], without games long over. What was read since the app started is newer and stays. */
    fun load(text: String, now: Long) {
        val saved = JSONObject(text)
        val kept = HashMap<String, Line>()
        saved.keys().forEach { id ->
            val l = saved.optJSONArray(id) ?: return@forEach
            val home = l.optString(0).toDoubleOrNull() ?: return@forEach
            val line = Line(home, l.optLong(1), l.optString(2).toDoubleOrNull(), l.opt(3) == true)
            if (line.startMs > now - KEEP_MS) kept[id] = line
        }
        _lines.update { read -> kept + read.mapValues { (id, line) -> newer(kept[id], line) } }
    }
}

/**
 * Asks for the line of games as they come on screen without one: one small request a game, three at a time, and never
 * again once it is known. Answers go out together, because each time the cards on screen are drawn again.
 *
 * [ask]: a game's line, or null when ESPN has none for it; throws when it couldn't be reached.
 */
internal class SportsSpreadLookup(
    private val scope: CoroutineScope,
    private val now: () -> Long = { LiveTvClock.nowMs() },
    private val scoreboardsMs: Long = 10_000L,
    private val ask: suspend (SportsEvent) -> SportsSpreads.Line?,
) {
    /** Everything below is only touched on this one lane. */
    private val lane = Dispatchers.Default.limitedParallelism(1)
    /** When a game may be asked for again. */
    private val again = HashMap<String, Long>()
    private val found = HashMap<String, SportsSpreads.Line>()
    private val gate = Semaphore(3)
    private var publishing = false

    fun want(game: SportsEvent) {
        scope.launch(lane) { look(game) }
    }

    private suspend fun look(game: SportsEvent) {
        if (!SportsSpreads.missing(game, now()) || (again[game.id] ?: 0L) > now()) return
        // Also what stops a second request while this one is under way, and how soon a failed one is tried again.
        again[game.id] = now() + RETRY_MS
        if (game.state == GameState.PRE) {
            // The scoreboards are asked for as the page opens, and have most of them.
            delay(scoreboardsMs)
            if (!SportsSpreads.missing(game, now())) return
        }
        val line = try {
            gate.withPermit { ask(game) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        if (line?.closed != true) again[game.id] = now() + when (game.state) {
            GameState.LIVE -> LIVE_MS
            GameState.PRE -> AHEAD_MS
            else -> OVER_MS
        }
        // Without a closing line, the last one the app saw before the start is as good.
        if (line == null || (!line.closed && SportsSpreads.lines.value[game.id] != null)) return
        found[game.id] = line
        if (publishing) return
        publishing = true
        try {
            delay(TOGETHER_MS)
        } finally {
            publishing = false
        }
        val batch = HashMap(found)
        found.clear()
        SportsSpreads.learn(batch)
    }

    private companion object {
        const val RETRY_MS = 2 * 60_000L
        const val LIVE_MS = 15 * 60_000L
        const val AHEAD_MS = 3_600_000L
        const val OVER_MS = 12 * 3_600_000L
        const val TOGETHER_MS = 300L
    }
}
