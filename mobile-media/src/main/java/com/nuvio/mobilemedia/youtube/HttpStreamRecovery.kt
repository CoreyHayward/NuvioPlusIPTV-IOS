/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.youtube

import androidx.media3.common.MediaItem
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

/** Main-thread state for one item. Never reset the budget on buffering, seeking or STATE_READY. */
internal class HttpStreamRecovery(
    private val section: String,
    private val timeoutMs: Long = STREAM_RECOVERY_TIMEOUT_MS,
    /** How often HTTP 403 gets this item new links. Other codes only get the first. */
    private val tries: Int = 1,
    private val report: (String) -> Unit = { MobileMedia.report(it) }
) {
    private var used = 0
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
    ): Boolean = attemptStatus(scope, error.mediaHttpStatus(), positionMs, eligible, refresh, current, resume, failed)

    internal fun <T : Any> attemptStatus(
        scope: CoroutineScope,
        status: Int?,
        positionMs: Long,
        eligible: Boolean,
        refresh: () -> T?,
        current: () -> Boolean,
        resume: (T, Long) -> Unit,
        failed: () -> Unit
    ): Boolean {
        if (status == null) return false
        val position = positionMs.coerceAtLeast(0L)
        // HTTP 403/410 can mean stale playback URLs. A new manifest may also fix a stale byte range.
        // Never retry login errors, throttling, or failures before playback has progressed.
        val retry = eligible && (used == 0 || (status == 403 && used < tries)) && position > 0 && status in setOf(403, 410, 416)
        val prefix = "$section: HTTP $status at ${position}ms"
        report(if (retry) "$prefix, refreshing stream" else "$prefix, no automatic refresh")
        if (!retry) return false
        used++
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
    failed: () -> Unit
) = attempt(
    scope, error, player.currentPosition, !video.isLive && player.playWhenReady,
    refresh = { feed.refreshPlayback(video)?.takeUnless { it.isLive } },
    current = current,
    resume = { fresh, position ->
        val source = DefaultMediaSourceFactory(videoDataSource(fresh.headers))
            .createMediaSource(MediaItem.fromUri(fresh.url))
        player.setMediaSource(source, position)
        player.prepare()
        onPrepared(fresh)
    },
    failed = failed
)
