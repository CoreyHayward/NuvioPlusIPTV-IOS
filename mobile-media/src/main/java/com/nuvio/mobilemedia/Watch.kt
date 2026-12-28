/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*
import kotlin.math.pow

/**
 * A NuTube video, like the YouTube app: the picture with its own buttons on top, then the title, channel, a row of
 * actions, comments and Up next. [docked]: shrunk to a bar above the menu bar while you browse; tap it to open again.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun Watch(video: YtPlayable, feed: YouTubeViewModel, details: YouTubePlayerViewModel,
                   switch: (YtPlayable) -> Unit, download: Download, save: SaveClip,
                   docked: Boolean, dock: () -> Unit, expand: () -> Unit, close: () -> Unit) {
    WatchOrientation()
    key(video) { WatchItem(video, feed, details, switch, download, save, docked, dock, expand, close) }
}

/**
 * Full screen and the screen's turn, kept for as long as videos are open (not per drawing of the page), so a page
 * being redrawn can never turn the phone back upright. [reset] puts the app's own orientation back once the video
 * closes.
 */
internal object WatchScreen {
    /** Full screen picked with the button: the phone is turned sideways for it. */
    var asked by mutableStateOf(false)
    /** Left full screen while sideways: the screen stays upright until the phone itself is held upright. */
    var holdUpright by mutableStateOf(false)
    /** The app's orientation before NuTube first turned the screen. */
    internal var original: Int? = null

    fun reset(context: Context) {
        asked = false
        holdUpright = false
        val before = original ?: return
        original = null
        context.findActivity()?.let { if (it.requestedOrientation != before) it.requestedOrientation = before }
    }
}

@Composable
private fun WatchOrientation() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lock = when {
        WatchScreen.asked -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        WatchScreen.holdUpright -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else -> null
    }
    LaunchedEffect(activity, lock) {
        if (activity == null) return@LaunchedEffect
        if (lock != null) {
            if (WatchScreen.original == null) WatchScreen.original = activity.requestedOrientation
            if (activity.requestedOrientation != lock) activity.requestedOrientation = lock
        } else {
            WatchScreen.original?.let { if (activity.requestedOrientation != it) activity.requestedOrientation = it }
            WatchScreen.original = null
        }
    }
    // Once the phone is held upright again, let it turn freely (sideways = full screen again).
    if (WatchScreen.holdUpright) DisposableEffect(Unit) {
        val listener = object : android.view.OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != android.view.OrientationEventListener.ORIENTATION_UNKNOWN && (degrees < 25 || degrees > 335)) {
                    WatchScreen.holdUpright = false
                }
            }
        }
        if (listener.canDetectOrientation()) listener.enable() else WatchScreen.holdUpright = false
        onDispose { listener.disable() }
    }
}

private fun Context.findActivity(): android.app.Activity? {
    var base: Context? = this
    while (base is android.content.ContextWrapper) {
        if (base is android.app.Activity) return base
        base = base.baseContext
    }
    return null
}

