package com.nuvio.app.features.livetv.calendar

import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.buildContinueWatchingEpisodeSubtitle
import com.nuvio.app.features.livetv.data.CivilTime
import com.nuvio.app.features.livetv.data.LiveTvTimeZones
import kotlin.time.Instant

/**
 * The Calendar on Home, using Nuvio's own Continue Watching cards:
 *  - a "new episode" card for shows you follow whose next episode is out and unwatched, and
 *  - the next episode of each followed show in the Upcoming row (when it hasn't aired yet).
 * A show Continue Watching already has a card for keeps its own card.
 */
internal object CalendarHomeFeed {
    private const val DAY = 24 * 3_600_000L

    /** When the Calendar says an episode airs: the instant, and the date as cards read it (only the day when no time is known). */
    class Airing(val atMs: Long, val released: String)

    @kotlin.concurrent.Volatile private var read: Pair<List<CalendarEntry>, Map<String, Airing>> = emptyList<CalendarEntry>() to emptyMap()

    private fun key(contentId: String, season: Int?, episode: Int?) = "$contentId|$season|$episode"

    /** The Calendar's airing times by episode, worked out once for each list of [entries]. */
    fun airings(entries: List<CalendarEntry>): Map<String, Airing> {
        read.let { if (it.first === entries) return it.second }
        val out = HashMap<String, Airing>()
        for (e in entries) {
            if (e.kind != CalendarKind.EPISODE || e.season == null || e.episode == null) continue
            val airing = Airing(e.airMs ?: e.dayMs, e.airMs?.let { Instant.fromEpochMilliseconds(it).toString() } ?: isoDay(e.dayMs))
            out[key(e.contentId, e.season, e.episode)] = airing
            e.videoId?.takeIf { it.isNotBlank() }?.let { out[it] = airing }
        }
        read = entries to out
        return out
    }

    private fun isoDay(ms: Long): String = CivilTime.at(ms, LiveTvTimeZones.SYSTEM).let { t ->
        "${t.year.toString().padStart(4, '0')}-${t.month.toString().padStart(2, '0')}-${t.day.toString().padStart(2, '0')}"
    }

    /** The Calendar's airing time of an episode, by its show or its own id ("tt1234567:1:8"); null when it has none. */
    fun airingOf(airings: Map<String, Airing>, videoId: String?, season: Int?, episode: Int?, contentId: String? = null): Airing? {
        if (airings.isEmpty()) return null
        videoId?.let { id -> airings[id]?.let { return it } }
        if (season == null || episode == null) return null
        contentId?.let { id -> airings[key(id, season, episode)]?.let { return it } }
        val show = videoId?.takeIf { it.endsWith(":$season:$episode") }?.removeSuffix(":$season:$episode") ?: return null
        return airings[key(show, season, episode)]
    }

    /**
     * Nuvio's own next-episode cards with the Calendar's airing times: an add-on's date can be a day off, which
     * showed tomorrow's episode as out today. [lastWatched] places a card that turns out not to be out yet.
     */
    fun withAirings(
        items: Map<String, Pair<Long, ContinueWatchingItem>>,
        entries: List<CalendarEntry>,
        nowMs: Long,
        lastWatched: (String) -> Long?,
    ): Map<String, Pair<Long, ContinueWatchingItem>> {
        val airings = airings(entries)
        if (airings.isEmpty() || items.isEmpty()) return items
        return items.mapValues { (_, placed) ->
            val (at, item) = placed
            val airing = item.takeIf { it.isNextUp && !it.isPremiere }
                ?.let { airingOf(airings, it.videoId, it.seasonNumber, it.episodeNumber, it.parentMetaId) } ?: return@mapValues placed
            if (airing.atMs <= nowMs) at to item.copy(released = airing.released)
            else (if (item.isReleaseAlert) lastWatched(item.parentMetaId) ?: at else at) to
                item.copy(released = airing.released, isReleaseAlert = false, isNewSeasonRelease = false)
        }
    }

    /**
     * With "Show unaired next up" off: cards the Calendar knows aren't out yet, except the coming week's while its
     * Upcoming row is on. They come back by themselves once they air.
     */
    fun hidesUnaired(item: ContinueWatchingItem, entries: List<CalendarEntry>, nowMs: Long, upcomingRow: Boolean): Boolean {
        if (!item.isNextUp || item.isPremiere) return false
        val airing = airingOf(airings(entries), item.videoId, item.seasonNumber, item.episodeNumber, item.parentMetaId) ?: return false
        return airing.atMs > nowMs && !(upcomingRow && airing.atMs <= nowMs + 7 * DAY)
    }

    fun items(
        entries: List<CalendarEntry>,
        nowMs: Long,
        newEpisodeCards: Boolean,
        upcomingRow: Boolean,
        skipShows: Set<String>,
        dismissed: Set<String>,
    ): List<ContinueWatchingItem> {
        if (!newEpisodeCards && !upcomingRow) return emptyList()
        return entries.asSequence()
            .filter { it.kind == CalendarKind.EPISODE && it.followed && !it.watched && it.season != null && it.episode != null }
            .filter { (it.airMs ?: it.dayMs) >= nowMs - 14 * DAY }
            .sortedBy { it.airMs ?: it.dayMs }
            .distinctBy { it.contentId }
            .filter { it.contentId !in skipShows && !it.contentId.startsWith("calendar:") }
            .mapNotNull { e ->
                val at = e.airMs ?: e.dayMs
                val aired = at <= nowMs
                if (aired && !newEpisodeCards) return@mapNotNull null
                if (!aired && !upcomingRow) return@mapNotNull null
                val key = "${e.contentId.trim()}|${e.season}|${e.episode}"
                if (key in dismissed) return@mapNotNull null
                val videoId = e.videoId ?: "${e.contentId}:${e.season}:${e.episode}"
                val title = if (e.spoiler) null else e.episodeTitle
                val thumb = if (e.spoiler) null else e.episodeImage
                ContinueWatchingItem(
                    parentMetaId = e.contentId,
                    parentMetaType = e.type,
                    videoId = videoId,
                    title = e.title,
                    subtitle = buildContinueWatchingEpisodeSubtitle(e.season, e.episode, title),
                    imageUrl = thumb ?: e.background ?: e.poster,
                    poster = e.poster,
                    background = e.background,
                    seasonNumber = e.season,
                    episodeNumber = e.episode,
                    episodeTitle = title,
                    episodeThumbnail = thumb,
                    released = Instant.fromEpochMilliseconds(at).toString(),
                    isNextUp = true,
                    resumePositionMs = 0L,
                    durationMs = 0L,
                    progressFraction = 0f,
                    isReleaseAlert = aired,
                )
            }
            .toList()
    }
}
