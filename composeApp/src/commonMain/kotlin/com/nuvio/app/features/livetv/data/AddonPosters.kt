package com.nuvio.app.features.livetv.data

import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.CustomPosterUrlResolver
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.tmdb.TmdbService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * A title's poster by the same rule as the rest of the app: your poster service's when one is set in Nuvio, else the
 * highest add-on's in your list that has the title, else the title's own (TMDB's or TVmaze's plain one).
 */
internal object AddonPosters {
    @Serializable
    private data class Saved(val list: Int = 0, val posters: Map<String, Entry> = emptyMap())
    @Serializable
    private data class Entry(val poster: String, val at: Long)

    private val lock = Mutex()
    private val permits = Semaphore(3)
    private var loaded = false
    private var list = 0
    private val known = LinkedHashMap<String, Entry>()

    /** Your add-ons and their order (only a fingerprint: it holds no address). */
    private fun listNow(): Int = AddonRepository.uiState.value.addons.filter { it.enabled }.map { it.manifestUrl }.hashCode()

    /** Your poster service's address pattern, or "" when none is set (or it's off for Home's rows). */
    fun servicePattern(): String = CustomPosterUrlRepository.patternForScreen(CustomPosterScreen.HOME)

    /** Called under [lock]. Posters found with another add-on list are looked up again. */
    private fun refresh() {
        if (!loaded) {
            loaded = true
            runCatching { LiveTvFiles.readSmall(LiveTvDirs.STATE, FILE)?.let { liveTvJson.decodeFromString<Saved>(it) } }.getOrNull()?.let {
                list = it.list
                known.putAll(it.posters)
            }
        }
        val now = listNow()
        if (now != list) { list = now; known.clear() }
    }

    /** The poster your add-ons give for exactly this title ("tt…" or "tmdb:…"). Null: none, or no answer. */
    suspend fun exact(id: String, type: String): String? = withContext(Dispatchers.Default) {
        val kind = if (type == "movie") "movie" else "series"
        val key = "$kind|$id"
        fun fresh(): String? = known[key]?.takeIf { e ->
            // A plain one may only mean an add-on didn't answer that time: asked again sooner.
            LiveTvClock.nowMs() - e.at in 0 until if (PLAIN.any { it in e.poster }) PLAIN_MS else KEEP_MS
        }?.poster
        lock.withLock { refresh(); fresh() }?.let { return@withContext it }
        permits.withPermit {
            lock.withLock { refresh(); fresh() }?.let { return@withPermit it }
            val asked = listNow()
            val poster = try {
                withTimeoutOrNull(12_000) { MetaDetailsRepository.fetch(type = kind, id = id) }?.poster?.takeIf { it.isNotBlank() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (poster != null) lock.withLock {
                refresh()
                if (asked == list) {
                    known.remove(key)
                    known[key] = Entry(poster, LiveTvClock.nowMs())
                    while (known.size > MOST) known.remove(known.keys.first())
                    runCatching { LiveTvFiles.writeSmall(LiveTvDirs.STATE, FILE, liveTvJson.encodeToString(Saved(list, known.toMap()))) }
                }
            }
            poster
        }
    }

    /** Your poster service's picture for a title; null when none is set or it can't be made from the title's ids. */
    suspend fun service(id: String, type: String, pattern: String = servicePattern()): String? {
        if (pattern.isBlank()) return null
        val kind = if (type == "movie") "movie" else "series"
        CustomPosterUrlResolver.resolve(pattern, CustomPosterUrlResolver.extractIds(id), kind)?.let { return it }
        // Some services only know titles by their IMDb id.
        val tmdb = id.takeIf { it.startsWith("tmdb:") }?.removePrefix("tmdb:")?.toIntOrNull() ?: return null
        val imdb = try { withTimeoutOrNull(5_000) { TmdbService.tmdbToImdb(tmdb, kind) } }
            catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
        return imdb?.takeIf { it.startsWith("tt") }?.let { CustomPosterUrlResolver.resolve(pattern, CustomPosterUrlResolver.extractIds(id, explicitImdbId = it), kind) }
    }

    /** The poster to show for the title [id]. A [raw] one that isn't TMDB's or TVmaze's came from an add-on already and stays. */
    suspend fun inOrder(raw: String?, id: String, type: String): String? =
        // The service has no picture for it: the title's own is shown.
        service(id, type)?.also { if (!raw.isNullOrBlank()) CustomPosterFallbackInterceptor.remember(it, raw) }
            ?: if (raw.isNullOrBlank() || PLAIN.any { it in raw }) exact(id, type) ?: raw else raw

    private val PLAIN = listOf("://image.tmdb.org/", "://static.tvmaze.com/")
    private const val FILE = "addon_posters_v1.json"
    private const val MOST = 500
    private const val PLAIN_MS = 3L * 24 * 60 * 60_000
    private const val KEEP_MS = 30L * 24 * 60 * 60_000
}