/** Lets the video reach the screen's edges inside a page that keeps [by] of room on each side. */
private fun Modifier.bleed(by: Dp) = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val width = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun WatchItem(video: YtPlayable, feed: YouTubeViewModel, details: YouTubePlayerViewModel,
                      switch: (YtPlayable) -> Unit, download: Download, save: SaveClip,
                      docked: Boolean, dock: () -> Unit, expand: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = androidx.compose.ui.platform.LocalView.current
    val state by details.state.collectAsState()
    val chat by details.chat.collectAsState()
    val upNext by feed.upNext.collectAsState()
    val prompt by SponsorBlockUi.label.collectAsState()
    var captionLanguage by remember { mutableStateOf<String?>(null) }
    val configuration = LocalConfiguration.current
    val sidewaysPhone = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
        configuration.smallestScreenWidthDp < 600
    val full = !docked && (WatchScreen.asked || (sidewaysPhone && !WatchScreen.holdUpright))
    val sideways by rememberUpdatedState(sidewaysPhone)
    fun enterFull() { WatchScreen.holdUpright = false; WatchScreen.asked = true }
    fun leaveFull() { WatchScreen.asked = false; if (sideways) WatchScreen.holdUpright = true }
    fun toggleFull() { if (full) leaveFull() else enterFull() }
    val short = video.isShorts && !video.isLive
    val scope = rememberCoroutineScope()
    val recovery = remember { HttpStreamRecovery("NuTube", tries = STREAM_REFRESH_TRIES) }
    // The links playing now: the video's own, or the newest ones that replaced them.
    var current by remember(video) { mutableStateOf(video) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var chatOn by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(true) }
    var showPanel by remember { mutableStateOf(false) }
    var panelStart by remember { mutableStateOf("") }
    var looping by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var remaining by remember { mutableLongStateOf(0L) }
    val autoplay = !short && !video.isLive && YouTubeSettings.autoplayNext(context)
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(videoDataSource(video.headers)))
            .setAudioAttributes(AudioAttributes.DEFAULT, true).build()
    }
    val sponsor = remember { if (video.isLive) null else SponsorBlockSession(context, video.videoId) }
    fun record() {
        if (!short && !video.isLive && player.duration > 0) YouTubeProgress.record(
            context, video.videoId, player.currentPosition, player.duration, video.title, state.info?.author, video.poster)
    }
    fun playNext(playable: YtPlayable) {
        waiting = false
        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) switch(playable)
    }
    fun advance(previous: Boolean) {
        if (waiting) return
        waiting = true
        val none = {
            waiting = false
            if (active && short) {
                val message = context.getString(if (previous) com.nuvio.mobilemedia.R.string.mcode_no_previous_short else com.nuvio.mobilemedia.R.string.mcode_couldn_t_load_another_short)
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        if (previous) feed.playPrevious(video.videoId, ::playNext, none, shortsOnly = short)
        else feed.playNext(video.videoId, ::playNext, none, shortsOnly = short)
    }
    fun toggleLoop() {
        looping = !looping
        player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (looping) remaining = 0L
    }
    DisposableEffect(player) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) { player.pause(); record() }
        }
        lifecycle.addObserver(observer)
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                captionLanguage = tracks.groups.firstNotNullOfOrNull { group ->
                    if (group.type != C.TRACK_TYPE_TEXT) null
                    else (0 until group.length).firstOrNull(group::isTrackSelected)?.let { group.getTrackFormat(it).language }
                }?.takeIf { YouTubeMpdServer.hasTranslatedTrack(video.videoId, it) }
            }
            override fun onPlayerError(e: PlaybackException) {
                val failed = {
                    refreshing = false
                    error = e.mediaHttpStatus()?.let { "HTTP $it" } ?: e.errorCodeName
                }
                refreshing = recovery.recoverVideo(
                    scope, e, player, current, feed, current = { active },
                    onPrepared = { current = it; refreshing = false }, failed = failed
                )
                if (!refreshing) failed()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    record()
                    if (autoplay && !looping) advance(false)
                }
            }
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (!video.isLive) YouTubeSettings.setPlaybackSpeed(context, playbackParameters.speed)
            }
        }
        val order = YouTubeSettings.codecMimeOrder(context)
        val report = VideoPlaybackReport(YouTubeSettings.codecPreference(context), order.firstOrNull().orEmpty(), view.display)
        player.addAnalyticsListener(report)
        player.setVideoFrameMetadataListener(report)
        val max = YouTubeSettings.effectivePreferredHeight(context)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredVideoMimeTypes(*order.toTypedArray())
            .apply { if (max > 0) setMaxVideoSize(Int.MAX_VALUE, max) }
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !YouTubeSettings.autoSubtitles(context)).build()
        player.volume = 10.0.pow(YouTubeSettings.volumeOffsetDb(context) / 20.0).coerceAtMost(1.0).toFloat()
        if (!video.isLive) player.setPlaybackSpeed(YouTubeSettings.playbackSpeed(context).coerceIn(.25f, 2f))
        player.addListener(listener)
        val item = MediaItem.Builder().setUri(video.url)
        if (video.isLive && video.url.contains("m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (short) player.repeatMode = Player.REPEAT_MODE_ONE
        if (video.isLive || short) player.setMediaItem(item.build())
        else player.setMediaItem(item.build(), YouTubeProgress.resumeMs(context, video.videoId))
        if (!short) player.prepare()
        player.play()
        details.load(video.videoId)
        onDispose {
            active = false
            recovery.cancel()
            feed.clearNext()
            record()
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.clearVideoFrameMetadataListener(report)
            player.removeAnalyticsListener(report)
            report.finish()
            details.stopChat()
            SponsorBlockUi.clear()
            player.release()
        }
    }
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            delay(400)
            if (player.isPlaying) {
                if (autoplay && player.repeatMode == Player.REPEAT_MODE_OFF) {
                    remaining = autoplayRemaining(player.duration, player.currentPosition)
                    if (remaining > 0L) feed.prepareNext(video.videoId)
                } else remaining = 0L
                sponsor?.onPosition(player.currentPosition) { player.seekTo(it) }
                if (++tick % 25 == 0) record()
            }
        }
    }
    @Composable fun BoxScope.playbackStatus() {
        if (refreshing || waiting) CircularProgressIndicator(Modifier.align(Alignment.Center))
        error?.let { message ->
            Button({ player.prepare(); player.play(); error = null }, Modifier.align(Alignment.Center)) {
                Text(stringResource(R.string.watch_retry, message))
            }
        }
    }
    if (short) {
        BackHandler { close() }
        // Shorts are upright: never keep a sideways full screen from the video before.
        LaunchedEffect(Unit) { WatchScreen.asked = false; WatchScreen.holdUpright = false }
        LaunchedEffect(video.videoId) { feed.prepareNext(video.videoId, shortsOnly = true) }
        ShortsScreen(video, player, details, feed, ::advance, save, download, close) {
            playbackStatus()
            prompt?.let { Button({ SponsorBlockUi.accept() }, Modifier.align(Alignment.CenterStart)) { Text(stringResource(R.string.touch_media_skip_segment, it)) } }
        }
        return
    }
    // Back: out of full screen first, then the video shrinks to the bar above the menu bar, like YouTube.
    BackHandler(enabled = !docked) { if (full) leaveFull() else dock() }

    // Where the player is, for the buttons and the seek bar.
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playingNow by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var captionsOn by remember { mutableStateOf(YouTubeSettings.autoSubtitles(context)) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.takeIf { it > 0 } ?: 0L
            playingNow = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            buffering = player.playbackState == Player.STATE_BUFFERING
            ended = player.playbackState == Player.STATE_ENDED
            delay(250)
        }
    }
    // The buttons fade after a few seconds of playing, like YouTube; a tap brings them back.
    LaunchedEffect(controls, playingNow, scrubMs, showPanel) {
        if (controls && playingNow && scrubMs == null && !showPanel) {
            delay(3500)
            controls = false
        }
    }
    fun setCaptions(on: Boolean) {
        captionsOn = on
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on).build()
    }
    fun toggleChat() {
        if (chatOn) details.stopChat() else details.startChat()
        chatOn = !chatOn
    }
    fun openPanel(start: String) { panelStart = start; showPanel = true }

    // Double-tap the left or right side of the video to go back or forward 10 seconds, like YouTube.
    var skipped by remember { mutableIntStateOf(0) }
    var skipTap by remember { mutableIntStateOf(0) }
    LaunchedEffect(skipTap) {
        if (skipTap == 0) return@LaunchedEffect
        delay(800)
        skipped = 0
    }
    fun skip(forward: Boolean) {
        if (!player.isCurrentMediaItemSeekable) return
        val step = if (forward) 10_000L else -10_000L
        val end = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + step).coerceIn(0L, end))
        val seconds = (step / 1000).toInt()
        skipped = if (skipped != 0 && (skipped > 0) == forward) skipped + seconds else seconds
        skipTap++
    }
    val info = state.info
    val chatAvailable = video.isLive && info?.liveChatKey != null
    val chapterMarks = remember(info?.chapters) { info?.chapters.orEmpty().map { it.second }.filter { it > 0L } }

    // The picture. Drawn in the page itself (not a separate layer), so nothing of the page can ever show over it.
    @Composable fun surface(mod: Modifier, withControls: Boolean) {
        Box(mod.background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    (android.view.LayoutInflater.from(ctx).inflate(R.layout.view_music_video_player, null) as PlayerView)
                        .apply { this.player = player }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.player = null },
            )
            if (!withControls) {
                Box(Modifier.fillMaxSize().clickable(onClick = expand))
            } else {
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(full) {
                            detectTapGestures(
                                onTap = { controls = !controls },
                                onDoubleTap = { o ->
                                    when {
                                        o.x < size.width * 0.4f -> skip(false)
                                        o.x > size.width * 0.6f -> skip(true)
                                        else -> controls = !controls
                                    }
                                },
                            )
                        }
                        .pointerInput(full) {
                            var dragged = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dragged = 0f },
                                onDragEnd = {
                                    when {
                                        dragged > 120f -> if (full) leaveFull() else dock()
                                        dragged < -120f && !full -> enterFull()
                                    }
                                },
                                onVerticalDrag = { change, dy -> dragged += dy; change.consume() },
                            )
                        }
                )
                if (!video.isLive) SeekThumbnail(video.videoId, scrubMs)
                if (skipped != 0) Text(if (skipped > 0) "+${skipped}s ▶▶" else "◀◀ ${skipped}s", color = Color.White,
                    modifier = Modifier.align(if (skipped > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(24.dp)
                        .background(Color.Black.copy(alpha = .55f), RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 8.dp))
                if (!waiting && !controls) NextVideoCard(upNext, remaining) { advance(false) }
                TranslatedLines(player, video.videoId, captionLanguage)
                if (full && chatOn) LiveChatOverlay(chat)
                if (controls) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f))) {
                    Row(
                        Modifier.align(Alignment.TopStart).fillMaxWidth()
                            .then(if (full) Modifier.statusBarsPadding().padding(horizontal = 12.dp) else Modifier)
                            .padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OverlayButton(Icons.Filled.KeyboardArrowDown,
                            stringResource(if (full) R.string.watch_exit_full_screen else R.string.touch_music_video_minimize)) {
                            if (full) leaveFull() else dock()
                        }
                        if (full) Text(info?.title ?: video.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                        else Spacer(Modifier.weight(1f))
                        if (full && chatAvailable) OverlayButton(Icons.Filled.Forum,
                            stringResource(if (chatOn) R.string.watch_chat_on else R.string.watch_chat_off), selected = chatOn) { toggleChat() }
                        OverlayButton(if (captionsOn) Icons.Filled.ClosedCaption else Icons.Outlined.ClosedCaption,
                            stringResource(R.string.watch_captions), selected = captionsOn) { setCaptions(!captionsOn) }
                        OverlayButton(Icons.Filled.Settings, stringResource(R.string.touch_media_more_and_quality)) { openPanel("") }
                    }
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(if (full) 56.dp else 28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OverlayButton(Icons.Filled.SkipPrevious, stringResource(R.string.touch_action_previous), size = 48.dp, round = true) { advance(true) }
                        val icon = when { ended -> Icons.Filled.Replay; playingNow -> Icons.Filled.Pause; else -> Icons.Filled.PlayArrow }
                        val label = when { ended -> R.string.watch_replay; playingNow -> R.string.media_pause; else -> R.string.media_play }
                        OverlayButton(icon, stringResource(label), size = 64.dp, iconSize = 38.dp, round = true) {
                            when {
                                ended -> { player.seekTo(0L); player.play() }
                                playingNow -> player.pause()
                                else -> player.play()
                            }
                            controls = true
                        }
                        OverlayButton(Icons.Filled.SkipNext, stringResource(R.string.touch_action_next), size = 48.dp, round = true) { advance(false) }
                    }
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .then(if (full) Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp) else Modifier)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (video.isLive) LiveBadge()
                            else Text("${seekTime(scrubMs ?: position)} / ${seekTime(duration)}", color = Color.White,
                                fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.weight(1f))
                            OverlayButton(if (full) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                stringResource(if (full) R.string.watch_exit_full_screen else R.string.watch_full_screen)) { toggleFull() }
                        }
                        if (!video.isLive) SeekBar(position, duration, chapterMarks,
                            onScrub = { scrubMs = it },
                            onSeek = { player.seekTo(it); scrubMs = null })
                    }
                } else {
                    if (buffering && !refreshing && !waiting) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                    if (!full && !video.isLive && duration > 0) Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth((position.toFloat() / duration).coerceIn(0f, 1f))
                            .height(2.dp).background(MaterialTheme.colorScheme.primary)
                    )
                }
                prompt?.let { Button({ SponsorBlockUi.accept() }, Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)) {
                    Text(stringResource(R.string.touch_media_skip_segment, it))
                } }
                playbackStatus()
            }
        }
    }
    @Composable fun panel() {
        YouTubePlayerPanel(video.videoId, details, player,
            commentsFirst = panelStart == "comments", playlistsFirst = panelStart == "playlists") { showPanel = false }
    }

    if (docked) {
        // Shrunk to a bar above the menu bar while you browse: tap to open again, ✕ to close.
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        ) {
            Column {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    surface(Modifier.width(104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), withControls = false)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp).clickable(onClick = expand)) {
                        Text(info?.title ?: video.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(info?.author ?: stringResource(R.string.watch_tap_to_open), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton({ if (playingNow) player.pause() else player.play() }) {
                        Icon(if (playingNow) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            stringResource(if (playingNow) R.string.media_pause else R.string.media_play))
                    }
                    IconButton(close) { Icon(Icons.Filled.Close, stringResource(R.string.watch_close_video)) }
                }
                if (!video.isLive && duration > 0) Box(
                    Modifier.fillMaxWidth((position.toFloat() / duration).coerceIn(0f, 1f)).height(2.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
        return
    }

    if (full) Dialog({ if (showPanel) showPanel = false else leaveFull() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        FullScreenWindow()
        surface(Modifier.fillMaxSize(), withControls = true)
        if (showPanel) panel()
    }

    LaunchedEffect(info?.videoId) {
        if (info == null) return@LaunchedEffect
        if (state.related.isEmpty() && !state.relatedLoading) details.loadRelated()
        if (state.comments.isEmpty() && (info.commentsKey != null || info.newestCommentsKey != null)) details.loadComments(false)
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.bleed(16.dp).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
            val box = Modifier.heightIn(max = configuration.screenHeightDp.dp * 0.45f).aspectRatio(16f / 9f)
            // In full screen the picture is in the full-screen window; only black stays here.
            if (full) Box(box) else surface(box, withControls = true)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(info?.title ?: video.title, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(info?.viewCount, info?.publishedDate).joinToString(" · ")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (video.isLive) LiveBadge()
                        if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    if (state.loading || waiting) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = info?.channelId != null) {
                            info?.channelId?.let { id -> dock(); feed.openChannel(id, info.author) }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AsyncImage(info?.authorImage, null, Modifier.size(38.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f)) {
                            Text(info?.author.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            info?.subscribers?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                        }
                    }
                    if (info != null) {
                        if (info.subscribed) FilledTonalButton(details::toggleSubscribe) { Text(stringResource(R.string.touch_youtube_ui_subscribed)) }
                        else Button(details::toggleSubscribe, colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface)) {
                            Text(stringResource(R.string.touch_youtube_ui_subscribe))
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.clickable(onClick = details::toggleLike).heightIn(min = 40.dp).padding(start = 14.dp, end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(if (info?.liked == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                    stringResource(R.string.touch_music_ui_like), Modifier.size(18.dp))
                                info?.likeCount?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                            }
                            Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
                            Box(Modifier.clickable(onClick = details::toggleDislike).heightIn(min = 40.dp).padding(start = 10.dp, end = 14.dp),
                                contentAlignment = Alignment.Center) {
                                Icon(if (info?.disliked == true) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                                    stringResource(R.string.touch_youtube_ui_dislike), Modifier.size(18.dp))
                            }
                        }
                    }
                    val title = info?.title ?: video.title
                    val author = info?.author.orEmpty()
                    val shareLabel = stringResource(R.string.touch_music_ui_share)
                    ActionPill(Icons.Outlined.Share, shareLabel) {
                        sharePlainText(context, shareLabel, "$title\nhttps://youtu.be/${video.videoId}")
                    }
                    if (!video.isLive) ActionPill(Icons.Outlined.FileDownload, stringResource(R.string.touch_media_download)) {
                        download(video.videoId, title, author)
                    }
                    ActionPill(Icons.Outlined.BookmarkBorder, stringResource(R.string.touch_media_save)) { save("saved", video.videoId, title, author) }
                    ActionPill(Icons.Outlined.WatchLater, stringResource(R.string.touch_media_watch_later)) { save("later", video.videoId, title, author) }
                    ActionPill(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.touch_youtube_ui_save_to_playlist)) { openPanel("playlists") }
                    ActionPill(Icons.Filled.Repeat, stringResource(R.string.touch_music_ui_repeat), selected = looping) { toggleLoop() }
                    if (chatAvailable) ActionPill(Icons.Outlined.Forum, stringResource(R.string.mopt_live_chat), selected = chatOn) { toggleChat() }
                    if (info?.channelId != null) ActionPill(Icons.Outlined.Block, stringResource(R.string.touch_youtube_ui_hide_this_channel)) { details.hideChannel() }
                }
            }
            if (info?.commentsKey != null || info?.newestCommentsKey != null) item {
                Surface(onClick = { openPanel("comments") }, shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.touch_detail_comments_title), style = MaterialTheme.typography.titleSmall)
                        val first = state.comments.firstOrNull()
                        if (first == null) Text(stringResource(R.string.watch_comments_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else Text(androidx.compose.ui.text.buildAnnotatedString {
                            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold))
                            append(first.author)
                            pop()
                            append("  ")
                            append(first.text)
                        }, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val chapters = info?.chapters.orEmpty()
            if (chapters.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.watch_chapters), style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        chapters.forEach { (label, ms) ->
                            Surface(onClick = { player.seekTo(ms); controls = true }, shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant) {
                                Column(Modifier.widthIn(max = 180.dp).padding(horizontal = 10.dp, vertical = 8.dp)) {
                                    Text(seekTime(ms), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            if (chatOn) item {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.mopt_live_chat), style = MaterialTheme.typography.titleSmall)
                        chat.takeLast(8).forEach { ChatMessage(it) }
                    }
                }
            }
            item { Text(stringResource(R.string.touch_music_ui_up_next), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            upNext?.let { next -> item(key = "next") { RelatedRow(next) { advance(false) } } }
            val related = state.related.filter { it.videoId != upNext?.videoId }
            items(related) { row -> RelatedRow(row) { feed.activate(row, state.related, ::playNext) } }
            if (state.relatedLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
    }
    if (!full && showPanel) Dialog({ showPanel = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) { panel() }
}

private val LiveRed = Color(0xFFE5484D)

@Composable
private fun LiveBadge() {
    Text(stringResource(R.string.watch_live), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(LiveRed, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
private fun OverlayButton(icon: ImageVector, label: String, size: Dp = 44.dp, iconSize: Dp = 24.dp,
                          round: Boolean = false, selected: Boolean = false, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(size).then(if (round) Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .35f)) else Modifier)) {
        Icon(icon, label, Modifier.size(iconSize), tint = if (selected) MaterialTheme.colorScheme.primary else Color.White)
    }
}

@Composable
private fun ActionPill(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** The seek bar: tap to jump, drag to look (the preview picture shows above), chapter gaps marked. */
@Composable
private fun SeekBar(position: Long, duration: Long, marks: List<Long>, onScrub: (Long?) -> Unit, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val accent = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(28.dp)
            .pointerInput(duration) {
                detectTapGestures { o ->
                    if (duration > 0) onSeek(((o.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                }
            }
            .pointerInput(duration) {
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        val at = (o.x / size.width).coerceIn(0f, 1f)
                        dragging = at
                        onScrub((at * duration).toLong())
                    },
                    onDragEnd = {
                        val at = dragging
                        dragging = null
                        if (at != null && duration > 0) onSeek((at * duration).toLong()) else onScrub(null)
                    },
                    onDragCancel = { dragging = null; onScrub(null) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val at = (change.position.x / size.width).coerceIn(0f, 1f)
                        dragging = at
                        onScrub((at * duration).toLong())
                    },
                )
            }
    ) {
        val width = maxWidth
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = .3f)))
        Box(Modifier.align(Alignment.CenterStart).width(width * fraction).height(3.dp).background(accent))
        if (duration > 0) marks.forEach { mark ->
            Box(Modifier.align(Alignment.CenterStart).offset(x = width * (mark.toFloat() / duration).coerceIn(0f, 1f))
                .width(2.dp).height(3.dp).background(Color.Black))
        }
        val knob = if (dragging != null) 16.dp else 12.dp
        Box(Modifier.align(Alignment.CenterStart).offset(x = width * fraction - knob / 2).size(knob).clip(CircleShape).background(accent))
    }
}

@Composable
private fun RelatedRow(item: YtItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box {
            AsyncImage(item.thumbnail, null, Modifier.width(160.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
            item.badge?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                        .background(if (item.isLive) LiveRed else Color.Black.copy(alpha = .8f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.author?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            item.meta?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
    }
}

// Full screen fills the whole phone: hides the status and navigation bars (and no dimming behind), then puts them
// back when you leave full screen. Turning the phone sideways is handled by WatchOrientation.
@Composable
private fun FullScreenWindow() {
    val view = androidx.compose.ui.platform.LocalView.current
    val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    DisposableEffect(window) {
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        window?.setDimAmount(0f)
        window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        if (window != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
}

// Adapted from Nuvio One / Nuvio + IPTV TV VideoControls. See MEDIA_CREDITS.md.
@Composable
internal fun BoxScope.TranslatedLines(player: Player, id: String, language: String?) {
    if (language == null) return
    var line by remember(id, language) { mutableStateOf<String?>(null) }
    LaunchedEffect(player, id, language) {
        val translated = YouTubeTranslatedCaptions(id, language)
        while (isActive) {
            line = if (player.currentCues.cues.isEmpty()) {
                try { translated.lineAt(player.currentPosition) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
            } else null
            delay(180)
        }
    }
    line?.let { Text(it, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 62.dp)
            .background(Color.Black.copy(alpha = .8f)).padding(6.dp)) }
}

@Composable
private fun ChatMessage(line: YtChatLine) {
    val ctx = LocalContext.current
    val font = when (YouTubeSettings.chatSize(ctx)) { "small" -> 12.sp; "large" -> 18.sp; else -> 15.sp }
    Text(androidx.compose.ui.text.buildAnnotatedString {
        append(androidx.compose.ui.text.AnnotatedString(line.author + "  ",
            androidx.compose.ui.text.SpanStyle(color = Color(YouTubeSettings.chatNameColor(ctx)))))
        append(line.message)
    }, color = Color(YouTubeSettings.chatTextColor(ctx)), fontSize = font, maxLines = 4)
}

@Composable
private fun BoxScope.LiveChatOverlay(chat: List<YtChatLine>) {
    val ctx = LocalContext.current
    val position = when (YouTubeSettings.chatPosition(ctx)) {
        "top_start" -> Alignment.TopStart
        "top_end" -> Alignment.TopEnd
        "bottom_start" -> Alignment.BottomStart
        "bottom_end" -> Alignment.BottomEnd
        "center_start" -> Alignment.CenterStart
        else -> Alignment.CenterEnd
    }
    Column(Modifier.align(position).fillMaxWidth(.36f).fillMaxHeight(.5f)
        .background(Color.Black.copy(alpha = YouTubeSettings.chatBackgroundOpacity(ctx).coerceIn(0,100) / 100f))
        .padding(6.dp), verticalArrangement = Arrangement.Bottom) {
        chat.takeLast(5).forEach { ChatMessage(it) }
    }
}
