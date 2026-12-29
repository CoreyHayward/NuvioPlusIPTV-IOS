/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.delay

/**
 * One player for a whole run of Shorts, plus Media3's preload manager, which loads the start of the Shorts that come
 * next (and of the one before) while the current one plays, so a swipe switches at once. Each Short gets its own
 * source (its own stream headers).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class ShortsSession(context: Context) {
    private class Entry(val item: MediaItem, val rank: Int, val lookedUpAt: Long)

    private val app = context.applicationContext
    /** How many of the Shorts that come next are loaded. Phones with little memory only load one. */
    private val aheadCount = (app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
        .let { if (it.isLowRamDevice || it.memoryClass <= 192) 1 else 2 }
    private val entries = LinkedHashMap<String, Entry>()
    private var nextRank = 0
    private var currentId: String? = null
    private var previousId: String? = null
    private var aheadIds: List<String> = emptyList()
    /** The current Short has enough loaded to play. Until then nothing else is started, so it gets the whole connection. */
    private var currentReady = false
    /**
     * Ranks the manager may keep loaded: the current Short, the ones after it and the one before. The current one has to
     * be in here: the manager empties a source it gets no answer for, which threw away what was loaded ahead just as the
     * player was about to use it. Read on the preload thread.
     */
    @Volatile private var wanted: Set<Int> = emptySet()

    private val manager: DefaultPreloadManager
    val player: ExoPlayer
    private val boost: android.media.audiofx.LoudnessEnhancer?
    /** The first Short waits for the screen: ShortsScreen prepares it once the picture has somewhere to go. */
    private var prepared = false

    init {
        val maxHeight = YouTubeSettings.effectivePreferredHeight(app)
        val mimes = YouTubeSettings.codecMimeOrder(app)
        val builder = DefaultPreloadManager.Builder(
            app,
            object : TargetPreloadStatusControl<Int, DefaultPreloadManager.PreloadStatus> {
                override fun getTargetPreloadStatus(rankingData: Int): DefaultPreloadManager.PreloadStatus? =
                    if (rankingData in wanted) DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(PRELOAD_MS) else null
            }
        )
            .setMediaSourceFactory(DefaultMediaSourceFactory(videoDataSource(emptyMap())))
            // Starts sooner than the default (1 s), and holds less: a Short is brief, and what comes next is loaded too.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(BUFFER_MS, BUFFER_MS, START_MS, RESTART_MS)
                    .build()
            )
            // The preloads and the player pick the same tracks, so what's loaded ahead is what plays.
            .setTrackSelectorFactory { ctx ->
                DefaultTrackSelector(ctx).also { selector ->
                    selector.setParameters(
                        selector.buildUponParameters()
                            .setPreferredVideoMimeTypes(*mimes.toTypedArray())
                            .limitQuality(maxHeight, upright = true)
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !YouTubeSettings.autoSubtitles(app))
                            .build()
                    )
                }
            }
        player = builder.buildExoPlayer(ExoPlayer.Builder(app).setAudioAttributes(AudioAttributes.DEFAULT, true))
        manager = builder.build()
        boost = applyNuTubeVolume(app, player, YouTubeSettings.volumeOffsetDb(app))
        player.setPlaybackSpeed(YouTubeSettings.playbackSpeed(app).coerceIn(.25f, 2f))
        // A Short plays round and round until you move on, like on YouTube.
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_READY || currentReady) return
                currentReady = true
                manager.invalidate()
            }
        })
    }

    private fun entryFor(video: YtPlayable): Entry {
        entries[video.videoId]?.let { old ->
            if (old.lookedUpAt == video.lookedUpAt) return old
            // Newer links for the same Short.
            manager.remove(old.item)
            entries.remove(video.videoId)
        }
        val item = MediaItem.Builder().setUri(video.url).setMediaId(video.videoId).build()
        val source = DefaultMediaSourceFactory(videoDataSource(video.headers)).createMediaSource(item)
        val entry = Entry(item, RANK_STEP * nextRank++, video.lookedUpAt)
        manager.add(source, entry.rank)
        entries[video.videoId] = entry
        return entry
    }

    /** Only the previous, current and next Shorts stay loaded. */
    private fun refresh() {
        val keep = aheadIds.toSet() + setOfNotNull(previousId, currentId)
        entries.keys.filter { it !in keep }.forEach { id -> entries.remove(id)?.let { manager.remove(it.item) } }
        wanted = entries.values.mapTo(HashSet()) { it.rank }
        if (currentReady) manager.invalidate()
    }

    /** Plays [video], from the preloaded source when there is one. */
    fun start(video: YtPlayable) {
        if (currentId != video.videoId) {
            previousId = currentId
            currentId = video.videoId
            aheadIds = aheadIds - video.videoId
        }
        currentReady = false
        val entry = entryFor(video)
        // One past its rank, so the Short after it is loaded before the one before it.
        manager.setCurrentPlayingIndex(entry.rank + 1)
        refresh()
        val source = manager.getMediaSource(entry.item)
            ?: DefaultMediaSourceFactory(videoDataSource(video.headers)).createMediaSource(entry.item)
        player.setMediaSource(source)
        if (prepared) player.prepare()
        prepared = true
        player.playWhenReady = true
    }

    /** The Shorts after the current one are known, nearest first: load the start of them. */
    fun preloadAhead(after: String, next: List<YtPlayable>) {
        if (after != currentId) return
        val load = next.filter { it.isShorts && !it.isLive && it.videoId != currentId }.take(aheadCount)
        load.forEach(::entryFor)
        aheadIds = load.map { it.videoId }
        refresh()
    }

    fun release() {
        boost?.release()
        player.release()
        manager.release()
    }

    private companion object {
        /** How much of a Short is loaded ahead. */
        const val PRELOAD_MS = 4_000L
        const val BUFFER_MS = 30_000
        const val START_MS = 500
        const val RESTART_MS = 1_500
        /** Room between ranks, see [start]. */
        const val RANK_STEP = 4
    }
}

