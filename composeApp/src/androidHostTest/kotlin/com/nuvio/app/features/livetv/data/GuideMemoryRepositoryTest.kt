package com.nuvio.app.features.livetv.data

import android.app.Application
import android.database.sqlite.SQLiteOpenHelper
import com.nuvio.app.features.livetv.model.*
import io.mockk.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlin.test.*

/**
 * A very large made-up guide through the real download, matching and SQLite storing, watching the
 * memory in use. Holding every listing until the guide was stored ran phones out of memory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GuideMemoryRepositoryTest {
    private val channels = 5_200
    private val shows = 160
    private val halfHour = 1_800_000L

    private class Peak {
        private fun used(): Long {
            System.gc()
            val r = Runtime.getRuntime()
            return (r.totalMemory() - r.freeMemory()) shr 20
        }
        private val start = used()
        @Volatile private var top = start
        @Volatile private var running = true
        private val sampler = thread { while (running) { top = maxOf(top, used()); Thread.sleep(250) } }
        /** The most memory in use above what there was at the start, in MB. */
        fun stop(): Long { running = false; sampler.join(); return top - start }
    }

    @Test fun aVeryLargeGuideIsStoredWithoutBeingHeldInMemory() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        com.nuvio.vpn.android.VpnPlaybackProtection::class.java.getDeclaredMethod("initialize", android.content.Context::class.java)
            .apply { isAccessible = true }.invoke(null, context)
        com.nuvio.vpn.android.VpnPlaybackProtection.setActiveUserProfile(1)
        val helperField = EpgStore::class.java.getDeclaredField("helper").apply { isAccessible = true }
        (helperField.get(null) as? SQLiteOpenHelper)?.close(); helperField.set(null, null)
        context.deleteDatabase("livetv_guide.db")
        File(context.filesDir, "livetv").deleteRecursively()
        LiveTvFiles.initialize(context); EpgStore.initialize(context)

        // Half-hour shows from a fixed point twelve hours back, so a later copy lines up with an earlier one.
        val now = System.currentTimeMillis()
        val base = (now / halfHour) * halfHour - 24 * halfHour
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun guide(from: Int): ByteArray {
            val bytes = ByteArrayOutputStream()
            GZIPOutputStream(bytes).bufferedWriter().use { out ->
                out.write("<?xml version=\"1.0\"?><tv>")
                repeat(channels) { out.write("<channel id=\"c$it\"><display-name>Made Up $it</display-name></channel>") }
                val times = (from until from + shows).map { "start=\"${fmt.format(Date(base + it * halfHour))}\" stop=\"${fmt.format(Date(base + (it + 1) * halfHour))}\"" }
                repeat(channels) { c ->
                    times.forEachIndexed { s, time ->
                        out.write("<programme channel=\"c$c\" $time><title>Show ${from + s} on $c</title>")
                        out.write("<desc>A made-up description of show ${from + s} on channel $c, long enough to be like the ones real guides carry about an episode and who is in it.</desc></programme>")
                    }
                }
                out.write("</tv>")
            }
            return bytes.toByteArray()
        }
        var served = guide(0)
        val playlist = buildString {
            append("#EXTM3U\n")
            repeat(channels) { append("#EXTINF:-1 tvg-id=\"c$it\" group-title=\"Made up\",Made Up $it\nhttp://stream.example.invalid/$it.ts\n") }
        }
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/guide.xml.gz") MockResponse().setBody(Buffer().write(served))
                else MockResponse().setBody(playlist)
        }
        server.start()
        var sources = listOf(PlaylistSource("one", "one", server.url("/one.m3u").toString(), useEmbeddedEpg = false))
        var guides = listOf(EpgSource("guide", "Guide", server.url("/guide.xml.gz").toString()))
        mockkObject(LiveTvPreferences)
        every { LiveTvPreferences.currentPlaylists() } answers { sources }
        every { LiveTvPreferences.currentEpgSources() } answers { guides }
        every { LiveTvPreferences.currentSettings() } returns LiveTvSettings(playlistRefreshHours = 24, epgRefreshHours = 24)
        every { LiveTvPreferences.currentUserState() } returns LiveUserState()
        every { LiveTvPreferences.currentHiddenEverywhere() } returns HiddenEverywhere(emptyList())
        every { LiveTvPreferences.updatePlaylists(any()) } answers { sources = firstArg<(List<PlaylistSource>) -> List<PlaylistSource>>().invoke(sources) }
        every { LiveTvPreferences.updateEpgSources(any()) } answers { guides = firstArg<(List<EpgSource>) -> List<EpgSource>>().invoke(guides) }
        val queue = LiveTvRepository::class.java.getDeclaredField("refreshQueue").apply { isAccessible = true }.get(null) as GuideRefreshQueue
        suspend fun update(request: GuideRefreshRequest) = withTimeout(600_000) { queue.submit(request) }
        fun report() = LiveTvLoadReport.lines.value.joinToString("\n")
        try {
            var peak = Peak()
            update(GuideRefreshRequest(forceEpg = true))
            val first = peak.stop()
            assertEquals(channels, EpgStore.autoMatches().size, report())
            assertEquals(channels.toLong() * shows, EpgStore.count(), report())
            println("Made-up guide, first update: ${channels * shows} listings, peak ${first} MB above the start")
            assertTrue(first < 150, "The first update took $first MB")

            // A newer copy that starts two hours later: the four shows it drops are kept, having aired.
            served = guide(4)
            peak = Peak()
            update(GuideRefreshRequest(forceEpg = true))
            val second = peak.stop()
            assertEquals(channels.toLong() * (shows + 4), EpgStore.count(), report())
            assertEquals("Show 0 on 7", EpgStore.program("one|c7|Made Up 7", base)?.title, report())
            println("Made-up guide, second update: peak ${second} MB above the start")
            assertTrue(second < 150, "The second update took $second MB")

            // A guide this size is read a screenful at a time rather than kept in memory.
            assertTrue(GuideDemand.onDemand)
            assertEquals("Made Up 7", LiveTvRepository.channels.value[7].name)
            assertNotNull(LiveTvRepository.displayedNowNext(listOf("one|c7|Made Up 7"), now)["one|c7|Made Up 7"]?.now)
        } finally {
            server.shutdown()
            unmockkObject(LiveTvPreferences)
            GuideDemand.bigGuide = false
            (helperField.get(null) as? SQLiteOpenHelper)?.close(); helperField.set(null, null)
        }
    }
}
