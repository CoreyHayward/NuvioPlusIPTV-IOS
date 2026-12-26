package com.nuvio.app.features.livetv.sports

/** One day's (or month's) answer from a scores feed. [period] is null when the feed picked the days itself. */
internal class FeedReply(val period: String?, val raw: String)

/**
 * The games in a set of replies. [answered]: at least one reply could be read. [complete]: every
 * period asked for did, so the replies say everything there is to say.
 */
internal class FeedGames(val events: List<SportsEvent>, val answered: Boolean, val complete: Boolean)

/**
 * Reads [replies] to a request for the periods in [wanted]. A period that didn't answer, or whose
 * answer couldn't be read, keeps the games it had in [before]: a failed request is not an empty day.
 */
internal fun feedGames(
    replies: List<FeedReply>,
    wanted: List<String>,
    before: List<SportsEvent>,
    periodOf: (Long) -> String,
    parse: (String) -> List<SportsEvent>,
): FeedGames {
    val read = replies.mapNotNull { reply -> runCatching { parse(reply.raw) }.getOrNull()?.let { reply.period to it } }
    val fresh = read.flatMap { it.second }.distinctBy { it.id }
    val covered = read.flatMapTo(HashSet()) { (period, games) ->
        if (period != null) listOf(period) else games.map { periodOf(it.startMs) }
    }
    val missing = wanted.filterNot { it in covered }.toSet()
    val ids = fresh.mapTo(HashSet()) { it.id }
    val kept = before.filter { it.id !in ids && periodOf(it.startMs) in missing }
    val events = if (kept.isEmpty()) fresh else (fresh + kept).sortedBy { it.startMs }
    return FeedGames(events, answered = read.isNotEmpty(), complete = missing.isEmpty())
}
