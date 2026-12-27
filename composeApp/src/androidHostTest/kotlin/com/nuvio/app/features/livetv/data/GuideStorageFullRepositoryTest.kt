package com.nuvio.app.features.livetv.data

import android.app.Application
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteOpenHelper
import com.nuvio.app.features.livetv.model.*
import io.mockk.*
import kotlinx.coroutines.*
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_repository_guide_update_storage_full
import okhttp3.mockwebserver.*
import org.jetbrains.compose.resources.getString
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.test.*

/** Storage filling up while a guide is being read (not only while it's saved). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GuideStorageFullRepositoryTest {
    private fun full(): Nothing = throw SQLiteFullException("database or disk is full (code 13 SQLITE_FULL)")

    @Test fun storageFullWhileReadingKeepsTheStoredGuideAndSaysSo() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        com.nuvio.vpn.android.VpnPlaybackProtection::class.java.getDeclaredMethod("initialize", android.content.Context::class.java)
            .apply { isAccessible = true }.invoke(null, context)
        com.nuvio.vpn.android.VpnPlaybackProtection.setActiveUserProfile(1)
        val helperField = EpgStore::class.java.getDeclaredField("helper").apply { isAccessible = true }
        (helperField.get(null) as? SQLiteOpenHelper)?.close(); helperField.set(null, null)
        context.deleteDatabase("livetv_guide.db")
        File(context.filesDir, "livetv").deleteRecursively()
        LiveTvFiles.initialize(context); EpgStore.initialize(context)

        val now = System.currentTimeMillis()
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        var title = "Stored programme"
        fun guide() = buildString {
            append("<?xml version=\"1.0\"?><tv>")
            repeat(3) { append("<channel id=\"c$it\"><display-name>Channel $it</display-name></channel>") }
            repeat(3) { append("<programme channel=\"c$it\" start=\"${fmt.format(Date(now - 60_000))}\" stop=\"${fmt.format(Date(now + 3_600_000))}\"><title>$title</title></programme>") }
            append("</tv>")
        }
        val playlist = buildString {
            append("#EXTM3U\n")
            repeat(3) { append("#EXTINF:-1 tvg-id=\"c$it\" group-title=\"Fixture\",Channel $it\nhttp://stream.example.invalid/$it.ts\n") }
        }
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setBody(if (request.path == "/guide.xml") guide() else playlist)
        }
        server.start()
        var sources = listOf(PlaylistSource("full", "full", server.url("/full.m3u").toString(), useEmbeddedEpg = false))
        var guides = listOf(EpgSource("fullguide", "Guide", server.url("/guide.xml").toString()))
        mockkObject(LiveTvPreferences)
        every { LiveTvPreferences.currentPlaylists() } answers { sources }
        every { LiveTvPreferences.currentEpgSources() } answers { guides }
        every { LiveTvPreferences.currentSettings() } returns LiveTvSettings(playlistRefreshHours = 24, epgRefreshHours = 24)
        every { LiveTvPreferences.currentUserState() } returns LiveUserState()
        every { LiveTvPreferences.currentHiddenEverywhere() } returns HiddenEverywhere(emptyList())
        every { LiveTvPreferences.updatePlaylists(any()) } answers { sources = firstArg<(List<PlaylistSource>) -> List<PlaylistSource>>().invoke(sources) }
        every { LiveTvPreferences.updateEpgSources(any()) } answers { guides = firstArg<(List<EpgSource>) -> List<EpgSource>>().invoke(guides) }
        val queue = LiveTvRepository::class.java.getDeclaredField("refreshQueue").apply { isAccessible = true }.get(null) as GuideRefreshQueue
        suspend fun update() = withTimeout(25_000) { queue.submit(GuideRefreshRequest(forceEpg = true)) }
        fun stored() = EpgStore.range(now - 1, now + 1, light = false).values.flatten().map { it.title }
        val expected = getString(Res.string.livetv_repository_guide_update_storage_full)
        suspend fun expectKept() {
            update()
            val report = LiveTvLoadReport.lines.value.joinToString("\n")
            assertEquals(expected, LiveTvRepository.status.value.error, report)
            assertEquals(List(3) { "Stored programme" }, stored(), report)
        }
        try {
            update()
            assertEquals(List(3) { "Stored programme" }, stored(), LiveTvLoadReport.lines.value.joinToString("\n"))
            title = "New programme"

            // Full while the file is being read: the reader must not take it for a broken file.
            mockkObject(EpgStore)
            every { EpgStore.openStage() } returns object : GuideStage {
                override fun add(guide: Int, channel: String, programs: List<EpgProgram>) = full()
                override fun read(guide: Int, channel: String): List<EpgProgram> = emptyList()
                override fun close() {}
            }
            expectKept()

            // Full before anything is read.
            every { EpgStore.openStage() } answers { full() }
            expectKept()

            // With room again, the next update brings the new guide in.
            unmockkObject(EpgStore)
            update()
            assertNull(LiveTvRepository.status.value.error)
            assertEquals(List(3) { "New programme" }, stored())
        } finally {
            server.shutdown()
            unmockkObject(LiveTvPreferences, EpgStore)
            (helperField.get(null) as? SQLiteOpenHelper)?.close(); helperField.set(null, null)
        }
    }
}
