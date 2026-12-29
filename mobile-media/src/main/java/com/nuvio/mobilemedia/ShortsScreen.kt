/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.nuvio.mobilemedia.youtube.*

internal fun shortDirection(drag: Float, threshold: Float): Boolean? = when {
    drag <= -threshold -> false // next
    drag >= threshold -> true // previous
    else -> null
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ShortsScreen(
    video: YtPlayable,
    player: ExoPlayer,
    details: YouTubePlayerViewModel,
    feed: YouTubeViewModel,
    advance: (previous: Boolean) -> Unit,
    save: SaveClip,
    download: Download,
    close: () -> Unit,
    status: @Composable BoxScope.() -> Unit
) {
    val state by details.state.collectAsState()
    val info = state.info
    val context = LocalContext.current
    val move by rememberUpdatedState(advance)
    var panel by remember(video.videoId) { mutableStateOf(false) }
    var comments by remember(video.videoId) { mutableStateOf(false) }
    var menu by remember(video.videoId) { mutableStateOf(false) }
    var paused by remember { mutableStateOf(!player.playWhenReady) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                paused = !playWhenReady
            }
        }
        player.addListener(listener)
        paused = !player.playWhenReady
        onDispose { player.removeListener(listener) }
    }
    // Wait until Android has attached the video surface before starting the decoder.
    // Starting on a placeholder surface can leave the first loop black on some devices.
    LaunchedEffect(player) {
        withFrameNanos { }
        if (player.playbackState == Player.STATE_IDLE && player.playerError == null) player.prepare()
    }
    fun toggle() { if (player.playWhenReady) player.pause() else player.play() }
    val screenOn by rememberKeepScreenOn(player)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { PlayerView(it).apply { useController = false } },
            update = {
                it.player = player
                it.keepScreenOn = screenOn
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.player = null }
        )
        Box(Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to Color.Black.copy(.45f), .28f to Color.Transparent,
                .62f to Color.Transparent, 1f to Color.Black.copy(.8f)))
            .pointerInput(video.videoId) {
                var drag = 0f
                detectVerticalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = { shortDirection(drag, 56.dp.toPx())?.let(move) }
                ) { change, dy -> change.consume(); drag += dy }
            }
            .pointerInput(player) { detectTapGestures { toggle() } })
        Row(Modifier.statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ShortAction(Icons.AutoMirrored.Filled.ArrowBack, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_close_shorts), action = close)
            Text(androidx.compose.ui.res.stringResource(R.string.nutube_tab_shorts), color = Color.White, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).weight(1f))
            ShortAction(if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                if (paused) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_play) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_pause), action = ::toggle)
        }
        if (paused) ShortAction(Icons.Default.PlayArrow, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_resume), Modifier.align(Alignment.Center), action = ::toggle)
        Column(Modifier.align(Alignment.CenterEnd).systemBarsPadding().padding(top = 64.dp, end = 8.dp, bottom = 8.dp)
            .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ShortAction(Icons.Default.KeyboardArrowUp, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_previous_short)) { move(true) }
            ShortAction(Icons.Default.KeyboardArrowDown, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_next_short)) { move(false) }
            if (state.signedIn && info != null) {
                ShortAction(Icons.Default.ThumbUp, if (info.liked) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_remove_like) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_music_ui_like), selected = info.liked) { details.toggleLike() }
                ShortAction(Icons.Default.ThumbDown, if (info.disliked) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_remove_dislike) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_youtube_ui_dislike), selected = info.disliked) { details.toggleDislike() }
            }
            ShortAction(Icons.Default.ChatBubbleOutline, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_detail_comments_title)) { comments = true; panel = true }
            ShortAction(Icons.Default.Share, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_music_ui_share)) {
                sharePlainText(context, "Share Short", "https://www.youtube.com/shorts/${video.videoId}")
            }
            Box {
                ShortAction(Icons.Default.MoreVert, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_more_actions)) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem({ Text(androidx.compose.ui.res.stringResource(R.string.touch_media_more_and_quality)) }, { menu = false; comments = false; panel = true })
                    DropdownMenuItem({ Text(androidx.compose.ui.res.stringResource(R.string.touch_media_save)) }, { menu = false; save("saved", video.videoId, video.title, info?.author.orEmpty()) })
                    DropdownMenuItem({ Text(androidx.compose.ui.res.stringResource(R.string.touch_media_watch_later)) }, { menu = false; save("later", video.videoId, video.title, info?.author.orEmpty()) })
                    DropdownMenuItem({ Text(androidx.compose.ui.res.stringResource(R.string.touch_media_download)) }, { menu = false; download(video.videoId, video.title, info?.author.orEmpty()) })
                    if (info?.channelId != null) DropdownMenuItem({ Text(androidx.compose.ui.res.stringResource(R.string.touch_youtube_ui_hide_this_channel)) }, { menu = false; details.hideChannel() })
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 16.dp, end = 68.dp, bottom = 18.dp)) {
            state.message?.let { Text(it, color = Color.White, maxLines = 2) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                info?.channelId?.let { id ->
                    Text(info.author, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                            .clickable { close(); feed.openChannel(id, info.author) }.padding(vertical = 12.dp))
                }
                if (state.signedIn && info != null) TextButton({ details.toggleSubscribe() }) {
                    Text(if (info.subscribed) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_unsubscribe) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_youtube_ui_subscribe), color = Color.White)
                }
            }
            Text(video.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
        }
        status()
        if (panel) YouTubePlayerPanel(video.videoId, details, player, commentsFirst = comments) { panel = false }
    }
}

@Composable
private fun ShortAction(icon: ImageVector, label: String, modifier: Modifier = Modifier,
                        selected: Boolean = false, action: () -> Unit) {
    IconButton(action, modifier.background(if (selected) MaterialTheme.colorScheme.primary
        else Color.Black.copy(alpha = .45f), CircleShape)) {
        Icon(icon, label, tint = Color.White)
    }
}
