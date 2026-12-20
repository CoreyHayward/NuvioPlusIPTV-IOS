/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.livetv.media

import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoDownloadQualityTest {
    @Test fun lowerResolutionKeepsOnlyItsOwnVideoAndAudioGroup() {
        val uri = Uri.parse("https://example.invalid/master.m3u8")
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="high",NAME="HD",URI="hd.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="low",NAME="SD",URI="sd.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=200000,RESOLUTION=640x360,AUDIO="low"
            slow.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="high"
            720.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360,AUDIO="low"
            360.m3u8
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=50000,RESOLUTION=1920x1080,URI="preview.m3u8"
        """.trimIndent()
        val master = HlsPlaylistParser().parse(uri, playlist.byteInputStream()) as HlsMultivariantPlaylist
        val choices = master.downloadQualities(uri)
        assertEquals(listOf(720, 360), choices.map { it.height })
        val selected = checkNotNull(choices.last().item.localConfiguration)
        assertEquals(uri, selected.uri)
        assertEquals(MimeTypes.APPLICATION_M3U8, selected.mimeType)
        val filtered = master.copy(selected.streamKeys)
        assertEquals("360.m3u8", filtered.variants.single().url.lastPathSegment)
        assertEquals("low", filtered.audios.single().groupId)
    }

    @Test fun singlePlaylistKeepsTheHlsExportPathWithoutInventingResolutions() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val file = File.createTempFile("playlist", ".m3u8", context.cacheDir)
        try {
            file.writeText("""
                #EXTM3U
                #EXT-X-TARGETDURATION:4
                #EXTINF:4,
                part.ts
                #EXT-X-ENDLIST
            """.trimIndent())
            val choice = downloadQualities(context, Uri.fromFile(file).toString()).single()
            assertNull(choice.height)
            val selected = checkNotNull(choice.item.localConfiguration)
            assertEquals(MimeTypes.APPLICATION_M3U8, selected.mimeType)
            assertTrue(selected.streamKeys.isEmpty())
        } finally {
            file.delete()
        }
    }

    @Test fun progressiveFileOnlyOffersItsOriginalQuality() = runBlocking {
        val url = "https://example.invalid/file.mp4"
        val original = downloadQualities(RuntimeEnvironment.getApplication(), url).single()
        assertNull(original.height)
        assertEquals(url, original.item.localConfiguration?.uri.toString())
    }
}
