package com.nuvio.app.features.livetv.player

import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class LiveHlsRepairTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun `valid media playlist is unchanged`() {
        val text = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nsegment.ts\n"
        val bytes = LiveHlsRepair.readPlaylist(ByteArrayInputStream(text.toByteArray()))!!
        assertEquals(text, LiveHlsRepair.fix(bytes))
    }

    @Test fun `repair parser accepts BOM whitespace and missing bandwidth`() {
        val text = "\uFEFF \n#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1920x1080\nvideo.m3u8\n"
        val playlist = LenientLiveHlsPlaylistParserFactory().createPlaylistParser().parse(
            Uri.parse("https://example.invalid/live.m3u8"), ByteArrayInputStream(text.toByteArray())
        ) as HlsMultivariantPlaylist
        assertEquals(1, playlist.variants.size)
        assertEquals(5_000_000, playlist.variants.single().format.peakBitrate)
    }

    @Test fun `media playlist without a header is repaired and existing bandwidth is retained`() {
        val media = "#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nsegment.ts\n#EXT-X-ENDLIST\n"
        val parsed = LenientLiveHlsPlaylistParserFactory().createPlaylistParser().parse(
            Uri.parse("https://fixture.invalid/video.m3u8"), ByteArrayInputStream(media.toByteArray()))
        assertTrue(parsed is androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist)
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=123456,RESOLUTION=1280x720\nvideo.m3u8\n"
        assertEquals(master, LiveHlsRepair.fix(master.toByteArray()))
    }

    @Test fun `missing audio rendition name and group are filled without changing its address`() {
        val text = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"audio.m3u8?token=fixture\"\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=123456,AUDIO=\"default\"\nvideo.m3u8\n"
        val fixed = LiveHlsRepair.fix(text.toByteArray())!!
        assertTrue(fixed.contains("NAME=\"Main\""))
        assertTrue(fixed.contains("GROUP-ID=\"default\""))
        assertTrue(fixed.contains("audio.m3u8?token=fixture"))
        val parsed = LenientLiveHlsPlaylistParserFactory().createPlaylistParser().parse(
            Uri.parse("https://fixture.invalid/master.m3u8"), ByteArrayInputStream(text.toByteArray())) as HlsMultivariantPlaylist
        assertEquals(1, parsed.audios.size)
    }

    @Test fun `non playlist and excessive leading whitespace never reach the media parser`() {
        for (text in listOf("<html>#EXTM3U</html>", " ".repeat(2049) + "#EXTM3U\n", "", "not HLS")) {
            assertNull(LiveHlsRepair.readPlaylist(ByteArrayInputStream(text.toByteArray())))
        }
    }

    @Test fun `actual built in live HLS source prepares repaired master and child playlists`() {
        val base = "https://fixture.invalid/live/"
        val opened = CopyOnWriteArrayList<String>()
        val manifests = mapOf(
            base + "master.m3u8" to "\uFEFF \n#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1280x720\nvideo.m3u8\n",
            base + "video.m3u8" to "#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nsegment.ts\n#EXT-X-ENDLIST\n",
        )
        val dataSource = DataSource.Factory {
            object : DataSource {
                private var delegate: ByteArrayDataSource? = null
                override fun addTransferListener(listener: TransferListener) = Unit
                override fun open(dataSpec: DataSpec): Long {
                    val url = dataSpec.uri.toString()
                    opened += url
                    return ByteArrayDataSource(checkNotNull(manifests[url]) { "Unexpected request: $url" }.toByteArray())
                        .also { delegate = it }.open(dataSpec)
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(delegate).read(buffer, offset, length)
                override fun getUri(): Uri? = delegate?.uri
                override fun close() { delegate?.close(); delegate = null }
            }
        }
        val source = createLiveTvHlsMediaSource(dataSource,
            MediaItem.Builder().setUri(base + "master.m3u8").setMimeType(MimeTypes.APPLICATION_M3U8).build())
        var timeline: Timeline? = null
        val caller = MediaSource.MediaSourceCaller { _, updated -> timeline = updated }
        source.prepareSource(caller, null, PlayerId.UNSET)
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (timeline == null && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                source.maybeThrowSourceInfoRefreshError()
                Thread.sleep(2)
            }
            assertNotNull("Built-in Live TV source did not prepare the repaired HLS", timeline)
            assertTrue(opened.contains(base + "video.m3u8"))
            assertEquals(6_000_000L, timeline!!.getWindow(0, Timeline.Window()).durationUs)
        } finally { source.releaseSource(caller) }
    }

    @Test fun `continuous TS on an m3u8 link is rejected after first byte`() {
        var reads = 0
        val stream = object : InputStream() {
            override fun read(): Int {
                check(++reads == 1) { "Read past the binary stream header" }
                return 0x47
            }
        }
        assertNull(LiveHlsRepair.readPlaylist(stream))
        assertEquals(1, reads)
    }

    @Test fun `oversized purported manifest has a bounded read`() {
        var reads = 0
        val prefix = "#EXTM3U\n".toByteArray()
        val stream = object : InputStream() {
            override fun read(): Int = (if (reads < prefix.size) prefix[reads].toInt() else 32).also { reads++ }
        }
        assertNull(LiveHlsRepair.readPlaylist(stream))
        assertEquals(4 * 1024 * 1024 + 1, reads)
    }
}
