package com.nuvio.app.features.trailer

import com.nuvio.vpn.android.VpnStartupGate.Tunnel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.coroutineContext

class TrailerVpnFallbackTest {
    private val allowed = TrailerVpnFallback.allowed
    private val tunnel = TrailerVpnFallback.tunnel
    private val start = TrailerVpnFallback.startTunnel

    @Before
    fun setUp() {
        TrailerVpnFallback.allowed = { true }
        TrailerVpnFallback.tunnel = { Tunnel.UP }
        TrailerVpnFallback.forgetFailure()
    }

    @After
    fun tearDown() {
        TrailerVpnFallback.allowed = allowed
        TrailerVpnFallback.tunnel = tunnel
        TrailerVpnFallback.startTunnel = start
        TrailerVpnFallback.forgetFailure()
    }

    private fun unreachable() = OkHttpClient.Builder()
        .addInterceptor { throw IOException("turned away") }
        .build()

    /** Fails inside the way a real request would, and finds the trailer outside. */
    private suspend fun lookup(ways: MutableList<Boolean>): String? {
        val attempt = coroutineContext[TrailerVpnFallback.Lookup]
        ways += attempt?.outside == true
        if (attempt?.outside == true) return "trailer"
        val inside = unreachable()
        runCatching {
            TrailerVpnFallback.client(attempt, inside) { inside }
                .newCall(Request.Builder().url("https://www.youtube.com/x").build()).execute()
        }
        return null
    }

    @Test
    fun aTrailerThatCannotBeReachedInsideIsLookedUpOutside() = runBlocking {
        val ways = mutableListOf<Boolean>()
        assertEquals("trailer", TrailerVpnFallback.lookUp { lookup(ways) })
        assertEquals(listOf(false, true), ways)
        assertTrue(TrailerVpnFallback.outsideVpn())
    }

    @Test
    fun aTitleWithNoTrailerIsNotAskedAboutOutside() = runBlocking {
        var runs = 0
        assertEquals(null, TrailerVpnFallback.lookUp<String> { runs++; null })
        assertEquals(1, runs)
        assertFalse(TrailerVpnFallback.outsideVpn())
    }

    @Test
    fun withTheOptionOffAndForSportsHighlightsTrailersStayInside() = runBlocking {
        val ways = mutableListOf<Boolean>()
        withContext(TrailerInsideOnly) { TrailerVpnFallback.lookUp { lookup(ways) } }
        TrailerVpnFallback.allowed = { false }
        TrailerVpnFallback.lookUp { lookup(ways) }
        assertEquals(listOf(false, false), ways)
        assertFalse(TrailerVpnFallback.outsideVpn())
    }

    @Test
    fun withTheOptionOffThePlayersSourceIsLeftAsItIs() {
        TrailerVpnFallback.allowed = { false }
        val source = io.mockk.mockk<androidx.media3.datasource.HttpDataSource>()
        org.junit.Assert.assertSame(source, TrailerVpnFallback.watched(source))
    }

    @Test
    fun withTheTunnelDownTheLookupGoesOutsideAtOnce() = runBlocking {
        TrailerVpnFallback.tunnel = { Tunnel.DOWN }
        var asked = 0
        TrailerVpnFallback.startTunnel = { asked++ }
        val ways = mutableListOf<Boolean>()
        TrailerVpnFallback.lookUp { lookup(ways) }
        assertEquals(listOf(true), ways)
        assertEquals(1, asked)
    }
}
