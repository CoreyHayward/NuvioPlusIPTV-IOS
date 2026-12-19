/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.delay

internal fun videoColumns(widthDp: Int, preferred: Int): Int =
    if (widthDp < 600) 1 else minOf(widthDp / 190, preferred.coerceIn(3, 5))

@Composable
internal fun AndroidClock() {
    AndroidView({ android.widget.TextClock(it) })
}

// Adapted from Nuvio One YouTubeThumbnailPreview, via Nuvio + IPTV. See MEDIA_CREDITS.md.
// More is a deliberate touch target. Scrolling a feed never starts a decoder.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun MutedPreview(item: YtItem, feed: YouTubeViewModel) {
    val context = LocalContext.current.applicationContext
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (state != Lifecycle.State.RESUMED) return
    var clip by remember(item.videoId) { mutableStateOf<YtPlayable?>(null) }
    DisposableEffect(item.videoId) { onDispose { feed.cancelPreview(item) } }
    LaunchedEffect(item.videoId) {
        delay(1_500)
        clip = feed.previewVideo(item)
        delay(30_000)
        clip = null
    }
    val current = clip ?: return
    val player = remember(current) {
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(videoDataSource(current.headers)))
            .build().apply {
                volume = 0f
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setMaxVideoSize(854, 480).build()
            }
    }
    DisposableEffect(player) {
        player.setMediaItem(MediaItem.fromUri(current.url))
        player.prepare()
        player.play()
        onDispose { player.release() }
    }
    AndroidView({ PlayerView(it).apply { useController = false; this.player = player } },
        Modifier.fillMaxWidth().aspectRatio(16f / 9), onRelease = { it.player = null })
}
