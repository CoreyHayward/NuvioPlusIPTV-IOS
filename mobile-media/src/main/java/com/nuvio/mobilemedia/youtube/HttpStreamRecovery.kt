/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.youtube

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.nuvio.mobilemedia.MobileMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun Throwable.mediaHttpStatus(): Int? =
    generateSequence(this) { it.cause }.take(16)
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()?.responseCode

/**
 * How long a refused stream may take to be replaced. The first switch to another YouTube client after the app opens also
 * makes that client's security token, which alone can take over 10 seconds.
 */
internal const val STREAM_RECOVERY_TIMEOUT_MS = 40_000L

/** New links for one item: each lookup skips the clients YouTube refused before, so another try asks another one. */
internal const val STREAM_REFRESH_TRIES = 3

/** The stream came, but the player couldn't make sense of it. */
internal fun Throwable.isUnreadableStream(): Boolean =
    (this as? PlaybackException)?.errorCode in PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED..PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED

private const val LIVE_BUDGET_NS = 10 * 60 * 1_000_000_000L

/** Main-thread state for one item. Never reset the budget on buffering, seeking or STATE_READY. */
internal class HttpStreamRecovery(
    private val section: String,
    private val timeoutMs: Long = STREAM_RECOVERY_TIMEOUT_MS,
    /** How often HTTP 403 gets this item new links. Other codes only get the first. */
    private val tries: Int = 1,
    /** A live stream: every failure of its links or pieces gets [tries], and after ten good minutes they start over. */
    private val live: Boolean = false,
    private val report: (String) -> Unit = { MobileMedia.report(it) }
) {
    private var used = 0
    private var lastAt = 0L
    private var job: Job? = null

    fun cancel() {
        job?.cancel()
    }

    fun <T : Any> attempt(
        scope: CoroutineScope,
        error: Throwable,
        positionMs: Long,
        eligible: Boolean,
        refresh: () -> T?,
        current: () -> Boolean,
        resume: (T, Long) -> Unit,
        failed: () -> Unit
    ): Boolean = attemptStatus(
        scope, error.mediaHttpStatus(), positionMs, eligible, refresh, current, resume, failed, error.isUnreadableStream()
    )

    internal fun <T : Any> attemptStatus(
        scope: CoroutineScope,
        status: Int?,
        positionMs: Long,
        eligible: Boolean,
        refresh: () -> T?,
        current: () -> Boolean,
        resume: (T, Long) -> Unit,
        failed: () -> Unit,
        unreadableStream: Boolean = false,
    ): Boolean {
        val unreadable = live && status == null && unreadableStream
        if (status == null && !unreadable) return false
        val position = positionMs.coerceAtLeast(0L)
        // HTTP 403/410 can mean stale playback URLs. A new manifest may also fix a stale byte range.
        // YouTube can refuse links at the very first request. Authentication, missing content and throttling stay terminal.
        if (live && used > 0 && System.nanoTime() - lastAt > LIVE_BUDGET_NS) used = 0
        val again = used == 0 || ((status == 403 || live) && used < tries)
        val retry = eligible && again &&
            (status in setOf(403, 410, 502, 503, 504) || (status == 416 && position > 0) || (live && (status == 404 || unreadable)))
        val prefix = "$section: ${if (status != null) "HTTP $status" else "unreadable stream"} at ${position}ms"
        report(if (retry) "$prefix, refreshing stream" else "$prefix, no automatic refresh")
        if (!retry) return false
        used++
        lastAt = System.nanoTime()
        job = scope.launch {
            // Leave the Media3 error callback before touching the player, even on a cache hit.
            yield()
            // Bound the UI wait even when the underlying network call ignores interruption.
            val lookup = async(Dispatchers.IO) {
                try {
                    runInterruptible { refresh() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.mediaHttpStatus()?.let { report("$section: refresh HTTP $it") }
                    null
                }
            }
            try {
                val stream = withTimeoutOrNull(timeoutMs) { lookup.await() }
                if (!isActive || !current()) return@launch
                if (stream != null) {
                    resume(stream, position)
                    report("$prefix, replacement prepared")
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Exceptions can contain signed URLs, cookies or credentials.
                e.mediaHttpStatus()?.let { report("$section: refresh HTTP $it") }
            } finally {
                lookup.cancel()
            }
            if (isActive && current()) {
                report("$prefix, refresh failed")
                failed()
            }
        }
        return true
    }
}

/** Keep the selected tracks, current audio focus and any pause made during the lookup. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun HttpStreamRecovery.recoverVideo(
    scope: CoroutineScope,
    error: Throwable,
    player: ExoPlayer,
    video: YtPlayable,
    feed: YouTubeViewModel,
    current: () -> Boolean,
    onPrepared: (YtPlayable) -> Unit,
    failed: () -> Unit,
    /** Puts new links of a live stream on; without it a live stream gets none. */
    openLive: ((YtPlayable) -> Unit)? = null,
) = attempt(
    scope, error, player.currentPosition, (!video.isLive || openLive != null) && player.playWhenReady,
    refresh = {
        feed.refreshPlayback(video, playlistOnly = video.livePieces && error.mediaHttpStatus() !in setOf(403, 410))
    },
    current = current,
    resume = { fresh, position ->
        if (fresh.isLive) openLive?.invoke(fresh)
        else {
            val source = DefaultMediaSourceFactory(videoDataSource(fresh.headers))
                .createMediaSource(MediaItem.fromUri(fresh.url))
            player.setMediaSource(source, position)
            player.prepare()
        }
        onPrepared(fresh)
    },
    failed = failed
)
