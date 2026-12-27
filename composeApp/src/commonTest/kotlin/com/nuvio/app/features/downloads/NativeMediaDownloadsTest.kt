package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NativeMediaDownloadsTest {
    private fun item(parent: String, type: String = "movie", status: DownloadStatus = DownloadStatus.Completed): DownloadItem =
        DownloadItem(
            id = "fixture", contentType = type, parentMetaId = parent,
            parentMetaType = type, videoId = "fixture", title = "Fixture",
            streamTitle = "Fixture source", providerName = "Fixture", sourceUrl = "https://example.invalid/fixture",
            fileName = "fixture.mp4", status = status, downloadedBytes = 5, totalBytes = 10,
            createdAtEpochMs = 0, updatedAtEpochMs = 0, errorMessage = "Fixture failure",
        )

    @Test
    fun separatesVideoAndMusicFromMovies() {
        assertNull(item("tt0000001").nativeMediaKind)
        assertEquals(MediaDownloadKind.Video, item("youtube:fixture").nativeMediaKind)
        assertEquals(MediaDownloadKind.Song, item("music:fixture", "music").nativeMediaKind)
    }

    @Test
    fun failedNativeMediaKeepsErrorAndPartialSize() {
        val row = item("youtube:fixture", status = DownloadStatus.Failed).asNativeMedia()
        assertEquals(MediaDownloadState.Failed, row.state)
        assertEquals("Fixture failure", row.problem)
        assertEquals(5L, row.bytes)
        assertEquals(10L, row.total)
    }
}