/** A run of Shorts: the player stays while swiping changes the Short, so the next one is already loaded. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ShortsWatch(
    video: YtPlayable, feed: YouTubeViewModel, details: YouTubePlayerViewModel,
    switch: (YtPlayable) -> Unit, download: Download, save: SaveClip, close: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val prompt by SponsorBlockUi.label.collectAsState()
    val session = remember { ShortsSession(context) }
    val player = session.player
    var active by remember { mutableStateOf(true) }
    // This Short's own state, fresh for each one.
    val item = video.videoId to video.lookedUpAt
    val recovery = remember(item) { HttpStreamRecovery("NuTube", tries = STREAM_REFRESH_TRIES) }
    val sponsor = remember(item) { SponsorBlockSession(context, video.videoId) }
    // The links playing now: the video's own, or the newest ones that replaced them.
    var playing by remember(item) { mutableStateOf(video) }
    var refreshing by remember(item) { mutableStateOf(false) }
    var error by remember(item) { mutableStateOf<String?>(null) }
    var waiting by remember(item) { mutableStateOf(false) }

    fun playNext(playable: YtPlayable) {
        waiting = false
        if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) switch(playable)
    }
    fun advance(previous: Boolean) {
        if (waiting) return
        waiting = true
        val none = {
            waiting = false
            if (active) {
                val message = context.getString(if (previous) R.string.mcode_no_previous_short else R.string.mcode_couldn_t_load_another_short)
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        if (previous) feed.playPrevious(video.videoId, ::playNext, none, shortsOnly = true)
        else feed.playNext(video.videoId, ::playNext, none, shortsOnly = true)
    }

    // The whole run: paused when the app goes to the background, released when Shorts close.
    DisposableEffect(session) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) player.pause() }
        lifecycle.addObserver(observer)
        onDispose {
            active = false
            lifecycle.removeObserver(observer)
            feed.clearNext()
            session.release()
        }
    }
    DisposableEffect(item) {
        var here = true
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                val failed = {
                    refreshing = false
                    error = e.mediaHttpStatus()?.let { "HTTP $it" } ?: e.errorCodeName
                }
                refreshing = recovery.recoverVideo(
                    scope, e, player, playing, feed, current = { here },
                    onPrepared = { playing = it; refreshing = false }, failed = failed
                )
                if (!refreshing) failed()
            }
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) sponsor.startOver()
            }
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                YouTubeSettings.setPlaybackSpeed(context, playbackParameters.speed)
            }
        }
        val report = VideoPlaybackReport(YouTubeSettings.codecPreference(context),
            YouTubeSettings.codecMimeOrder(context).firstOrNull().orEmpty(), view.display)
        player.addAnalyticsListener(report)
        player.setVideoFrameMetadataListener(report)
        player.addListener(listener)
        session.start(video)
        details.load(video.videoId)
        // Look up the next Shorts now; as they're found, the session starts loading them.
        feed.prepareNext(video.videoId, shortsOnly = true)
        onDispose {
            here = false
            recovery.cancel()
            player.removeListener(listener)
            player.clearVideoFrameMetadataListener(report)
            player.removeAnalyticsListener(report)
            report.finish()
            SponsorBlockUi.clear()
        }
    }
    val shortsAhead by feed.shortsAhead.collectAsState()
    LaunchedEffect(shortsAhead, item) {
        val (after, next) = shortsAhead ?: return@LaunchedEffect
        session.preloadAhead(after, next)
    }
    LaunchedEffect(item) {
        while (true) {
            delay(400)
            if (player.isPlaying) sponsor.onPosition(player.currentPosition) { player.seekTo(it) }
        }
    }
    // Shorts are upright: never keep a sideways full screen from the video before.
    LaunchedEffect(Unit) { WatchScreen.asked = false; WatchScreen.holdUpright = false }
    BackHandler { close() }
    ShortsScreen(video, player, details, feed, ::advance, save, download, close) {
        if (refreshing || waiting) CircularProgressIndicator(Modifier.align(Alignment.Center))
        error?.let { message ->
            Button({ player.prepare(); player.play(); error = null }, Modifier.align(Alignment.Center)) {
                Text(stringResource(R.string.watch_retry, message))
            }
        }
        prompt?.let { Button({ SponsorBlockUi.accept() }, Modifier.align(Alignment.CenterStart)) { Text(stringResource(R.string.touch_media_skip_segment, it)) } }
    }
}
