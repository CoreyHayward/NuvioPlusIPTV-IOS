/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlin.math.pow

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun Watch(video: YtPlayable, feed: YouTubeViewModel, details: YouTubePlayerViewModel,
                   switch: (YtPlayable) -> Unit, download: Download, save: SaveClip, close: () -> Unit) {
    val screen = rememberWatchScreen()
    key(video) { WatchItem(video, feed, details, switch, download, save, close, screen) }
}

/**
 * Full screen for NuTube videos, kept outside each video so the next video stays full screen.
 * On a phone, turning it sideways also shows the video full screen, like YouTube.
 */
internal class WatchScreen {
    /** Full screen picked with the button: the phone is turned sideways for it. */
    var asked by mutableStateOf(false)
    /** Left full screen while sideways: the screen stays upright until the phone itself is turned upright. */
    var holdUpright by mutableStateOf(false)
}

@Composable
private fun rememberWatchScreen(): WatchScreen {
    val screen = remember { WatchScreen() }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val original = remember(activity) { activity?.requestedOrientation }
    val lock = when {
        screen.asked -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        screen.holdUpright -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else -> original
    }
    LaunchedEffect(activity, lock) {
        if (activity != null && lock != null && activity.requestedOrientation != lock) activity.requestedOrientation = lock
    }
    DisposableEffect(activity) {
        onDispose { if (activity != null && original != null) activity.requestedOrientation = original }
    }
    // Once the phone is held upright again, let it turn freely (sideways = full screen again).
    if (screen.holdUpright) DisposableEffect(Unit) {
        val listener = object : android.view.OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != android.view.OrientationEventListener.ORIENTATION_UNKNOWN && (degrees < 25 || degrees > 335)) screen.holdUpright = false
            }
        }
        if (listener.canDetectOrientation()) listener.enable() else screen.holdUpright = false
        onDispose { listener.disable() }
    }
    return screen
}

