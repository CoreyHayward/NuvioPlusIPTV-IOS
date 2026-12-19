/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import kotlin.test.*

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28])
class VideoLibraryTest {
    @Test fun searchSkipsUnrelatedRowsAndKeepsProviderOrder() {
        val response = org.json.JSONObject("""{"contents":[
            {"videoRenderer":{"videoId":"Ab_0123-Xyz","title":{"runs":[{"text":"Trip"}]}}},
            {"ad":{"videoId":"00000000000"}},
            {"videoRenderer":{"videoId":"12345678901","title":{"simpleText":"Song"}}}
        ]}""")
        assertEquals(listOf("Trip", "Song"), VideoLibrary.parseResults(response).map { it.title })
    }

    @Test fun limitsDownloadsToPublicVideoIds() {
        val id = "Ab_0123-Xyz"
        for (url in listOf(id, "youtu.be/$id?t=5", "https://m.youtube.com/watch?v=$id&list=x",
            "https://www.youtube.com/shorts/$id", "youtube.com/embed/$id")) assertEquals(id, VideoLibrary.id(url))
        for (url in listOf("youtube.com.evil.invalid/watch?v=$id", "file:///tmp/$id", "../$id",
            "https://youtube.com@example.org/watch?v=$id", "https://youtube.com/watch?v=../test", "not-an-id"))
            assertNull(VideoLibrary.id(url))
    }

    @Test fun libraryKeepsTitlesAndOrderButNotDuplicates() {
        val first = Clip("Ab_0123-Xyz", "Café & music", "Jazz", "4:02")
        val second = Clip("12345678901", "new")
        assertEquals(listOf(first, second), VideoLibrary.decode(VideoLibrary.encode(listOf(first, second, first))))
        assertTrue(VideoLibrary.decode("[[\"../path\"]]").isEmpty())
        assertTrue(VideoLibrary.decode("invalid").isEmpty())
    }

    @Test fun webDavStaysWithinCollection() {
        val root = "https://example.org/music/"
        assertTrue(insideCollection(root, root + "Jazz/Track.mp3"))
        assertFalse(insideCollection(root, "https://example.org/music2/track.mp3"))
        assertFalse(insideCollection(root, "https://other.invalid/music/track.mp3"))
    }
}
