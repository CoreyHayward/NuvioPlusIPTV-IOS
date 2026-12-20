/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoDownloadDialogTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manifest = File(app.cacheDir, "local.m3u8")

    @After fun cleanup() {
        NuTubeDownloads.status.value = null
        manifest.delete()
    }

    @Test fun pickingSmallerDoesNotStartUntilConfirmed() {
        manifest.writeText("""
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720
            720.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360
            360.m3u8
        """.trimIndent())
        var closed = false
        compose.setContent {
            NuvioTheme {
                VideoDownloadDialog(1, Clip("Ab_0123-Xyz", "Local sample"),
                    resolve = { Uri.fromFile(manifest).toString() }) { closed = true }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("360p").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("720p").assertIsSelected()
        compose.onNodeWithText("360p").performClick().assertIsSelected()
        assertNull(NuTubeDownloads.status.value)
        compose.onNodeWithText(app.getString(com.nuvio.app.R.string.nt_download)).performClick()
        compose.runOnIdle {
            assertTrue(closed)
            assertEquals(360, NuTubeDownloads.status.value?.quality?.height)
        }
    }
}