private fun Context.findActivity(): android.app.Activity? {
    var base: Context? = this
    while (base is android.content.ContextWrapper) {
        if (base is android.app.Activity) return base
        base = base.baseContext
    }
    return null
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun WatchItem(video: YtPlayable, feed: YouTubeViewModel, details: YouTubePlayerViewModel,
                      switch: (YtPlayable) -> Unit, download: Download, save: SaveClip, close: () -> Unit,
                      screen: WatchScreen) {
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
    val full = screen.asked || (sidewaysPhone && !screen.holdUpright)
    val sideways by rememberUpdatedState(sidewaysPhone)
    fun enterFull() { screen.holdUpright = false; screen.asked = true }
    fun leaveFull() { screen.asked = false; if (sideways) screen.holdUpright = true }
    fun toggleFull() { if (screen.asked || (sideways && !screen.holdUpright)) leaveFull() else enterFull() }
    val short = video.isShorts && !video.isLive
    val scope = rememberCoroutineScope()
    val recovery = remember { HttpStreamRecovery("NuTube") }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf("Details") }
    var waiting by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(true) }
    var showPanel by remember { mutableStateOf(false) }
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
                val message = if (previous) "No previous Short" else "Couldn’t load another Short"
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
                    scope, e, player, video, feed, current = { active },
                    onPrepared = { refreshing = false }, failed = failed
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
    BackHandler { close() }
    @Composable fun BoxScope.playbackStatus() {
        if (refreshing || waiting) CircularProgressIndicator(Modifier.align(Alignment.Center))
        error?.let { message ->
            Button({ player.prepare(); player.play(); error = null }, Modifier.align(Alignment.Center)) {
                Text("$message · Retry")
            }
        }
    }
    if (short) {
        // Shorts are upright: never keep a sideways full screen from the video before.
        LaunchedEffect(Unit) { screen.asked = false; screen.holdUpright = false }
        LaunchedEffect(video.videoId) { feed.prepareNext(video.videoId, shortsOnly = true) }
        ShortsScreen(video, player, details, feed, ::advance, save, download, close) {
            playbackStatus()
            prompt?.let { Button({ SponsorBlockUi.accept() }, Modifier.align(Alignment.CenterStart)) { Text(androidx.compose.ui.res.stringResource(R.string.touch_media_skip_segment, it)) } }
        }
        return
    }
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
    @Composable fun surface(mod: Modifier) {
        val scrub = remember { SeekScrub() }
        Box(mod) {
            AndroidView(factory = { PlayerView(it).apply {
                if (!video.isLive) scrub.attach(this)
                setShowSubtitleButton(true)
                setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
                    controls = it == android.view.View.VISIBLE
                })
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                setFullscreenButtonClickListener { toggleFull() }
                val surfaceView = this
                val taps = android.view.GestureDetector(it, object : android.view.GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: android.view.MotionEvent) = true
                    override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean { surfaceView.performClick(); return true }
                    override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                        when {
                            e.x < surfaceView.width * 0.4f -> skip(false)
                            e.x > surfaceView.width * 0.6f -> skip(true)
                            else -> surfaceView.performClick()
                        }
                        return true
                    }
                })
                setOnTouchListener { _, event -> taps.onTouchEvent(event) }
                this.player = player
            } }, modifier = Modifier.fillMaxSize(), update = { it.setFullscreenButtonState(full) },
                onRelease = { scrub.detach(); it.player = null })
            if (!video.isLive) SeekThumbnail(video.videoId, scrub.positionMs)
            if (skipped != 0) Text(if (skipped > 0) "+${skipped}s ▶▶" else "◀◀ ${skipped}s", color = Color.White,
                modifier = Modifier.align(if (skipped > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(24.dp)
                    .background(Color.Black.copy(alpha = .55f), androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 8.dp))
            if (!waiting && !controls) NextVideoCard(upNext, remaining) { advance(false) }
            if (controls && full) {
                Row(
                    Modifier.align(Alignment.TopStart).statusBarsPadding()
                        .horizontalScroll(rememberScrollState()).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Choice("NuTube") { showPanel = true }
                    Choice("Previous") { advance(true) }
                    Choice("Next") { advance(false) }
                    Choice("Repeat", looping) { toggleLoop() }
                    if (state.info?.liveChatKey != null) Choice("Live chat", page == "Live chat") {
                        if (page == "Live chat") {
                            details.stopChat()
                            page = "Details"
                        } else {
                            details.startChat()
                            page = "Live chat"
                        }
                    }
                }
            }
            TranslatedLines(player, video.videoId, captionLanguage)
            if (full && page == "Live chat") LiveChatOverlay(chat)
            prompt?.let { Button({ SponsorBlockUi.accept() }, Modifier.align(Alignment.CenterEnd)) { Text(androidx.compose.ui.res.stringResource(R.string.touch_media_skip_segment, it)) } }
            playbackStatus()
        }
    }
    if (full) Dialog({ if (showPanel) showPanel = false else leaveFull() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        FullScreenWindow()
        surface(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black))
        if (showPanel) YouTubePlayerPanel(video.videoId, details, player) { showPanel = false }
    } else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // Fits inside the space instead of spilling over the buttons when the screen is wide and short.
        surface(Modifier.heightIn(
            max = (LocalConfiguration.current.screenHeightDp.dp * 0.32f).coerceAtMost(245.dp)
        ).aspectRatio(16f / 9))
    }
    Strip {
        Choice("Close video") { close() }
        Choice("Full screen") { enterFull() }
        Choice("More & quality") { showPanel = true }
        Choice("Previous") { advance(true) }
        Choice("Next") { advance(false) }
        Choice("Repeat", looping) { toggleLoop() }
    }
    val info = state.info
    Strip {
        for (label in listOf("Details", "Related", "Comments", "Chapters", "Playlists", "Live chat")) {
            if (label == "Live chat" && info?.liveChatKey == null) continue
            Choice(label, page == label) {
                if (page == "Live chat") details.stopChat()
                page = label
                when (label) {
                    "Related" -> details.loadRelated()
                    "Comments" -> details.loadComments()
                    "Playlists" -> details.loadPlaylists()
                    "Live chat" -> details.startChat()
                }
            }
        }
    }
    LazyColumn {
        item {
            state.message?.let { Text(it) }
            if (state.loading || state.commentsLoading || state.relatedLoading || waiting) LinearProgressIndicator()
        }
        when (page) {
            "Details" -> item {
                Text(video.title, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(info?.author, info?.subscribers, info?.viewCount, info?.publishedDate).joinToString(" · "))
                ClipActions(video.videoId, video.title, info?.author.orEmpty(), video.isLive, save, download)
                Strip {
                    if (state.signedIn && info != null) {
                        Choice("Like ${info.likeCount.orEmpty()}", info.liked) { details.toggleLike() }
                        Choice("Dislike", info.disliked) { details.toggleDislike() }
                        Choice(if (info.subscribed) "Unsubscribe" else "Subscribe") { details.toggleSubscribe() }
                    }
                    info?.channelId?.let { id ->
                        Choice("View channel") { close(); feed.openChannel(id, info.author) }
                        Choice("Hide channel") { details.hideChannel() }
                    }
                }
                upNext?.let { Entry("Next · ${it.title}", it.author, it.thumbnail) { advance(false) } }
            }
            "Comments" -> {
                item { Strip {
                    Choice("Top") { details.clearReplies(); details.loadComments(false) }
                    Choice("Newest") { details.clearReplies(); details.loadComments(true) }
                    if (state.replies.isNotEmpty()) Choice("Back to comments") { details.clearReplies() }
                } }
                items(state.replies.ifEmpty { state.comments }) { comment ->
                    Text(comment.author, style = MaterialTheme.typography.titleSmall)
                    Text(comment.text)
                    Strip {
                        if (state.signedIn) Choice("Like ${comment.likes.orEmpty()}", comment.liked) { details.toggleCommentLike(comment) }
                        comment.replyKey?.let { key -> Choice("Replies") { details.loadReplies(key) } }
                    }
                }
                item {
                    if (state.replies.isNotEmpty() && state.canLoadMoreReplies) Choice("More replies") { details.loadMoreReplies() }
                    else if (state.canLoadMoreComments) Choice("More comments") { details.loadMoreComments() }
                }
            }
            "Playlists" -> items(state.playlists.orEmpty()) { row -> Choice(row.title, row.contains) { details.togglePlaylist(row) } }
            "Chapters" -> items(info?.chapters.orEmpty()) { (label, ms) -> Entry(label) { player.seekTo(ms) } }
            "Related" -> items(state.related) { row ->
                Entry(row.title, row.author, row.thumbnail) { feed.activate(row, state.related, ::playNext) }
            }
            "Live chat" -> items(chat.asReversed()) { line -> ChatMessage(line) }
        }
    }
    if (!full && showPanel) Dialog({ showPanel = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        YouTubePlayerPanel(video.videoId, details, player) { showPanel = false }
    }
}

// Full screen fills the whole phone: hides the status and navigation bars, then puts them back when you
// leave full screen. Turning the phone sideways is handled by rememberWatchScreen.
@Composable
private fun FullScreenWindow() {
    val view = androidx.compose.ui.platform.LocalView.current
    val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    DisposableEffect(window) {
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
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
