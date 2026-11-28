package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.model.LiveTvLoadReport
import com.nuvio.app.features.livetv.model.PlaylistSource
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Channel lists from installed add-ons (CNCVerse Bridge's "Clown IPTV", "EasyPlay Live TV"…),
 * used as playlists in Live TV.
 *
 * An add-on doesn't hand out channel links up front: it gives a list of channels, and the links
 * for one channel only when asked. So the saved playlist holds an [isRef] placeholder for each
 * channel ("addon-ref:…", what to ask the add-on for), and the player, Multiview and recordings
 * ask for the real link right before they open it ([pick]).
 */
object AddonChannels {
    private const val PREFIX = "addon-ref:"

    /** At most this many channels from one list (a runaway add-on can't fill the phone's memory). */
    private const val MAX_CHANNELS = 30_000
    /** Pages read per group (or per list, when it has no groups). */
    private const val MAX_PAGES = 60
    /** Groups read at the same time: quick, without swamping an add-on running on this device. */
    private const val PARALLEL = 4
    /** How long a channel's links are reused (switching back, retrying) before asking again. */
    private const val LINKS_TTL_MS = 3 * 60_000L

    private val TYPES = setOf("tv", "channel", "channels", "live")
    private val NOT_CHANNELS = listOf("highlight", "replay", "recap", "catchup", "catch-up", "vod", "movie", "series")
    // "Support us" / donation entries in a stream list aren't the channel.
    private val NOT_A_STREAM = Regex("(?i)support us|donat|buy me a coffee|patreon|ko-fi")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** One channel list an add-on offers, as shown when adding one. */
    data class ListChoice(val addon: ManagedAddon, val catalog: AddonCatalog) {
        val listName: String get() = cleanName(catalog.name).ifBlank { catalog.id }
        val addonName: String get() = addon.displayTitle
    }

    /** A channel's link, as the add-on gave it. */
    data class Link(val url: String, val headers: Map<String, String>)

    /** The add-on couldn't be reached, or had no link for the channel. Its message is shown as is. */
    class AddonLinkException(message: String) : Exception(message)

    // ------------------------------------------------------------------ which lists

    /**
     * The channel lists the installed add-ons offer: lists of live TV channels ("tv" or "channel"
     * type) that can be read without filling anything in (a country to pick from is fine, it
     * becomes the groups). Replay and highlight lists are left out: those are videos, not channels.
     */
    fun channelLists(addons: List<ManagedAddon>): List<ListChoice> = addons.flatMap { a ->
        a.manifest?.catalogs.orEmpty().filter { isChannelList(it) }.map { ListChoice(a, it) }
    }

    fun isChannelList(c: AddonCatalog): Boolean {
        if (c.type.lowercase() !in TYPES) return false
        if (c.extra.any { it.isRequired && !it.name.equals("genre", true) && !it.name.equals("skip", true) }) return false
        val t = (c.id + " " + c.name).lowercase()
        return NOT_CHANNELS.none { t.contains(it) }
    }

    /** "Clown IPTV (tv)" → "Clown IPTV"; emoji and symbols at the start dropped ("⚡SportzX…"). */
    fun cleanName(name: String): String = name
        .replace(Regex("\\s*\\((tv|channel|channels|live)\\)\\s*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^[^\\p{L}\\p{N}]+"), "")
        .trim()

    /** The same add-on, whether its address was saved with "/manifest.json" or without (the TV app saves it without). */
    fun sameAddon(a: String, b: String): Boolean = split(a) == split(b)

    // ------------------------------------------------------------------ reading a list

    private data class Meta(val id: String, val type: String, val name: String, val logo: String?, val genre: String?)

    /**
     * The list's channels as M3U lines (handed to [emit] one by one), in the add-on's group
     * order, which is also returned. Groups come from the list's own choices (countries,
     * "24/7"…); a list without them is one group, named after the channels' own genre when they
     * say one. Throws when nothing could be read at all.
     */
    suspend fun download(pl: PlaylistSource, emit: (String) -> Unit): List<String> {
        val manifest = try { getJson(manifestUrl(pl.url)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { throw unreachable(pl.name, e) }
        val catalog = (manifest["catalogs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("id") == pl.addonCatalog && it.str("type").equals(pl.addonType, true) }
            ?: throw AddonLinkException("The add-on no longer offers \"${pl.name}\". It may have been changed or removed.")
        val genres = genreOptions(catalog)
        val totalLock = Mutex()
        val seenTotal = HashSet<String>()
        var failures = 0
        val gate = Semaphore(PARALLEL)
        val groups: List<Pair<String, List<Meta>>> = coroutineScope {
            (genres.ifEmpty { listOf<String?>(null) }).map { genre ->
                async {
                    gate.withPermit {
                        val result = try {
                            Result.success(readAll(pl, genre, seenTotal, totalLock))
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Result.failure(e)
                        }
                        if (result.isFailure) totalLock.withLock { failures++ }
                        (genre ?: "") to result.getOrDefault(emptyList())
                    }
                }
            }.awaitAll()
        }
        if (groups.all { it.second.isEmpty() } && failures > 0) throw unreachable(pl.name, null)
        val order = ArrayList<String>()
        var count = 0
        emit("#EXTM3U")
        for ((genre, metas) in groups) {
            for (m in metas) {
                val group = genre.ifBlank { m.genre ?: pl.name }
                if (group !in order) order += group
                val line = StringBuilder("#EXTINF:-1 tvg-name=\"").append(attr(m.name)).append('"')
                m.logo?.let { line.append(" tvg-logo=\"").append(attr(it)).append('"') }
                line.append(" group-title=\"").append(attr(group)).append('"')
                line.append(',').append(m.name.replace('\n', ' ').replace('\r', ' '))
                emit(line.toString())
                emit(ref(pl.url, m.type.ifBlank { pl.addonType }, m.id))
                count++
            }
        }
        LiveTvLoadReport.add("Add-on list \"${pl.name}\": $count channels in ${order.size} group(s)" +
            (if (failures > 0) ", $failures group(s) couldn't be read" else ""))
        return order
    }

    private fun genreOptions(catalog: JsonObject): List<String> {
        (catalog["extra"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.forEach { e ->
            if (!e.str("name").equals("genre", true)) return@forEach
            return (e["options"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null } }.distinct()
        }
        // Older add-ons list their genres as "genres" next to "extraSupported".
        val supported = (catalog["extraSupported"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        if (supported.none { it.equals("genre", true) }) return emptyList()
        return (catalog["genres"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null } }.distinct()
    }

    /** Every page of one group (or of the whole list): until a page is empty or brings nothing new. */
    private suspend fun readAll(pl: PlaylistSource, genre: String?, seenTotal: MutableSet<String>, totalLock: Mutex): List<Meta> {
        val list = ArrayList<Meta>()
        val seen = HashSet<String>()
        var skip = 0
        for (page in 0 until MAX_PAGES) {
            val extra = buildList {
                genre?.let { add("genre" to it) }
                if (skip > 0) add("skip" to skip.toString())
            }
            val metas = (getJson(catalogUrl(pl.url, pl.addonType, pl.addonCatalog, extra))["metas"] as? JsonArray).orEmpty()
            var added = 0
            var full = false
            for (el in metas) {
                val m = el as? JsonObject ?: continue
                val id = m.str("id")?.trim()?.ifBlank { null } ?: continue
                val name = m.str("name")?.trim()?.ifBlank { null } ?: continue
                if (!seen.add(id)) continue
                added++
                full = totalLock.withLock {
                    if (seenTotal.size >= MAX_CHANNELS) true else { seenTotal += id; false }
                }
                if (full) break
                val logo = (m.str("logo")?.ifBlank { null } ?: m.str("poster"))?.trim()
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                val ownGenre = ((m["genres"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null }
                list += Meta(id, m.str("type")?.trim().orEmpty(), name, logo, ownGenre)
            }
            if (metas.isEmpty() || added == 0 || full) break
            skip += metas.size
        }
        return list
    }

    // ------------------------------------------------------------------ links

    fun isRef(url: String?): Boolean = url?.startsWith(PREFIX) == true

    private data class Ref(val base: String, val type: String, val id: String)

    // Parts are encoded, so the "/" between them can't be mistaken for one inside a part (and
    // there's no "|", which playlists use to add headers to a link).
    private fun ref(base: String, type: String, id: String): String =
        PREFIX + listOf(base, type, id).joinToString("/") { it.encodeURLParameter() }

    private fun decode(url: String): Ref? = runCatching {
        val parts = url.removePrefix(PREFIX).split('/')
        if (parts.size != 3) return null
        Ref(parts[0].decodeURLQueryComponent(), parts[1].decodeURLQueryComponent(), parts[2].decodeURLQueryComponent())
    }.getOrNull()

    private class Cached(val at: Long, val links: List<Link>)
    private val cacheLock = Mutex()
    private val cache = HashMap<String, Cached>()

    /**
     * The link to open for an add-on channel: its first one, or on a later try ([attempt]) the
     * next one, so a dead link doesn't stop the channel. Asked again once every link was tried or
     * the answer is a few minutes old. Throws [AddonLinkException] with a message to show.
     */
    suspend fun pick(channel: LiveChannel, attempt: Int = 0): Link {
        val r = decode(channel.url) ?: throw AddonLinkException("This channel's add-on details are damaged. Update the playlist.")
        val now = LiveTvClock.nowMs()
        val cached = cacheLock.withLock { cache[channel.url] }?.takeIf { now - it.at < LINKS_TTL_MS && attempt < it.links.size }
        val links = cached?.links ?: fetchLinks(r, channel.sourceName.ifBlank { "this add-on" }).also { found ->
            cacheLock.withLock {
                if (cache.size > 300) cache.clear()
                cache[channel.url] = Cached(now, found)
            }
        }
        if (links.isEmpty()) throw AddonLinkException("${channel.name} has no link at the moment. Try again later or pick another channel.")
        return links[attempt.coerceAtLeast(0) % links.size]
    }

    /** How many links the add-on gave for a channel the last time it was asked (0: not asked lately). */
    suspend fun knownLinks(channel: LiveChannel): Int = cacheLock.withLock { cache[channel.url]?.links?.size ?: 0 }

    /** Forget a channel's links (they all failed): the next try asks the add-on again. */
    suspend fun forget(channel: LiveChannel) { cacheLock.withLock { cache.remove(channel.url) } }

    private suspend fun fetchLinks(r: Ref, listName: String): List<Link> {
        val (path, query) = split(r.base)
        val url = "$path/stream/${enc(r.type)}/${enc(r.id)}.json$query"
        val obj = try { getJson(url) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { throw unreachable(listName, e) }
        return (obj["streams"] as? JsonArray).orEmpty().mapNotNull { el ->
            val s = el as? JsonObject ?: return@mapNotNull null
            val link = s.str("url")?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return@mapNotNull null
            val info = listOfNotNull(s.str("name"), s.str("title"), s.str("description")).joinToString(" ")
            if (NOT_A_STREAM.containsMatchIn(info)) return@mapNotNull null
            val headers = (((s["behaviorHints"] as? JsonObject)?.get("proxyHeaders") as? JsonObject)?.get("request") as? JsonObject)
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { k to it } }?.toMap().orEmpty()
            Link(link, headers)
        }.distinctBy { it.url }
    }

    /** The message for a link that couldn't be got (the player and Multiview show it). */
    fun failureMessage(e: Throwable, channel: LiveChannel): String =
        (e as? AddonLinkException)?.message ?: unreachable(channel.sourceName.ifBlank { "this add-on" }, e).message.orEmpty()

    private fun unreachable(listName: String, cause: Throwable?): AddonLinkException {
        if (cause is AddonLinkException) return cause
        return AddonLinkException("Couldn't reach the add-on for $listName. If it's an app on this device (like CNCVerse Bridge), make sure it's running, then try again.")
    }

    // ------------------------------------------------------------------ addresses

    /** The add-on's address without "/manifest.json", and its "?…" part (some add-ons keep settings there). */
    private fun split(baseUrl: String): Pair<String, String> {
        val clean = baseUrl.trim().trimEnd('/')
        val q = clean.indexOf('?')
        var path = if (q >= 0) clean.substring(0, q).trimEnd('/') else clean
        if (path.endsWith("/manifest.json", true)) path = path.dropLast("/manifest.json".length)
        return path to (if (q >= 0) clean.substring(q) else "")
    }

    private fun manifestUrl(base: String): String = split(base).let { (p, q) -> "$p/manifest.json$q" }

    private fun catalogUrl(base: String, type: String, id: String, extra: List<Pair<String, String>>): String {
        val (path, query) = split(base)
        val args = if (extra.isEmpty()) "" else "/" + extra.joinToString("&") { enc(it.first) + "=" + enc(it.second) }
        return "$path/catalog/${enc(type)}/${enc(id)}$args.json$query"
    }

    private fun enc(s: String): String = s.encodeURLParameter()

    private fun attr(s: String): String = s.replace('"', '\'').replace('\n', ' ').replace('\r', ' ')

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private suspend fun getJson(url: String): JsonObject = json.parseToJsonElement(httpGetText(url)).jsonObject
}
