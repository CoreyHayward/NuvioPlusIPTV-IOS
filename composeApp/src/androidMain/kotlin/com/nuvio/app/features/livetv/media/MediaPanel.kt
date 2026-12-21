/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.livetv.media

import android.content.Context
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.app.R
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.ui.MediaPages
import com.nuvio.app.features.livetv.sports.SportsArtwork
import com.nuvio.app.features.livetv.sports.SportsLogoResolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun installMediaPages(app: Context) {
    SportsArtwork.crest = { team ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SportsLogoResolver.resolve(app, team)?.url }
    }
    SportsArtwork.league = { league, url -> SportsLogoResolver.resolveLeague(app, league.id, league.name, url) }
    MediaPages.forget = { id ->
        if (id > 1) {
            NuTubeDownloads.forget(app, id)
            app.getSharedPreferences("nutube_$id", 0).edit().clear().apply()
            app.getSharedPreferences("music_library_$id", 0).edit().clear().apply()
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                clearLinkedMedia(app, id)
                NuTubeDownloads.directory(app, id).listFiles()?.forEach { it.delete() }
                ProtectedProfilePreferences(app, "media_sources", "nuvio.media_sources").write(id, null)
            }
        }
    }
    com.nuvio.app.features.downloads.DownloadRules.watchApp(app)
    installDownloadRows(app)
    installContinueVideos()
    MediaPages.videosAvailable = includesVideos
    installMediaOptions()
    // NuTube videos and songs on the Downloads page, their rows in Settings › Downloads.
    installMediaDownloads(app)
    MediaPages.musicBar = { modifier ->
        val settings by com.nuvio.app.features.livetv.data.LiveTvPreferences.settings.collectAsState()
        settings.musicEnabled && com.nuvio.mobilemedia.MusicBar(modifier) { MediaPages.open(MediaPages.MUSIC) }
    }
    MediaPages.content = { videos, profile, close, inline ->
        key(profile, videos) {
            val tokens = MaterialTheme.nuvio
            val title = if (videos) "NuTube" else stringResource(R.string.nt_music)
            // The page itself: its heading (name and icons), tabs and content, like the app's other pages.
            @Composable
            fun Page(onBack: (() -> Unit)?) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    LinkedMedia(videos, profile, title, onBack) {
                        if (videos) VideoPage(profile) else MusicPage(profile)
                    }
                }
            }
            if (inline != null) {
                // In the menu bar: a page under the bar, which stays on screen. Back leaves the page.
                androidx.activity.compose.BackHandler(onBack = close)
                Surface(color = tokens.colors.background, contentColor = tokens.colors.textPrimary, modifier = Modifier.fillMaxSize()) {
                    // Keep the bar's clearance inside the surface so the tab below cannot show or receive taps.
                    Box(inline.statusBarsPadding()) { Page(onBack = null) }
                }
            } else {
                // Opened from another page (More, Live TV, Settings): over everything, with a back arrow.
                Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false)) {
                    Surface(color = tokens.colors.background, contentColor = tokens.colors.textPrimary,
                        modifier = Modifier.fillMaxSize()) {
                        Box(Modifier.safeDrawingPadding().imePadding()) { Page(onBack = close) }
                    }
                }
            }
        }
    }
}

internal fun newPlayer(context: Context, video: Boolean): ExoPlayer =
    ExoPlayer.Builder(context.applicationContext).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(if (video) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        setHandleAudioBecomingNoisy(true)
    }

@Composable
internal fun ActionStrip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content)
}

@Composable
internal fun PlaybackControls(
    player: ExoPlayer,
    video: Boolean,
    fullscreen: Boolean = false,
    resize: (() -> Unit)? = null,
    stop: () -> Unit,
) {
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var playing by remember { mutableStateOf(player.playWhenReady) }
    var failed by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var shuffle by remember { mutableStateOf(player.shuffleModeEnabled) }
    var repeat by remember { mutableStateOf(player.repeatMode) }
    var speed by remember { mutableFloatStateOf(player.playbackParameters.speed) }
    var aspect by remember { mutableFloatStateOf(16f / 9) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            title = player.mediaMetadata.title?.toString().orEmpty()
            failed = player.playerError != null
            val size = player.videoSize
            if (size.height > 0 && size.width > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            delay(400)
        }
    }
    if (video) {
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
        val context = LocalContext.current
        val view = remember(context) { TextureView(context) }
        DisposableEffect(player, view) {
            player.setVideoTextureView(view)
            onDispose { player.clearVideoTextureView(view) }
        }
        val screen = LocalConfiguration.current
        val height = if (fullscreen) (screen.screenHeightDp - 186).coerceAtLeast(88).dp
            else minOf(260, screen.screenHeightDp / 3).dp
        Box(Modifier.fillMaxWidth().height(height).background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { view }, modifier = Modifier.aspectRatio(aspect),
                update = { it.keepScreenOn = playing })
        }
    }
    if (!fullscreen && title.isNotBlank()) Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleMedium)
    if (failed) Text(stringResource(R.string.nt_failed))
    if (duration > 0) Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(value = scrubbing ?: (position.toFloat() / duration).coerceIn(0f, 1f),
            onValueChange = { scrubbing = it }, onValueChangeFinished = {
                scrubbing?.let { player.seekTo((duration * it).toLong()) }
                scrubbing = null
            }, modifier = Modifier.weight(1f))
        Text(clock(position) + " / " + clock(duration), style = MaterialTheme.typography.labelSmall)
    }
    ActionStrip {
        if (!video) TextButton(onClick = { player.seekToPrevious() }) { Text(stringResource(R.string.nt_previous)) }
        Button(onClick = {
            if (playing) player.pause() else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                if (failed) player.prepare()
                player.play()
            }
        }) { Text(stringResource(if (playing) R.string.nt_pause else R.string.nt_play)) }
        if (!video) {
            TextButton(onClick = { player.seekToNext() }) { Text(stringResource(R.string.nt_next)) }
            com.nuvio.app.core.ui.Chip(stringResource(R.string.nt_shuffle), shuffle, onClick = { shuffle = !shuffle; player.shuffleModeEnabled = shuffle })
            com.nuvio.app.core.ui.Chip(stringResource(if (repeat == Player.REPEAT_MODE_ONE) R.string.nt_repeat_one else R.string.nt_repeat),
                repeat != Player.REPEAT_MODE_OFF, onClick = {
                    repeat = (repeat + 1) % 3
                    player.repeatMode = repeat
                })
        } else {
            TextButton(onClick = {
                speed = if (speed >= 2f) 0.5f else speed + 0.25f
                player.setPlaybackSpeed(speed)
            }) { Text("$speed×") }
        }
        if (resize != null) TextButton(onClick = resize) {
            Text(stringResource(if (fullscreen) R.string.nt_collapse else R.string.nt_expand))
        }
        TextButton(onClick = stop) { Text(stringResource(R.string.nt_stop)) }
    }
}

private fun clock(ms: Long): String = (ms / 60000).toString() + ":" + (ms / 1000 % 60).toString().padStart(2, '0')
