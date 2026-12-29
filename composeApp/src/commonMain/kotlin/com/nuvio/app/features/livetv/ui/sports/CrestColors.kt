package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBytes
import com.nuvio.app.features.livetv.model.LiveTvClock
import io.ktor.client.plugins.timeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * The main colour of a team's crest, for a team whose colour the feeds don't give (or give as black, white or grey).
 * Read the same way as on the TV app, so a team has the same colour on both.
 */
internal object CrestColors {
    private const val MAX_BYTES = 500_000
    private const val RETRY_MS = 60_000L
    private const val SAMPLES = 48
    private val ESPN = Regex("""^https?://a\d?\.espncdn\.com(/i/(?:teamlogos|leaguelogos)/[^?#]+)$""", RegexOption.IGNORE_CASE)

    /** Snapshot state, so a card drawn before its crest was read changes colour once it is. */
    private val known = mutableStateMapOf<String, Color>()
    private val lock = SynchronizedObject()
    /** Asked for already: being read, or read and kept (also "this crest has no colour"). */
    private val asked = HashSet<String>()
    private val failedAt = HashMap<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val few = Semaphore(3)
    private val client by lazy { createApiHttpClient().config { followRedirects = true } }

    /** The crest's colour when it has been read; otherwise null, and it is read in the background. */
    fun peek(url: String): Color? {
        known[url]?.let { return it }
        val start = synchronized(lock) {
            val failed = failedAt[url]
            if (failed != null && LiveTvClock.nowMs() - failed < RETRY_MS) false else asked.add(url)
        }
        if (start) scope.launch {
            try {
                few.withPermit { read(url) }?.let { known[url] = it }
                synchronized(lock) { failedAt.remove(url) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Offline or an error page isn't "no colour": it may be tried again in a minute.
                synchronized(lock) { failedAt[url] = LiveTvClock.nowMs(); asked.remove(url) }
            }
        }
        return null
    }

    private suspend fun read(url: String): Color? {
        val address = ESPN.find(url)?.let { "https://a.espncdn.com/combiner/i?img=${it.groupValues[1]}&w=64&h=64" } ?: url
        val bytes = client.prepareGet(address) {
            timeout { requestTimeoutMillis = 12_000; connectTimeoutMillis = 6_000; socketTimeoutMillis = 12_000 }
        }.execute { r ->
            check(r.status.value in 200..299) { "HTTP ${r.status.value}" }
            readBoundedResponseBytes(r.bodyAsChannel(), r.contentLength(), MAX_BYTES)
        }
        return mainColor(bytes.decodeToImageBitmap().toPixelMap())
    }

    /** The strongest of twelve hues in the picture; a dark crest without one gives a dark grey, a light one nothing. */
    private fun mainColor(map: PixelMap): Color? {
        val step = (maxOf(map.width, map.height) / SAMPLES).coerceAtLeast(1)
        val weight = FloatArray(12)
        val red = FloatArray(12)
        val green = FloatArray(12)
        val blue = FloatArray(12)
        var opaque = 0
        var light = 0f
        for (y in 0 until map.height step step) for (x in 0 until map.width step step) {
            val p = map[x, y]
            if (p.alpha < 0.55f) continue
            opaque++
            val r = p.red
            val g = p.green
            val b = p.blue
            light += 0.299f * r + 0.587f * g + 0.114f * b
            val top = maxOf(r, g, b)
            val spread = top - minOf(r, g, b)
            val strength = if (top > 0f) spread / top else 0f
            if (strength < 0.38f || top < 0.28f) continue
            val hue = when (top) {
                r -> ((g - b) / spread + 6f) % 6f
                g -> (b - r) / spread + 2f
                else -> (r - g) / spread + 4f
            } * 60f
            val i = (hue / 30f).toInt().coerceIn(0, 11)
            val w = strength * top
            weight[i] += w
            red[i] += r * w
            green[i] += g * w
            blue[i] += b * w
        }
        if (opaque == 0) return null
        val best = weight.indices.maxByOrNull { weight[it] } ?: return null
        val w = weight[best]
        if (w > opaque * 0.04f) {
            return Color((red[best] / w).coerceIn(0f, 1f), (green[best] / w).coerceIn(0f, 1f), (blue[best] / w).coerceIn(0f, 1f))
        }
        val average = light / opaque
        if (average > 0.72f) return null
        return average.coerceIn(40f / 255f, 120f / 255f).let { Color(it, it, it) }
    }
}
