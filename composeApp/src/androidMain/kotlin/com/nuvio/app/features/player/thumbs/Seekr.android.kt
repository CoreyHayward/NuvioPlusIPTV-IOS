package com.nuvio.app.features.player.thumbs

import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.nuvio.app.features.livetv.model.LiveTvLoadReport
import com.nuvio.app.features.livetv.record.RecordingPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.seekr.previews.android.Seekr
import tv.seekr.previews.android.SeekrTrack
import tv.seekr.previews.android.SeekrTrackResult
import tv.seekr.previews.core.RejectReason
import tv.seekr.previews.core.SeekrContent
import kotlin.math.abs

/** Only the lookup and picture download parts of Seekr's library are used. Everything here runs on the main thread. */
actual object SeekrThumbs {
    /** Shorter videos (trailers, clips) carry a title's number without being that title. */
    private const val MIN_DURATION_MS = 5 * 60_000L
    /** How far from where it was fetched a picture may still be shown, while the next one loads. */
    private const val NEAR_MS = 30_000L

    // Its own file, which no backup, sync or share reads.
    private const val FILE = "seekr"
    private const val ENABLED = "enabled"
    private const val API_KEY = "api_key"

    private val _settings = MutableStateFlow(SeekrValues())
    private val settingsFlow = _settings.asStateFlow()
    @Volatile private var loaded = false
    /** Goes up with every save, also one that changes nothing: the user wants Seekr tried again. */
    @Volatile private var saves = 0
    actual val settings: StateFlow<SeekrValues>
        get() { load(); return settingsFlow }

    @Synchronized
    private fun load(): SeekrValues {
        if (loaded) return _settings.value
        val p = RecordingPlatform.context()?.getSharedPreferences(FILE, Context.MODE_PRIVATE) ?: return _settings.value
        _settings.value = SeekrValues(p.getBoolean(ENABLED, false), p.getString(API_KEY, null).orEmpty())
        loaded = true
        return _settings.value
    }

    @Synchronized
    actual fun save(change: (SeekrValues) -> SeekrValues) {
        val next = change(load()).let { it.copy(apiKey = it.apiKey.trim()) }
        RecordingPlatform.context()?.getSharedPreferences(FILE, Context.MODE_PRIVATE)?.edit()
            ?.putBoolean(ENABLED, next.enabled)?.putString(API_KEY, next.apiKey)?.apply()
        _settings.value = next
        saves++
    }

    actual suspend fun confirms(apiKey: String): Boolean = withContext(Dispatchers.IO) {
        try {
            Seekr.create(apiKey = apiKey).validateKey()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private class Title(val content: SeekrContent, val durationMs: Long) {
        val name = "$content|$durationMs"
        /** The report already says why this video isn't being asked about. */
        var heldNoted = false
        var notNeededNoted = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = SeekrGate { SystemClock.elapsedRealtime() }
    private val _version = MutableStateFlow(0)
    actual val version: StateFlow<Int> = _version.asStateFlow()

    private var client: Seekr? = null
    private var clientSaves = -1
    private var title: Title? = null
    private var track: SeekrTrack? = null
    private var lookup: Job? = null
    private var picture: Job? = null
    private var shown: Pair<Long, ImageBitmap>? = null
    private var wantedMs = 0L

    actual fun open(contentId: String?, videoId: String?, season: Int?, episode: Int?, durationMs: Long) {
        val content = seekrContent(contentId, videoId, season, episode)
        if (content == null || durationMs < MIN_DURATION_MS) { close(); return }
        val old = title
        // The player's duration settles by a few milliseconds: still the same video.
        if (old != null && old.content == content && abs(old.durationMs - durationMs) < 2_000L) return
        close()
        title = Title(content, durationMs)
    }

    actual fun close() {
        if (lookup?.isActive == true) LiveTvLoadReport.add("Seekr: the video changed or stopped before the answer came")
        lookup?.cancel()
        picture?.cancel()
        lookup = null
        picture = null
        title = null
        track = null
        shown = null
    }

    actual fun notNeeded() {
        val t = title ?: return
        // Once per video, and only before anything has been asked about it.
        if (t.notNeededNoted || track != null || lookup != null) return
        t.notNeededNoted = true
        LiveTvLoadReport.add("Seekr: not needed so far, this phone has its own picture")
    }

    actual fun want(positionMs: Long) {
        val settings = load()
        val t = title ?: return
        if (!settings.ready) return
        wantedMs = positionMs
        if (saves != clientSaves) {
            clientSaves = saves
            client = Seekr.create(apiKey = settings.apiKey)
            gate.reset()
            lookup?.cancel()
            lookup = null
            track = null
            shown = null
        }
        val ready = track
        if (ready != null) { fetch(ready, positionMs); return }
        val seekr = client ?: return
        if (lookup?.isActive == true) return
        val held = gate.holding(t.name)
        if (held != null) {
            // Without this line a report can't tell "not asked again" from "never tried".
            if (!t.heldNoted) LiveTvLoadReport.add("Seekr: not asked, ${heldBecause(held)}")
            t.heldNoted = true
            return
        }
        t.heldNoted = false
        LiveTvLoadReport.add("Seekr: asking for this video's pictures")
        lookup = scope.launch {
            val result = try {
                seekr.lookupTrack(t.content, t.durationMs, positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SeekrTrackResult.Unavailable
            }
            when (result) {
                is SeekrTrackResult.Found -> {
                    LiveTvLoadReport.add("Seekr: pictures found" + if (result.track.exact) "" else " (from a different length of this video)")
                    track = result.track
                    fetch(result.track, wantedMs)
                }
                SeekrTrackResult.NoPreviews -> note(t, SeekrAnswer.NO_PICTURES, "no pictures for this title")
                is SeekrTrackResult.RateLimited -> note(t, SeekrAnswer.LIMIT, "the limit for this key is used up", result.retryAfterSec)
                is SeekrTrackResult.Rejected -> when (result.reason) {
                    RejectReason.Other -> note(t, SeekrAnswer.NO_PICTURES, "the lookup was refused")
                    else -> note(t, SeekrAnswer.KEY_REFUSED, "the key was refused (${result.reason})")
                }
                SeekrTrackResult.Unavailable -> note(t, SeekrAnswer.UNREACHABLE, "couldn't be reached")
            }
        }
    }

    private fun heldBecause(answer: SeekrAnswer): String = when (answer) {
        SeekrAnswer.NO_PICTURES -> "no pictures for this title last time"
        SeekrAnswer.KEY_REFUSED -> "the key was refused earlier (turn Use Seekr off and on to retry)"
        SeekrAnswer.LIMIT -> "the limit for this key was used up earlier"
        SeekrAnswer.UNREACHABLE -> "it couldn't be reached a moment ago"
    }

    private fun note(t: Title, answer: SeekrAnswer, what: String, retryAfterSec: Int? = null) {
        gate.answer(t.name, answer, retryAfterSec)
        LiveTvLoadReport.add("Seekr: $what")
    }

    private fun fetch(from: SeekrTrack, positionMs: Long) {
        picture?.cancel()
        picture = scope.launch {
            try {
                var thumb = from.thumbnailFor(positionMs) ?: return@launch
                if (seekrUseNext(positionMs, thumb.cueStartMs, thumb.cueEndMs)) {
                    thumb = from.thumbnailFor(thumb.cueEndMs) ?: thumb
                }
                shown = positionMs to thumb.bitmap.asImageBitmap()
                _version.value++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** The picture for [positionMs], or null while there is none. Never blocks. */
    actual fun frame(positionMs: Long): ImageBitmap? =
        shown?.takeIf { abs(it.first - positionMs) <= NEAR_MS }?.second
}
