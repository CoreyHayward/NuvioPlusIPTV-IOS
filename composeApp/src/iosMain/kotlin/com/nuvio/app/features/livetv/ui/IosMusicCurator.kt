package com.nuvio.app.features.livetv.ui

import kotlin.math.exp
import kotlin.random.Random
import kotlin.time.Clock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class IosCuratedMix(
    val name: String,
    val artists: List<String>,
    val tracks: List<IosMusicTrack>,
)

internal data class IosCuratedFeed(val title: String, val tracks: List<IosMusicTrack>)

internal data class IosCuratedRelease(
    val title: String,
    val subtitle: String,
    val year: Int?,
    val item: IosYouTubeMusicBrowseItem,
)

internal data class IosMusicCuration(
    val quickPicks: List<IosMusicTrack> = emptyList(),
    val musicVideos: List<IosMusicTrack> = emptyList(),
    val dailyMixes: List<IosCuratedMix> = emptyList(),
    val onRepeat: List<IosMusicTrack> = emptyList(),
    val forgotten: List<IosMusicTrack> = emptyList(),
    val because: List<IosCuratedFeed> = emptyList(),
    val discoverWeekly: IosCuratedMix? = null,
    val releaseRadar: List<IosCuratedRelease> = emptyList(),
    val fansAlsoLike: List<IosYouTubeMusicBrowseItem> = emptyList(),
    val builtAtMs: Long = 0L,
    val fingerprint: String = "",
) {
    fun shelves(): List<IosYouTubeMusicShelf> = buildList {
        discoverWeekly?.let { add(IosYouTubeMusicShelf(it.name, it.tracks)) }
        if (releaseRadar.isNotEmpty()) add(
            IosYouTubeMusicShelf("Release Radar", emptyList(), browseItems = releaseRadar.map { it.item }),
        )
        if (fansAlsoLike.isNotEmpty()) add(
            IosYouTubeMusicShelf("Fans also like", emptyList(), browseItems = fansAlsoLike),
        )
    }

    fun madeForYouShelves(): List<IosYouTubeMusicShelf> = buildList {
        dailyMixes.forEach { add(IosYouTubeMusicShelf(it.name, it.tracks)) }
        if (onRepeat.isNotEmpty()) add(IosYouTubeMusicShelf("On repeat", onRepeat))
        if (forgotten.isNotEmpty()) add(IosYouTubeMusicShelf("Rediscover", forgotten))
        discoverWeekly?.let { add(IosYouTubeMusicShelf(it.name, it.tracks)) }
    }
}

/** Builds profile-local listening recommendations from the same radio and artist pages as Android. */
internal object IosMusicCurator {
    private const val DAY_MS = 86_400_000L
    private const val SIX_HOURS_MS = 6 * 60 * 60 * 1_000L
    private const val MIN_TRACK_MS = 45_000L
    private const val MAX_TRACK_MS = 900_000L
    private val radioGate = Semaphore(4)
    private val artistPageGate = Semaphore(3)

    private data class ArtistTaste(val key: String, val name: String, val weight: Double, val browseId: String?)

    private fun mainArtist(track: IosMusicTrack): String = track.artist
        .split(Regex("(?i)\\s*(?:,|&| feat\\.? | ft\\.? | x )\\s*"))
        .firstOrNull().orEmpty().trim()

    private fun artistKey(track: IosMusicTrack): String = mainArtist(track)
        .lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

