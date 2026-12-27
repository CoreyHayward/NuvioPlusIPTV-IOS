package com.nuvio.app.features.trailer

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.nuvio.app.features.livetv.sports.AroundVpn
import com.nuvio.vpn.android.VpnStartupGate
import com.nuvio.vpn.android.VpnStartupGate.Tunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * In Full app mode, with "App information around the VPN" at "When it fails", a trailer that does
 * not load inside the VPN is looked up again, and played, over the normal connection for the next
 * ten minutes. Lookup and playback go the same way, as YouTube links only work from the address
 * that asked.
 */
internal object TrailerVpnFallback {
    /** One lookup: which way it goes, and whether YouTube could not be reached on it. */
    class Lookup(val outside: Boolean, val watched: Boolean = false) : AbstractCoroutineContextElement(Key) {
        @Volatile var failed = false

        companion object Key : CoroutineContext.Key<Lookup>
    }

    internal var allowed: () -> Boolean = AroundVpn::whenItFails
    internal var tunnel: () -> Tunnel = VpnStartupGate::tunnel
    internal var startTunnel: (String) -> Unit = VpnStartupGate::startTunnel
    internal var now: () -> Long = System::currentTimeMillis

    @Volatile private var until = 0L

    /** Whether trailers take the normal connection now. */
    fun outsideVpn(): Boolean = now() < until && allowed()

    fun forgetFailure() { until = 0L }

    private fun fallBack() { until = now() + REMEMBER_MS }

    suspend fun <T : Any> lookUp(block: suspend () -> T?): T? {
        if (coroutineContext[TrailerInsideOnly.Key] != null || coroutineContext[Lookup] != null || !allowed()) {
            return block()
        }
        if (!outsideVpn()) {
            val state = withContext(Dispatchers.IO) { tunnel() }
            if (state == Tunnel.DOWN && !cameUp()) {
                startTunnel(YOUTUBE)
                fallBack()
            } else if (state == Tunnel.UP || state == Tunnel.DOWN) {
                val first = Lookup(outside = false, watched = true)
                val found = withContext(first) { block() }
                if (found != null || !first.failed) return found
                fallBack()
                return withContext(Lookup(outside = true)) { block() }.also { if (it == null) forgetFailure() }
            }
        }
        return withContext(Lookup(outsideVpn())) { block() }
    }

    private suspend fun cameUp(): Boolean = withContext(Dispatchers.IO) {
        repeat(30) {
            delay(100)
            if (tunnel() == Tunnel.UP) return@withContext true
        }
        false
    }

    /** Own connection pool: a connection opened inside the VPN must never be reused for these. */
    private val outsidePool by lazy { ConnectionPool() }

    fun outsideClient(base: OkHttpClient): OkHttpClient =
        AroundVpn.outside(base.newBuilder()).connectionPool(outsidePool).build()

    /** The client a lookup request goes out on: [inside] unless this lookup goes around. */
    fun client(lookup: Lookup?, base: OkHttpClient, inside: () -> OkHttpClient): OkHttpClient {
        if (lookup?.outside == true) return outsideClient(base)
        val client = inside()
        if (lookup == null || !lookup.watched) return client
        val watch = Interceptor { chain ->
            try {
                chain.proceed(chain.request()).also { if (it.code in TURNED_AWAY) lookup.failed = true }
            } catch (e: IOException) {
                if (!chain.call().isCanceled()) lookup.failed = true
                throw e
            }
        }
        // First, so it also sees what the client's own steps turn down.
        return client.newBuilder().apply { interceptors().add(0, watch) }.build()
    }

    /** For the trailer player while outside. */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun playbackFactory(headers: Map<String, String>): HttpDataSource.Factory =
        androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
            outsideClient(
                OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
            )
        ).setDefaultRequestProperties(headers)

    /** A first load that fails inside sends the next try, lookup and all, outside. */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun watched(source: HttpDataSource): HttpDataSource = if (!allowed()) source else object : HttpDataSource by source {
        override fun open(dataSpec: DataSpec): Long = try {
            source.open(dataSpec)
        } catch (e: HttpDataSource.HttpDataSourceException) {
            if (allowed() && tunnel() != Tunnel.NOT_NEEDED) fallBack()
            throw e
        }

        override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders
    }

    private const val YOUTUBE = "https://www.youtube.com/"
    private const val REMEMBER_MS = 10 * 60_000L
    private val TURNED_AWAY = setOf(403, 429, 451, 503)
}
