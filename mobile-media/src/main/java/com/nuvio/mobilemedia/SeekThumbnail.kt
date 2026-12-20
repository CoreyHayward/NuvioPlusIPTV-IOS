/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TimeBar
import com.nuvio.mobilemedia.youtube.YouTubeStoryboards
import com.nuvio.mobilemedia.youtube.openYouTubeStoryboardFrameSource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SeekScrub : TimeBar.OnScrubListener {
    var positionMs by mutableStateOf<Long?>(null)
        private set
    private var bar: TimeBar? = null

    fun attach(view: PlayerView) {
        bar = view.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_progress) as? TimeBar
        bar?.addListener(this)
    }

    fun detach() {
        bar?.removeListener(this)
        bar = null
        positionMs = null
    }

    override fun onScrubStart(timeBar: TimeBar, position: Long) { positionMs = position }
    override fun onScrubMove(timeBar: TimeBar, position: Long) { positionMs = position }
    override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) { positionMs = null }
}

@Composable
internal fun BoxScope.SeekThumbnail(id: String, positionMs: Long?) {
    val context = LocalContext.current
    val version by YouTubeStoryboards.version.collectAsState()
    val board = remember(id, version) { YouTubeStoryboards.get(id) }
    val width = with(LocalDensity.current) { 116.dp.roundToPx() }
    val position by rememberUpdatedState(positionMs)
    var frame by remember(id, board) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(id, board, width) {
        if (board == null) {
            snapshotFlow { position != null }.collect { if (it) YouTubeStoryboards.ensure(id) }
            return@LaunchedEffect
        }
        val source = openYouTubeStoryboardFrameSource(context, board, id)
        try {
            // Decode once per tile even during a continuous drag. Keep only the latest
            // position while the sheet downloads, and never queue parallel decodes.
            val tileMs = runCatching { board.groupSize.durationEachMS.toLong() }
                .getOrDefault(1_000L).coerceAtLeast(1L)
            snapshotFlow { position?.div(tileMs) }.conflate().collect { tile ->
                frame = if (tile == null) null else withContext(Dispatchers.IO) {
                    runCatching { source.frameAt(tile * tileMs, width) }.getOrNull()
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { source.close() }
        }
    }
    if (positionMs != null) {
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp)
                .background(Color.Black.copy(alpha = .84f), RoundedCornerShape(8.dp)).padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            frame?.let { Image(it, null, Modifier.size(116.dp, 65.dp)) }
            Text(seekTime(positionMs), color = Color.White)
        }
    }
}

internal fun seekTime(positionMs: Long): String {
    val s = positionMs.coerceAtLeast(0L) / 1000
    fun two(n: Long) = n.toString().padStart(2, '0')
    val minutes = if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}" else (s / 60).toString()
    return "$minutes:${two(s % 60)}"
}
