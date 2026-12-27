/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import android.app.Application
import android.os.Looper
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NuTubeDownloadServiceTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val clip = Clip("Ab_0123-Xyz", "Offline example")
    private val dir = NuTubeDownloads.directory(app, 1)

    @Before fun setup() {
        NuTubeDownloads.status.value = null
        mockkObject(LiveTvPreferences, TrailerPlaybackResolver)
        every { LiveTvPreferences.activeProfile } returns MutableStateFlow(1)
        every { LiveTvPreferences.settings } returns MutableStateFlow(LiveTvSettings(videosEnabled = true))
        coEvery { TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(any()) } returns null
    }

    @After fun cleanup() {
        NuTubeDownloads.status.value = null
        NuTubeDownloads.file(dir, clip).delete()
        unmockkObject(LiveTvPreferences, TrailerPlaybackResolver)
    }

    @Test fun repeatDownloadFromDiscoverKeepsTheOfflineCopyWithoutResolvingAgain() {
        dir.mkdirs()
        val saved = NuTubeDownloads.file(dir, clip)
        val bytes = byteArrayOf(1, 2, 3)
        saved.writeBytes(bytes)
        val controller = Robolectric.buildService(VideoDownloadService::class.java).create()
        try {
            NuTubeDownloads.start(app, 1, clip)
            controller.get().onStartCommand(shadowOf(app).nextStartedService, 0, 1)
            val end = System.nanoTime() + 5_000_000_000L
            while (NuTubeDownloads.status.value?.failed == false && System.nanoTime() < end) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            coVerify(exactly = 0) { TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(any()) }
            assertNull(NuTubeDownloads.status.value)
            assertArrayEquals(bytes, saved.readBytes())
        } finally {
            controller.destroy()
        }
    }

    @Test fun oldServiceTeardownCannotEraseAnImmediateRetryOfTheSameClip() {
        coEvery { TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(any()) } coAnswers { awaitCancellation() }
        val controller = Robolectric.buildService(VideoDownloadService::class.java).create()
        NuTubeDownloads.start(app, 1, clip)
        controller.get().onStartCommand(shadowOf(app).nextStartedService, 0, 1)
        NuTubeDownloads.cancel(app)
        NuTubeDownloads.start(app, 1, clip)
        val retry = checkNotNull(NuTubeDownloads.status.value)
        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(retry, NuTubeDownloads.status.value)
    }

    @Test fun videosSavedByAnyProfileShowInEveryProfile() {
        val old = java.io.File(app.noBackupFilesDir, "nutube/2").apply { mkdirs() }
        java.io.File(old, "${clip.id}.mp4").writeBytes(byteArrayOf(4, 5))

        assertEquals(listOf(clip.id), NuTubeDownloads.saved(app, 1).map { it.clip.id })
        assertFalse(old.exists())
        assertTrue(NuTubeDownloads.remove(app, 1, clip.id))
        assertTrue(NuTubeDownloads.saved(app, 2).isEmpty())
    }

    @Test fun eachProfileKeepsItsOwnPlaceInASharedVideo() {
        val old = java.io.File(app.noBackupFilesDir, "nutube/2").apply { mkdirs() }
        java.io.File(old, "${clip.id}.mp4").writeBytes(byteArrayOf(4, 5))
        java.io.File(old, "${clip.id}.position").writeText("9000")

        assertEquals(9_000L, NuTubeDownloads.position(app, 2, clip.id))
        assertEquals(0L, NuTubeDownloads.position(app, 1, clip.id))
        NuTubeDownloads.notePosition(app, 1, clip.id, 20_000L, 100_000L, false)
        assertEquals(20_000L, NuTubeDownloads.position(app, 1, clip.id))
        assertEquals(9_000L, NuTubeDownloads.position(app, 2, clip.id))

        NuTubeDownloads.forget(app, 2)
        assertEquals(0L, NuTubeDownloads.position(app, 2, clip.id))
        assertEquals(20_000L, NuTubeDownloads.position(app, 1, clip.id))
        assertTrue(NuTubeDownloads.remove(app, 2, clip.id))
        assertEquals(0L, NuTubeDownloads.position(app, 1, clip.id))
    }
}
