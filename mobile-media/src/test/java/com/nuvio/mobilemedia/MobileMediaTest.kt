/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import com.nuvio.mobilemedia.music.IntegrationKeys
import com.nuvio.mobilemedia.music.MusicRuntime
import com.nuvio.mobilemedia.youtube.AccountScope
import com.nuvio.mobilemedia.youtube.YouTubeAccountState
import com.nuvio.mobilemedia.youtube.YouTubeHistoryItem
import org.junit.Assert.*
import org.junit.Test

class MobileMediaTest {
    @Test fun phoneUsesOneColumnAndLargerDisplaysRespectUserAndWidth() {
        assertEquals(1, videoColumns(420, 5))
        assertEquals(3, videoColumns(600, 5))
        assertEquals(3, videoColumns(1280, 3))
        assertEquals(5, videoColumns(1280, 5))
    }

    @Test fun activationRequiresADeviceCode() {
        assertNull(YouTubeAccountState().activateLink)
        assertEquals("https://www.youtube.com/activate?user_code=AB-CD",
            YouTubeAccountState(code = "AB CD").activateLink)
    }

    @Test fun unfinishedVideosUseLocalResumeAndBoundedProgress() {
        val entry = YouTubeHistoryItem("abcdefghijk", "Film", null, null, 50_000, 100_000, 1L)
        assertFalse(entry.isFinished)
        assertEquals(50, entry.percent)
        assertEquals(0, entry.copy(durationMs = 0).percent)
        assertEquals(100, entry.copy(positionMs = 200_000).percent)
        assertTrue(entry.copy(positionMs = 96_000).isFinished)
    }

    @Test fun integrationKeysArePrivateAndRequireBothParts() {
        assertFalse(IntegrationKeys.Client("client", " ").ready)
        val client = IntegrationKeys.Client("client", "test-only")
        assertTrue(client.ready)
        assertFalse(client.toString().contains("test-only"))
    }

    @Test fun removingOneProfileCancelsOnlyItsWorkers() {
        val a = MusicRuntime(2, AccountScope(Any()))
        val b = MusicRuntime(3, AccountScope(Any()))
        assertNotEquals(a.name("nuvio_music_clients"), b.name("nuvio_music_clients"))
        a.removeData()
        assertTrue(a.removed)
        assertTrue(a.job.isCancelled)
        assertTrue(b.job.isActive)
        b.removeData()
    }
}
