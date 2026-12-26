package com.nuvio.app.features.livetv.sports.probe

import com.nuvio.app.features.livetv.model.LiveTvLoadReport
import com.nuvio.app.features.player.PlayerPlaybackNetworking
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsProbeTransportTest {
    @Test fun `provider headers stay on their original origin across HTTP redirects`() {
        MockWebServer().use { provider ->
            MockWebServer().use { cdn ->
                provider.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cdn.url("/media.ts")))
                cdn.enqueue(MockResponse().setResponseCode(206).setBody("video"))
                val client = OkHttpClient.Builder().addNetworkInterceptor { chain ->
                    val request = chain.request()
                    val scope = request.tag(ProbeHeaderScope::class.java)
                    chain.proceed(scope?.apply(request) ?: request)
                }.build()
                val url = provider.url("/start")
                val scope = ProbeHeaderScope(url, setOf("Authorization", "Cookie", "X-Provider-Token"))
                SportsProbeHttpSession(client, headerScope = scope).use { session ->
                    val request = Request.Builder().url(url)
                        .header("Authorization", "Bearer fixture")
                        .header("Cookie", "account=fixture")
                        .header("X-Provider-Token", "fixture")
                        .header("Range", "bytes=1024-")
                        .build()
                    session.newCall(request).execute().use { assertEquals(206, it.code) }
                }
                val authenticated = checkNotNull(provider.takeRequest(1, TimeUnit.SECONDS))
                assertEquals("Bearer fixture", authenticated.getHeader("Authorization"))
                assertEquals("account=fixture", authenticated.getHeader("Cookie"))
                assertEquals("fixture", authenticated.getHeader("X-Provider-Token"))
                val asset = checkNotNull(cdn.takeRequest(1, TimeUnit.SECONDS))
                assertNull(asset.getHeader("Authorization"))
                assertNull(asset.getHeader("Cookie"))
                assertNull(asset.getHeader("X-Provider-Token"))
                assertEquals("bytes=1024-", asset.getHeader("Range"))
            }
        }
    }

    @Test fun `a refused browser name is tried again as the player does, through a redirect`() {
        MockWebServer().use { provider ->
            MockWebServer().use { cdn ->
                provider.enqueue(MockResponse().setResponseCode(403))
                provider.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cdn.url("/media.ts")))
                cdn.enqueue(MockResponse().setBody("video"))
                val client = sportsProbeClientBuilder().build()
                assertTrue(client.followSslRedirects)
                val url = provider.url("/start")
                try {
                    SportsProbeHttpSession(client, headerScope = ProbeHeaderScope(url, setOf("User-Agent"))).use { session ->
                        val request = Request.Builder().url(url)
                            .header("User-Agent", PlayerPlaybackNetworking.DEFAULT_USER_AGENT).build()
                        session.newCall(request).execute().use { assertEquals(200, it.code) }
                    }
                    provider.takeRequest(1, TimeUnit.SECONDS)
                    val second = checkNotNull(provider.takeRequest(1, TimeUnit.SECONDS))
                    assertEquals(PlayerPlaybackNetworking.FALLBACK_USER_AGENT, second.getHeader("User-Agent"))
                    val redirected = checkNotNull(cdn.takeRequest(1, TimeUnit.SECONDS))
                    assertEquals(PlayerPlaybackNetworking.FALLBACK_USER_AGENT, redirected.getHeader("User-Agent"))
                } finally {
                    // The host is remembered app-wide; other tests share it.
                    PlayerPlaybackNetworking.forgetFallbackUserAgentHost(url.toString())
                }
            }
        }
    }

    @Test fun `a check that writes no result line of its own still leaves a numbered one`() = runBlocking {
        reportedSportsProbe(" 41") { SportsProbeResult(SportsProbeStatus.DEFERRED, detail = "VPN or provider") }
        assertTrue(LiveTvLoadReport.lines.value.last().endsWith("Sports channel check 41: DEFERRED; VPN or provider"))
        assertThrows(IOException::class.java) { runBlocking { reportedSportsProbe(" 42") { throw IOException() } } }
        assertTrue(LiveTvLoadReport.lines.value.last().endsWith("Sports channel check 42: stopped before an answer"))
        val before = LiveTvLoadReport.lines.value.size
        reportedSportsProbe(" 43") { reported -> reported(); SportsProbeResult(SportsProbeStatus.WORKING) }
        assertEquals(before, LiveTvLoadReport.lines.value.size)
    }

    @Test fun `calls cannot launch after their profile or VPN route changes`() {
        MockWebServer().use { provider ->
            val current = AtomicBoolean(true)
            SportsProbeHttpSession(OkHttpClient(), routeCurrent = current::get).use { session ->
                val call = session.newCall(Request.Builder().url(provider.url("/start")).build())
                current.set(false)
                val failure = assertThrows(IOException::class.java) { call.execute() }
                assertEquals(SportsProbeStatus.DEFERRED, sportsProbeFailure(failure).status)
                assertEquals(0, provider.requestCount)
            }
        }
    }
}
