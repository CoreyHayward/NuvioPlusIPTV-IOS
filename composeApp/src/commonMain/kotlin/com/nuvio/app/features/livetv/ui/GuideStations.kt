package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.livetv.model.BackupOrder
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.player.LiveTvPlayback

/**
 * "Group duplicate channels" (Settings › Live TV › Channel Display): the copies of one station
 * (ESPN HD, US: ESPN, ESPN backup… from your playlists) shown as one row, the feed Channel Order
 * prefers. The other feeds stay in the player's Backups. Only names that clearly are the same
 * station join: a call sign or region in brackets, a country, an East/West feed or a local
 * network affiliate's own id keep them apart. Built from the channels' own names, before display
 * renames, as the TV app does.
 */
internal class GuideStations private constructor(
    private val stationByFeed: Map<String, String>,
    private val rankByFeed: Map<String, Int>,
) {
    val isEmpty: Boolean get() = stationByFeed.isEmpty()

    /** [channels] with one row per station, at the place of the station's first row. */
    fun rows(channels: List<LiveChannel>): List<LiveChannel> {
        if (stationByFeed.isEmpty() || channels.size < 2) return channels
        val positions = HashMap<String, Int>()
        val rows = ArrayList<LiveChannel>(channels.size)
        for (channel in channels) {
            val station = stationByFeed[channel.key]
            val previous = station?.let { positions[it] }
            if (station != null && previous == null) positions[station] = rows.size
            if (previous == null) rows.add(channel)
            else if ((rankByFeed[channel.key] ?: Int.MAX_VALUE) < (rankByFeed[rows[previous].key] ?: Int.MAX_VALUE)) rows[previous] = channel
        }
        return if (rows.size == channels.size) channels else rows
    }

    companion object {
        private val prefix = Regex("""^\s*([a-z]{2,3})\s*(?:[:|]|\s-\s)""", RegexOption.IGNORE_CASE)
        private val countrySuffix = Regex("""\.([a-z]{2})$""")
        private val timeFeed = Regex("""(?:east|west)(?=$|[.\-_])""")
        private val timeWord = Regex("""\b(east|west|pacific|mountain|central)\b""", RegexOption.IGNORE_CASE)
        private val delayed = Regex("""\+\s*\d\b""")
        private val genericLocal = setOf("abc", "cbs", "nbc", "fox", "pbs", "cw", "the cw", "my network tv", "univision", "telemundo")

        fun build(channels: List<LiveChannel>, settings: LiveTvSettings, playlistNames: Map<String, String>): GuideStations {
            val byName = LinkedHashMap<String, MutableList<LiveChannel>>()
            val names = HashMap<String, String>()
            for (ch in channels) {
                val key = names.getOrPut(ch.name) {
                    val base = LiveTvPlayback.backupName(ch.name)
                    // A call sign or region in brackets, a time feed or a "+1" keeps a channel its own station.
                    listOfNotNull(
                        base,
                        LiveTvPlayback.stationNote(ch.name),
                        timeWord.find(ch.name)?.value?.lowercase(),
                        delayed.find(ch.name)?.value?.filter { it.isDigit() }?.let { "+$it" },
                    ).joinToString("|")
                }
                if (key.substringBefore('|').length >= 2) byName.getOrPut(key) { ArrayList() }.add(ch)
            }
            val stationByFeed = HashMap<String, String>()
            for ((key, candidates) in byName) {
                if (candidates.size < 2) continue
                val name = key.substringBefore('|')
                fun region(ch: LiveChannel): String? =
                    countrySuffix.find(ch.tvgId.orEmpty().lowercase())?.groupValues?.get(1)
                        ?: prefix.find(ch.name)?.groupValues?.get(1)?.lowercase()
                val countries = candidates.mapNotNull(::region).distinct()
                val sets = candidates.groupBy { ch ->
                    val id = ch.tvgId.orEmpty().trim().lowercase()
                    val localId = if (name in genericLocal) id.ifBlank { ch.key } else ""
                    Triple(if (countries.size > 1) region(ch) else null, timeFeed.find(id)?.value, localId)
                }
                for (feeds in sets.values) {
                    val distinct = feeds.distinctBy { it.key }
                    if (distinct.size < 2) continue
                    val station = distinct.first().key
                    for (feed in distinct) stationByFeed[feed.key] = station
                }
            }
            if (stationByFeed.isEmpty()) return GuideStations(emptyMap(), emptyMap())
            // The same order as the Backups list (Channel Order), worked out once per change.
            val ordered = BackupOrder.organize(channels.filter { it.key in stationByFeed }, settings, playlistNames) { it }
            val ranks = HashMap<String, Int>(stationByFeed.size)
            for (section in ordered) for (feed in section.channels) if (feed.key !in ranks) ranks[feed.key] = ranks.size
            return GuideStations(stationByFeed, ranks)
        }
    }
}