    private fun usable(track: IosMusicTrack): Boolean {
        if (track.isVideo || !track.uri.startsWith("youtube:") ||
            !IosVideoLibrary.isVideoId(track.uri.removePrefix("youtube:")) || track.title.isBlank()
        ) return false
        val title = track.title.lowercase()
        if (listOf("karaoke", "instrumental", "cover", "reaction", "live version").any { it in title }) return false
        val parts = track.duration.split(':').map(String::toLongOrNull)
        if (parts.isNotEmpty() && parts.all { it != null }) {
            val durationMs = parts.filterNotNull().fold(0L) { total, part -> total * 60L + part } * 1_000L
            if (durationMs !in MIN_TRACK_MS..MAX_TRACK_MS) return false
        }
        return true
    }

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
    private fun JsonObject.int(key: String): Int = string(key).toIntOrNull() ?: 0
    private fun JsonObject.intOrNull(key: String): Int? = string(key).toIntOrNull()
    private fun JsonObject.long(key: String): Long = string(key).toLongOrNull() ?: 0L
    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray)?.toList().orEmpty()
    private fun JsonObject.tracks(key: String): List<IosMusicTrack> = array(key).mapNotNull { it.toTrack() }
    private fun JsonObject.tracks(): List<IosMusicTrack> = tracks("tracks")

    private fun JsonElement.toTrack(): IosMusicTrack? {
        val row = this as? JsonObject ?: return null
        val id = row.string("id").takeIf(String::isNotBlank) ?: return null
        val title = row.string("title").takeIf(String::isNotBlank) ?: return null
        val uri = row.string("uri").takeIf(String::isNotBlank) ?: return null
        return IosMusicTrack(
            id = id,
            title = title,
            uri = uri,
            artist = row.string("artist").ifBlank { "Unknown Artist" },
            albumName = row.string("albumName").takeIf(String::isNotBlank),
            duration = row.string("duration"),
            starred = row.string("starred").toBooleanStrictOrNull(),
            playlistEntryId = row.string("playlistEntryId").takeIf(String::isNotBlank),
            thumbnailUrl = row.string("thumbnailUrl"),
            sourceName = row.string("sourceName").takeIf(String::isNotBlank),
            fileExtension = row.string("fileExtension").takeIf(String::isNotBlank),
            isVideo = row.string("isVideo").toBooleanStrictOrNull() ?: false,
            artistBrowseId = row.string("artistBrowseId").takeIf(String::isNotBlank),
            albumBrowseId = row.string("albumBrowseId").takeIf(String::isNotBlank),
        )
    }

    private fun JsonElement.toBrowseItem(): IosYouTubeMusicBrowseItem? {
        val row = this as? JsonObject ?: return null
        val id = row.string("id").takeIf(String::isNotBlank) ?: return null
        return IosYouTubeMusicBrowseItem(
            id = id,
            title = row.string("title"),
            subtitle = row.string("subtitle"),
            kind = row.string("kind"),
            thumbnailUrl = row.string("thumbnailUrl"),
            browseId = row.string("browseId").takeIf(String::isNotBlank),
            params = row.string("params").takeIf(String::isNotBlank),
        )
    }

    private fun List<String>.stringsToJson(): JsonArray = buildJsonArray { this@stringsToJson.forEach { add(JsonPrimitive(it)) } }
    private fun List<IosMusicTrack>.tracksToJson(): JsonArray = buildJsonArray {
        this@tracksToJson.forEach { track -> add(buildJsonObject {
            put("id", track.id); put("title", track.title); put("uri", track.uri); put("artist", track.artist)
            put("albumName", track.albumName.orEmpty()); put("duration", track.duration)
            put("starred", track.starred?.toString().orEmpty()); put("playlistEntryId", track.playlistEntryId.orEmpty())
            put("thumbnailUrl", track.thumbnailUrl); put("sourceName", track.sourceName.orEmpty())
            put("fileExtension", track.fileExtension.orEmpty()); put("isVideo", track.isVideo)
            put("artistBrowseId", track.artistBrowseId.orEmpty())
            put("albumBrowseId", track.albumBrowseId.orEmpty())
        }) }
    }

    private fun IosYouTubeMusicBrowseItem.toJson() = buildJsonObject {
        put("id", id); put("title", title); put("subtitle", subtitle); put("kind", kind); put("thumbnailUrl", thumbnailUrl)
        put("browseId", browseId.orEmpty()); put("params", params.orEmpty())
    }

    fun cached(profile: Int): IosMusicCuration? {
        val raw = IosMediaStorage.readStringPreference(profile, "music", "curation_cache", "")
        if (raw.isBlank() || raw.length > 3 * 1024 * 1024) return null
        val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        if (root.int("version") != 1) return null
        val mixes = root.array("dailyMixes").mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            IosCuratedMix(row.string("name"), row.array("artists").mapNotNull { (it as? JsonPrimitive)?.content }, row.tracks())
        }
        val discoverRow = root["discoverWeekly"] as? JsonObject
        val discover = discoverRow?.let { IosCuratedMix(it.string("name"), it.array("artists").mapNotNull { value -> (value as? JsonPrimitive)?.content }, it.tracks()) }
        val releases = root.array("releaseRadar").mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val item = row["item"]?.toBrowseItem() ?: return@mapNotNull null
            IosCuratedRelease(row.string("title"), row.string("subtitle"), row.intOrNull("year"), item)
        }
        return IosMusicCuration(
            quickPicks = root.tracks("quickPicks"),
            musicVideos = root.tracks("musicVideos"),
            dailyMixes = mixes,
            onRepeat = root.tracks("onRepeat"),
            forgotten = root.tracks("forgotten"),
            because = root.array("because").mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                IosCuratedFeed(row.string("title"), row.tracks())
            },
            discoverWeekly = discover,
            releaseRadar = releases,
            fansAlsoLike = root.array("fansAlsoLike").mapNotNull { it.toBrowseItem() },
            builtAtMs = root.long("builtAtMs"),
            fingerprint = root.string("fingerprint"),
        )
    }

    fun saveCache(profile: Int, curation: IosMusicCuration) {
        val json = buildJsonObject {
            put("version", 1)
            put("builtAtMs", curation.builtAtMs)
            put("fingerprint", curation.fingerprint)
            put("quickPicks", curation.quickPicks.tracksToJson())
            put("musicVideos", curation.musicVideos.tracksToJson())
            put("dailyMixes", buildJsonArray { curation.dailyMixes.forEach { mix ->
                add(buildJsonObject { put("name", mix.name); put("artists", mix.artists.stringsToJson()); put("tracks", mix.tracks.tracksToJson()) })
            } })
            put("onRepeat", curation.onRepeat.tracksToJson())
            put("forgotten", curation.forgotten.tracksToJson())
            put("because", buildJsonArray { curation.because.forEach { feed ->
                add(buildJsonObject { put("title", feed.title); put("tracks", feed.tracks.tracksToJson()) })
            } })
            curation.discoverWeekly?.let { mix ->
                put("discoverWeekly", buildJsonObject {
                    put("name", mix.name); put("artists", mix.artists.stringsToJson()); put("tracks", mix.tracks.tracksToJson())
                })
            }
            put("releaseRadar", buildJsonArray { curation.releaseRadar.forEach { release ->
                add(buildJsonObject {
                    put("title", release.title); put("subtitle", release.subtitle)
                    release.year?.let { put("year", it) }
                    put("item", release.item.toJson())
                })
            } })
            put("fansAlsoLike", buildJsonArray { curation.fansAlsoLike.forEach { add(it.toJson()) } })
        }
        IosMediaStorage.writeStringPreference(profile, "music", "curation_cache", json.toString())
    }

    fun isStale(curation: IosMusicCuration, fingerprint: String, now: Long): Boolean =
        curation.builtAtMs <= 0L || now - curation.builtAtMs !in 0L..SIX_HOURS_MS || curation.fingerprint != fingerprint

    fun fingerprint(
        favorites: List<IosMusicTrack>,
        recents: List<IosMusicTrack>,
        playlists: Map<String, List<IosMusicTrack>>,
        stats: Map<String, Pair<Int, Long>>,
        scope: String?,
    ): String {
        val now = Clock.System.now().toEpochMilliseconds()
        fun decay(lastPlayed: Long): Double {
            if (lastPlayed <= 0L) return 0.5
            val days = (now - lastPlayed).coerceAtLeast(0L) / DAY_MS.toDouble()
            return exp(-days * 0.693 / 21.0)
        }
        val own = (favorites + recents + playlists.values.flatten()).filter { usable(it) }.distinctBy { it.id }
        val weights = mutableMapOf<String, Double>()
        fun add(track: IosMusicTrack, amount: Double) {
            val key = artistKey(track)
            if (key.isNotBlank()) weights[key] = (weights[key] ?: 0.0) + amount
        }
        val byId = own.associateBy { it.id }
        stats.forEach { (id, row) -> byId[id]?.let { add(it, 3.0 * row.first.coerceAtLeast(0) * decay(row.second)) } }
        favorites.forEachIndexed { index, track -> if (usable(track)) add(track, if (index < 60) 1.6 else 0.8) }
        playlists.values.flatten().filter { usable(it) }.forEach { add(it, 0.5) }
        recents.take(20).filter { usable(it) }.forEach { add(it, 1.0) }
        val artists = weights.entries.sortedByDescending { it.value }.map { it.key }
        val linkedArtistIds = linkedMapOf<String, String>()
        own.forEach { track ->
            track.artistBrowseId?.takeIf(String::isNotBlank)?.let { browseId ->
                val key = artistKey(track)
                if (key !in linkedArtistIds) linkedArtistIds[key] = browseId
            }
        }
        val artistLinks = artists.take(6).joinToString("|") { key -> "$key:${linkedArtistIds[key].orEmpty()}" }
        val seeds = (recents.filter { usable(it) } + favorites.filter { usable(it) } + own)
            .sortedByDescending { stats[it.id]?.let { row -> row.first * decay(row.second) } ?: 0.0 }
            .distinctBy { artistKey(it) }.take(12)
        return "${scope ?: "local"}|${artists.take(6).joinToString("|")}|$artistLinks|${seeds.take(4).joinToString("|") { it.id }}|${favorites.size}|${playlists.values.sumOf { it.size }}"
    }

    suspend fun build(
        favorites: List<IosMusicTrack>,
        recents: List<IosMusicTrack>,
        playlists: Map<String, List<IosMusicTrack>>,
        stats: Map<String, Pair<Int, Long>>,
        youtube: IosYouTubeMusicApi?,
        scope: String? = null,
    ): IosMusicCuration {
        val now = Clock.System.now().toEpochMilliseconds()
        val tasteFingerprint = fingerprint(favorites, recents, playlists, stats, scope)
        fun mainArtist(track: IosMusicTrack): String = track.artist
            .split(Regex("(?i)\\s*(?:,|&| feat\\.? | ft\\.? | x )\\s*"))
            .firstOrNull().orEmpty().trim()
        fun artistKey(track: IosMusicTrack): String = mainArtist(track)
            .lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        fun usable(track: IosMusicTrack, allowVideo: Boolean = false): Boolean {
            if (!track.uri.startsWith("youtube:") || !IosVideoLibrary.isVideoId(track.uri.removePrefix("youtube:")) || track.title.isBlank()) return false
            if (track.isVideo && !allowVideo) return false
            val title = track.title.lowercase()
            if (listOf("karaoke", "instrumental", "cover", "reaction", "live version").any { it in title }) return false
            val parts = track.duration.split(':').map(String::toLongOrNull)
            if (parts.isNotEmpty() && parts.all { it != null }) {
                val durationMs = parts.filterNotNull().fold(0L) { total, part -> total * 60L + part } * 1_000L
                if (durationMs !in MIN_TRACK_MS..MAX_TRACK_MS) return false
            }
            return true
        }
        fun decay(lastPlayed: Long): Double {
            if (lastPlayed <= 0L) return 0.5
            val days = (now - lastPlayed).coerceAtLeast(0L) / DAY_MS.toDouble()
            return exp(-days * 0.693 / 21.0)
        }

        val own = (favorites + recents + playlists.values.flatten()).filter { usable(it) }.distinctBy { it.id }
        val ownById = own.associateBy { it.id }
        val weight = HashMap<String, Double>()
        val names = HashMap<String, String>()
        val browseIds = HashMap<String, String>()
        fun addTaste(track: IosMusicTrack, value: Double) {
            val key = artistKey(track)
            if (key.isBlank()) return
            weight[key] = (weight[key] ?: 0.0) + value
            if (key !in names) names[key] = mainArtist(track)
            track.artistBrowseId?.takeIf(String::isNotBlank)?.let { browseId ->
                if (key !in browseIds) browseIds[key] = browseId
            }
        }
        stats.forEach { (id, row) -> ownById[id]?.let { addTaste(it, 3.0 * row.first.coerceAtLeast(0) * decay(row.second)) } }
        favorites.forEachIndexed { index, track -> if (usable(track)) addTaste(track, if (index < 60) 1.6 else 0.8) }
        playlists.values.flatten().filter { usable(it) }.forEach { addTaste(it, 0.5) }
        recents.take(20).filter { usable(it) }.forEach { addTaste(it, 1.0) }
        val artists = weight.entries.sortedByDescending { it.value }
            .map { ArtistTaste(it.key, names[it.key] ?: it.key, it.value, browseIds[it.key]) }
        if (artists.isEmpty()) return IosMusicCuration(builtAtMs = now, fingerprint = tasteFingerprint)
        val likedIds = favorites.filter { usable(it) }.mapTo(mutableSetOf()) { it.id }
        val heard = stats.filterValues { it.first > 0 }.keys + recents.map { it.id }
        val used = mutableSetOf<String>()

        fun pick(
            pool: List<IosMusicTrack>,
            limit: Int,
            perArtist: Int,
            exclude: (IosMusicTrack) -> Boolean = { false },
        ): List<IosMusicTrack> {
            val result = mutableListOf<IosMusicTrack>()
            val artistCounts = mutableMapOf<String, Int>()
            for (track in pool) {
                if (result.size >= limit || track.id in used || exclude(track)) continue
                val key = artistKey(track)
                if ((artistCounts[key] ?: 0) >= perArtist) continue
                if (result.any { it.title.equals(track.title, ignoreCase = true) && artistKey(it) == key }) continue
                artistCounts[key] = (artistCounts[key] ?: 0) + 1
                result += track
                used += track.id
            }
            return result
        }
        fun <T> interleave(vararg rows: List<T>): List<T> {
            val result = mutableListOf<T>()
            for (index in 0 until (rows.maxOfOrNull { it.size } ?: 0)) {
                rows.forEach { row -> row.getOrNull(index)?.let(result::add) }
            }
            return result
        }

        val anchors = artists.take(4)
        val daySeed = now / DAY_MS
        val weekSeed = daySeed / 7L
        val dayRandom = Random((daySeed * 31L + artists.take(6).hashCode()).toInt())
        val weekRandom = Random((weekSeed * 31L + artists.take(3).hashCode()).toInt())
        val quickSeeds = (recents.filter { usable(it) } + favorites.filter { usable(it) } + own)
            .sortedByDescending { stats[it.id]?.let { row -> row.first * decay(row.second) } ?: 0.0 }
            .distinctBy { artistKey(it) }.take(12).take(3)
        val anchorSeeds = anchors.mapNotNull { artist -> own.firstOrNull { artistKey(it) == artist.key } }
        val recentSeeds = recents.filter { usable(it) }.distinctBy { artistKey(it) }
            .filter { recent -> quickSeeds.none { it.id == recent.id } }.take(2)
        val edgeSeeds = favorites.filter { (weight[artistKey(it)] ?: 0.0) < 3.0 && usable(it) }
            .shuffled(weekRandom).distinctBy { artistKey(it) }.take(2)
        val radioSeeds = (quickSeeds + anchorSeeds + recentSeeds + edgeSeeds).distinctBy { it.id }
        val radios = if (youtube == null) emptyMap() else coroutineScope {
            radioSeeds.map { seed -> async {
                val songs = radioGate.withPermit {
                    try {
                        youtube.radio(seed.uri.removePrefix("youtube:")).filter { usable(it, allowVideo = true) }.distinctBy { it.id }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
                seed.id to songs
            } }.awaitAll().toMap()
        }
        fun radioFor(seed: IosMusicTrack): List<IosMusicTrack> = radios[seed.id].orEmpty()
        val known = weight.filterValues { it >= 1.0 }.keys
        val allRadio = radios.values.flatten().filter { usable(it, allowVideo = true) }
        val musicVideos = allRadio.filter { it.isVideo }.distinctBy { it.id }.take(24)
        val quickRadio = quickSeeds.flatMap(::radioFor).filterNot { it.isVideo }.distinctBy { it.id }.shuffled(dayRandom)
        val freshQuick = pick(quickRadio, 12, 2) { it.id in heard || it.id in likedIds }
        val familiarQuick = pick(
            artists.take(8).flatMap { artist -> own.filter { artistKey(it) == artist.key }.take(3) }.shuffled(dayRandom),
            6,
            1,
        )
        val quickPicks = (freshQuick.take(9) + familiarQuick).take(15)

        val dailyMixes = anchors.mapNotNull { anchor ->
            val ownByAnchor = own.filter { artistKey(it) == anchor.key }
            val seed = ownByAnchor.firstOrNull() ?: return@mapNotNull null
            val pool = radioFor(seed)
            val ownTracks = pick(ownByAnchor.shuffled(dayRandom), 8, 8)
            val neighbors = pool.map(::artistKey).filter { it in known && it != anchor.key }.distinct()
            val neighborTracks = pick(neighbors.flatMap { key -> own.filter { artistKey(it) == key }.take(2) }.shuffled(dayRandom), 8, 2)
            val fresh = pick(pool.filterNot { it.isVideo }, 12, 2) { it.id in heard }
            val tracks = interleave(ownTracks, fresh, neighborTracks).distinctBy { it.id }.take(30)
            if (tracks.size < 6) return@mapNotNull null
            val mixArtists = tracks.map(::mainArtist).filter(String::isNotBlank).distinct().take(4)
            IosCuratedMix("Daily Mix", listOf(anchor.name) + mixArtists.filterNot { artistKey(IosMusicTrack("", "", "", it)) == anchor.key }, tracks)
        }.mapIndexed { index, mix -> mix.copy(name = "Daily Mix ${index + 1}") }

        val onRepeat = stats.entries.asSequence()
            .filter { it.value.first >= 2 && now - it.value.second < 30 * DAY_MS }
            .sortedByDescending { it.value.first }
            .mapNotNull { ownById[it.key] }
            .filterNot { it.id in used }
            .take(20).toList()
        used += onRepeat.map { it.id }
        val forgotten = favorites.drop(30).filter { usable(it) }
            .filter { (stats[it.id]?.second ?: 0L) < now - 45 * DAY_MS && it.id !in used }
            .shuffled(weekRandom).distinctBy { artistKey(it) }.take(20)
        used += forgotten.map { it.id }
        val because = recentSeeds.mapNotNull { seed ->
            val songs = pick(radioFor(seed).filterNot { it.isVideo }, 12, 2) { it.id in heard || it.id in likedIds }
            if (songs.size < 4) null else IosCuratedFeed("Because you listened to ${mainArtist(seed)}", songs)
        }

        val consensus = allRadio.groupingBy(::artistKey).eachCount()
        val discover = pick(
            allRadio.filter { !it.isVideo && it.id !in heard && it.id !in likedIds && (weight[artistKey(it)] ?: 0.0) < 1.5 }
                .distinctBy { it.id }
                .shuffled(weekRandom)
                .sortedByDescending { (consensus[artistKey(it)] ?: 0) + if (artistKey(it) !in known) 1 else 0 },
            30,
            2,
        ).takeIf { it.size >= 8 }?.let { tracks ->
            IosCuratedMix("Discover Weekly", tracks.map(::mainArtist).filter(String::isNotBlank).distinct().take(4), tracks)
        }

        val artistResults = if (youtube == null) emptyList() else coroutineScope {
            artists.take(6).map { artist -> async {
                artistPageGate.withPermit {
                    try {
                        val browseId = artist.browseId ?: run {
                            val results = youtube.searchResults(artist.name, "Artists").browseItems
                            val matched = results.firstOrNull { it.kind == "artist" && normalize(it.title) == artist.key }
                                ?: return@withPermit emptyList<IosYouTubeMusicShelf>()
                            matched.browseId ?: matched.id
                        }
                        youtube.moodGenreShelves(browseId, null)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            } }.awaitAll()
        }
        val releaseRows = artistResults.flatten().flatMap { shelf ->
            val title = shelf.title.lowercase()
            if (listOf("album", "single", " ep", "ep ").none { it in title }) emptyList()
            else shelf.browseItems.filter { it.kind == "album" }.map { item ->
                val year = Regex("\\b(?:19|20)\\d{2}\\b").find(item.subtitle)?.value?.toIntOrNull()
                IosCuratedRelease(item.title, item.subtitle, year, item)
            }
        }
        val relatedRows = artistResults.flatten().asSequence()
            .filter { shelf -> listOf("also like", "similar", "related").any { it in shelf.title.lowercase() } }
            .flatMap { it.browseItems.asSequence() }
            .filter { it.kind == "artist" }
            .toList()
        val currentYear = 1970 + (now / 31_556_952_000L).toInt()
        val releaseRadar = releaseRows.filter { it.year == null || it.year >= currentYear - 1 }
            .distinctBy { it.item.browseId ?: it.item.id }.sortedByDescending { it.year ?: 0 }.take(20)
        val relatedCounts = relatedRows.groupingBy { it.browseId ?: it.id }.eachCount()
        val fansAlsoLike = relatedRows.distinctBy { it.browseId ?: it.id }
            .filter { normalize(it.title) !in known }
            .sortedByDescending { relatedCounts[it.browseId ?: it.id] ?: 0 }.take(15)

        return IosMusicCuration(
            quickPicks = quickPicks,
            musicVideos = musicVideos,
            dailyMixes = dailyMixes,
            onRepeat = onRepeat,
            forgotten = forgotten,
            because = because,
            discoverWeekly = discover,
            releaseRadar = releaseRadar,
            fansAlsoLike = fansAlsoLike,
            builtAtMs = now,
            fingerprint = tasteFingerprint,
        )
    }

    private fun normalize(value: String): String = value.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
}
