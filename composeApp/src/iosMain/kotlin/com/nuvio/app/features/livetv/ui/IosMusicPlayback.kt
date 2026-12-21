package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerNowPlayingInfo
import com.nuvio.app.features.player.PlayerResizeMode
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.trailer.TrailerPlaybackState
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The iOS engine belongs to the app host so Music keeps playing across page navigation. */
internal object IosMusicPlayback {
    val state = TrailerPlaybackState()
    var source by mutableStateOf<TrailerPlaybackSource?>(null)
        private set
    var queue by mutableStateOf<List<IosMusicTrack>>(emptyList())
        private set
    var index by mutableStateOf(-1)
        private set
    var profile by mutableStateOf<Int?>(null)
        private set
    var shuffle by mutableStateOf(false)
    var repeatMode by mutableIntStateOf(0) // 0 off, 1 all, 2 one
    private var sleepTimerEndMark: TimeMark? = null
    var sleepTimerRemainingMs by mutableStateOf<Long?>(null)
        private set
    val current get() = if (source == null) null else queue.getOrNull(index)

    fun restoreQueue(profileId: Int, tracks: List<IosMusicTrack>) {
        if (profile != null || tracks.isEmpty()) return
        profile = profileId
        queue = tracks
        index = -1
    }

    suspend fun play(profileId: Int, tracks: List<IosMusicTrack>, start: Int, sources: IosMusicSources) {
        if (start !in tracks.indices) return
        val wasReady = state.playWhenReady
        val track = tracks[start]
        val uri = try {
            when {
                track.uri.startsWith("navidrome:") -> sources.streamUrl(track)
                track.uri.startsWith("webdav:") -> track.uri.removePrefix("webdav:")
                track.uri.startsWith("youtube:") -> {
                    val videoId = track.uri.removePrefix("youtube:")
                    DownloadsRepository.findPlayableMusicDownloadByVideoId(videoId)
                        ?.let(DownloadsRepository::playableLocalFileUri)
                        ?: requireNotNull(
                            TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(
                                "https://www.youtube.com/watch?v=$videoId",
                            ),
                        ) { "YouTube Music could not resolve a playable audio stream on this build." }
                }
                else -> track.uri
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state.controller?.pause()
            state.error = failure.message ?: "This track could not be played."
            state.snapshot = state.snapshot.copy(isPlaying = false, isLoading = false, isEnded = false)
            return
        }
        val headers = if (track.uri.startsWith("webdav:")) sources.webDavHeaders(uri) else emptyMap()
        state.controller?.pause()
        profile = profileId
        queue = tracks
        index = start
        IosMediaStorage.writeMusicShelf(profileId, "queue", tracks)
        state.changePresentation()
        if (!wasReady) state.togglePlayback()
        state.error = null
        source = TrailerPlaybackSource(videoUrl = uri, headers = headers)
        IosMediaStorage.addMusicHistory(profileId, track)
    }

    fun pause() {
        if (state.snapshot.isEnded) return
        if (state.playWhenReady) state.togglePlayback()
        state.controller?.pause()
    }

    fun toggle() = state.togglePlayback()

    fun setSleepTimer(minutes: Int?) {
        if (minutes == null) {
            sleepTimerEndMark = null
            sleepTimerRemainingMs = null
        } else {
            require(minutes in 1..180)
            val durationMs = minutes * 60_000L
            sleepTimerEndMark = TimeSource.Monotonic.markNow() + durationMs.milliseconds
            sleepTimerRemainingMs = durationMs
        }
    }

    fun updateSleepTimer() {
        val deadline = sleepTimerEndMark ?: return
        val remaining = (-deadline.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0L)
        sleepTimerRemainingMs = remaining
        if (remaining == 0L) {
            sleepTimerEndMark = null
            sleepTimerRemainingMs = null
            pause()
        }
    }

    suspend fun enqueue(profileId: Int, track: IosMusicTrack, sources: IosMusicSources) {
        if (queue.isEmpty() || profile != profileId) {
            play(profileId, listOf(track), 0, sources)
        } else {
            queue = queue + track
            IosMediaStorage.writeMusicShelf(profileId, "queue", queue)
        }
    }

    suspend fun next(sources: IosMusicSources, automatic: Boolean = false) {
        val owner = profile ?: return
        if (repeatMode == 2 && automatic) {
            play(owner, queue, index, sources)
        } else if (shuffle && queue.size > 1) {
            val choices = queue.indices.filter { it != index }
            play(owner, queue, choices[Random.nextInt(choices.size)], sources)
        } else if (index + 1 in queue.indices) {
            play(owner, queue, index + 1, sources)
        } else if (repeatMode == 1 && queue.isNotEmpty()) {
            play(owner, queue, 0, sources)
        }
    }

    suspend fun previous(sources: IosMusicSources) {
        if (state.snapshot.positionMs > 3_000L) {
            state.seekTo(0L)
        } else if (index > 0) {
            play(profile ?: return, queue, index - 1, sources)
        }
    }

    fun removeQueued(position: Int) {
        if (position <= index || position !in queue.indices) return
        queue = queue.toMutableList().also { it.removeAt(position) }
        profile?.let { IosMediaStorage.writeMusicShelf(it, "queue", queue) }
    }

    fun moveQueued(from: Int, to: Int) {
        if (from <= index || to <= index || from !in queue.indices || to !in queue.indices) return
        queue = queue.toMutableList().also { rows ->
            val item = rows.removeAt(from)
            rows.add(to, item)
        }
        profile?.let { IosMediaStorage.writeMusicShelf(it, "queue", queue) }
    }

    fun seekTo(positionMs: Long) = state.seekTo(positionMs)

    fun updatePlaybackSpeed(profileId: Int, speed: Float) {
        val supported = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val selected = supported.minByOrNull { kotlin.math.abs(it - speed) } ?: 1f
        IosMediaStorage.writeFloatPreference(profileId, "music", "playback_speed", selected)
        if (profile == profileId) state.controller?.setPlaybackSpeed(selected)
    }

    fun stop(preserveSavedQueue: Boolean = true) {
        setSleepTimer(null)
        if (!preserveSavedQueue) profile?.let { IosMediaStorage.writeMusicShelf(it, "queue", emptyList()) }
        state.controller?.pause()
        state.controller?.clearNowPlayingInfo()
        state.controller = null
        source = null
        queue = emptyList()
        index = -1
        profile = null
        state.error = null
        state.snapshot = state.snapshot.copy(isPlaying = false, isLoading = false)
    }
}

@Composable
internal fun IosMusicPlaybackHost() {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val state = IosMusicPlayback.state
    if (IosMusicPlayback.profile != null && IosMusicPlayback.profile != profile) {
        IosMusicPlayback.stop(preserveSavedQueue = true)
        return
    }
    if (!settings.musicEnabled) {
        IosMusicPlayback.stop()
        return
    }
    val source = IosMusicPlayback.source ?: return
    val sources = remember(profile) { IosMusicSources(profile) }
    val track = IosMusicPlayback.current
    LaunchedEffect(track?.id) {
        val currentTrack = track ?: return@LaunchedEffect
        if (!currentTrack.uri.startsWith("navidrome:")) return@LaunchedEffect
        var listenedMs = 0L
        var announced = false
        var submitted = false
        while (IosMusicPlayback.current?.id == currentTrack.id) {
            if (state.snapshot.isPlaying) {
                if (!announced) {
                    announced = true
                    runCatching { sources.scrobble(currentTrack, submission = false) }
                }
                kotlinx.coroutines.delay(1_000)
                listenedMs += 1_000L
                val durationMs = parseMusicDurationMs(currentTrack.duration)
                if (!submitted && durationMs >= 30_000L && listenedMs >= minOf(durationMs / 2, 240_000L)) {
                    submitted = true
                    runCatching { sources.scrobble(currentTrack, submission = true) }
                }
            } else {
                kotlinx.coroutines.delay(500)
            }
        }
    }
    LaunchedEffect(state.snapshot.isEnded, state.presentationId) {
        if (state.snapshot.isEnded && IosMediaStorage.readBoolPreference(profile, "music", "autoplay_next", true)) {
            try {
                IosMusicPlayback.next(sources, automatic = true)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.error = failure.message ?: "The next track could not be played."
            }
        }
    }
    LaunchedEffect(profile) {
        while (true) {
            kotlinx.coroutines.delay(1_000L)
            IosMusicPlayback.updateSleepTimer()
        }
    }
    DisposableEffect(settings.musicBackgroundPlay) {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = null,
        ) { if (!settings.musicBackgroundPlay) IosMusicPlayback.pause() }
        onDispose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    }
    key(state.presentationId) {
        PlatformPlayerSurface(
            sourceUrl = source.videoUrl,
            sourceHeaders = source.headers,
            modifier = Modifier.size(1.dp).alpha(0.01f),
            playWhenReady = state.playWhenReady,
            resizeMode = PlayerResizeMode.Fit,
            useNativeController = false,
            onControllerReady = { controller ->
                state.controller = controller
                controller.setPlaybackSpeed(IosMediaStorage.readFloatPreference(profile, "music", "playback_speed", 1f).coerceIn(0.5f, 2f))
                state.currentTrackMetadata()?.let(controller::updateNowPlayingMetadata)
            },
            onSnapshot = { snapshot -> state.snapshot = snapshot },
            onError = { state.error = it },
        )
    }
}

private fun parseMusicDurationMs(value: String): Long {
    val parts = value.split(':').mapNotNull(String::toLongOrNull)
    if (parts.isEmpty()) return 0L
    val seconds = parts.fold(0L) { total, part -> total * 60L + part }
    return seconds * 1_000L
}

private fun TrailerPlaybackState.currentTrackMetadata(): PlayerNowPlayingInfo? {
    val track = IosMusicPlayback.current ?: return null
    return PlayerNowPlayingInfo(title = track.title, subtitle = track.artist)
}
