/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.android

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.features.livetv.media.NuTubeDownloads
import com.nuvio.app.features.livetv.media.downloadQualities
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

class NuTubeExportTest {
    @Test fun savesPlayableVideoAndAudioFromOfflineFixture() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val input = File.createTempFile("local-video", ".mp4", app.cacheDir)
        val output = File(app.cacheDir, input.name + ".part")
        try {
            instrumentation.context.assets.open("subtitles/video.mp4").use { source ->
                input.outputStream().use { source.copyTo(it) }
            }
            runBlocking {
                withContext(Dispatchers.Main) {
                    val original = downloadQualities(app, Uri.fromFile(input).toString()).single()
                    withTimeout(60_000) { NuTubeDownloads.export(app, original, output) {} }
                }
            }
            assertTrue(output.length() > 0)
            assertTrue(NuTubeDownloads.hasAudioAndVideo(output))
        } finally {
            input.delete()
            output.delete()
        }
    }
}
