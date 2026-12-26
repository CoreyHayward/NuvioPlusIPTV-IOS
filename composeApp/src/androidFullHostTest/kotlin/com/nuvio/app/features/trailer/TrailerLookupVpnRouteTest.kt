package com.nuvio.app.features.trailer

import com.nuvio.vpn.android.useVpnModeForTest
import com.nuvio.vpn.core.ProtectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import kotlin.test.assertEquals

/**
 * YouTube's video links only work from the address that asked for them, so a trailer has to be
 * looked up the same way it is played. Playback follows the VPN mode; the lookup must too.
 *
 * The local server stands for "the normal connection": it is set as the ordinary proxy, so it
 * sees every request that does not go to the VPN.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TrailerLookupVpnRouteTest {

    private val normalConnection = MockWebServer()
    private val saved = listOf("http.proxyHost", "http.proxyPort", "http.nonProxyHosts")
        .associateWith { System.getProperty(it) }

    @Before
    fun setUp() {
        normalConnection.start(InetAddress.getByName("127.0.0.1"), 0)
        normalConnection.enqueue(MockResponse().setBody("direct"))
        System.setProperty("http.proxyHost", "127.0.0.1")
        System.setProperty("http.proxyPort", normalConnection.port.toString())
        System.setProperty("http.nonProxyHosts", "")
    }

    @After
    fun tearDown() {
        saved.forEach { (name, value) ->
            if (value == null) System.clearProperty(name) else System.setProperty(name, value)
        }
        useVpnModeForTest(ProtectionMode.OFF)
        normalConnection.shutdown()
    }

    private fun lookup() = runBlocking(Dispatchers.IO) {
        runCatching {
            TrailerExtractionPlatform.performRequest(
                url = "http://lookup.example.test/watch",
                method = "GET",
                headers = emptyMap(),
                body = null,
                timeoutMillis = 2_000L,
            )
        }
    }

    @Test
    fun lookupTakesTheNormalConnectionWithTheVpnOff() {
        useVpnModeForTest(ProtectionMode.OFF)

        assertEquals("direct", lookup().getOrNull()?.body)
        assertEquals(1, normalConnection.requestCount)
    }

    @Test
    fun lookupStaysWithPlaybackInHttpAndHttpsMode() {
        useVpnModeForTest(ProtectionMode.HTTP_HTTPS)

        lookup()

        assertEquals(0, normalConnection.requestCount)
    }
}
