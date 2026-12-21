/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import com.music.bitchord.data.YtMusicRepository.SongPage
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MusicCollectionDownloadTest {
    private fun song(id: String) = Song(id, "Track $id", "Artist", null)
    private fun item(id: String, status: MusicDownloadStatus, fraction: Float = 0f) =
        MusicDownloadItem(song(id), status, fraction, 0L, 0L)

    @Test fun albumWithNoMorePagesNeedsNoExtraLookup() = runBlocking {
        val album = listOf(song("one"), song("two"))
        assertSame(album, collectionTracks(album, null) { error("Unexpected page") })
    }

    @Test fun downloadAllIncludesUnvisitedPagesButNoRecommendations() = runBlocking {
        val songs = (1..54).map { song(it.toString()) }
        val pages = mutableListOf<String>()
        val result = collectionTracks(songs.take(20), "a") { token ->
            pages += token
            when (token) {
                "a" -> Result.success(SongPage(songs.subList(20, 40), "b"))
                "b" -> Result.success(SongPage(songs.drop(40), null, suggested = listOf(song("extra"))))
                else -> error("Unexpected page")
            }
        }
        assertEquals(listOf("a", "b"), pages)
        assertEquals(songs, result)
        assertEquals(songs, queuedCollection(emptyList(), result).map { it.song })
    }

    @Test fun interruptedOrRepeatingPagesDoNotReportAShortAlbumAsComplete() = runBlocking {
        val first = listOf(song("one"))
        val failed = runCatching {
            collectionTracks(first, "next") { Result.failure(IllegalStateException("offline")) }
        }
        assertTrue(failed.isFailure)
        var count = 0
        val repeated = runCatching {
            collectionTracks(first, "a") { token ->
                check(++count <= 2)
                Result.success(SongPage(emptyList(), if (token == "a") "b" else "a"))
            }
        }
        assertTrue(repeated.isFailure)
        assertEquals(2, count)
    }

    @Test fun onlyOneFilePerRemoteTrackWithoutChangingPlaylistOrder() {
        val tracks = listOf(song("a"), song(""), song("b"), song("a").copy(title = "Alternate"),
            song("local").copy(localUri = "content://music/1"))
        val files = queuedCollection(emptyList(), tracks)
        assertEquals(listOf(song("a"), song("b")), files.map { it.song })
        assertEquals(files, queuedCollection(files, tracks))
        assertEquals(2, collectionProgress(tracks, false, MusicDownloadsState()).total)
    }

    @Test fun keepsExistingFilesAndResumesOnlyFailures() {
        val existing = MusicDownloadStatus.entries.map {
            SongFile(song(it.name), it, bytes = 321L, uri = "content://music/${it.name}")
        }
        val updated = queuedCollection(existing, existing.map { it.song } + song("new"))
        assertEquals(existing.size + 1, updated.size)
        for ((old, new) in existing.zip(updated)) {
            if (old.status == MusicDownloadStatus.FAILED) {
                assertEquals(old.copy(status = MusicDownloadStatus.QUEUED), new)
            } else assertSame(old, new)
        }
        assertEquals("new", updated.last().videoId)
    }

    @Test fun completedFirstPageStillOffersDownloadRest() {
        val songs = listOf(song("a"))
        val state = MusicDownloadsState(items = listOf(item("a", MusicDownloadStatus.COMPLETE)))
        assertTrue(collectionProgress(songs, true, state).canQueue)
        assertFalse(collectionProgress(songs, false, state).canQueue)
        assertFalse(collectionProgress(emptyList(), false, state).canQueue)
    }

    @Test fun activeTrackDoesNotPreventQueueingTheRest() {
        val downloads = MusicDownloadsState(items = listOf(
            item("a", MusicDownloadStatus.COMPLETE),
            item("b", MusicDownloadStatus.DOWNLOADING, 0.5f)
        ))
        val album = listOf(song("a"), song("b"))
        assertTrue(collectionProgress(album + song("c"), false, downloads).canQueue)
        val progress = collectionProgress(album, false, downloads)
        assertFalse(progress.canQueue)
        assertEquals(0.75f, progress.fraction, 0.001f)
        assertTrue(collectionProgress(album, false, downloads.copy(paused = true)).paused)
    }
}
