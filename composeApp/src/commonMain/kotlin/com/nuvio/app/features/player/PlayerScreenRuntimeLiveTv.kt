package com.nuvio.app.features.player

import com.nuvio.app.features.livetv.model.DrmInfo
import com.nuvio.app.features.streams.toStreamClearKeys
import kotlinx.serialization.json.JsonPrimitive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.player.LiveSleepTimer
import com.nuvio.app.features.livetv.sports.probe.SportsChannelChecks
import com.nuvio.app.features.livetv.player.LiveTvCaptions
import com.nuvio.app.features.livetv.multiview.LocalOpenMultiview
import com.nuvio.app.features.livetv.multiview.isMultiviewSupported
import com.nuvio.app.features.livetv.player.LiveTvPlayback
import com.nuvio.app.features.livetv.sports.SportsGameChannels
import com.nuvio.app.features.livetv.sports.SportsLive
import com.nuvio.app.features.livetv.sports.measuredSportsQuality
import com.nuvio.app.features.livetv.sports.sportsFeedFailures
import com.nuvio.app.features.livetv.ui.LiveTvPlayerOverlay
import com.nuvio.app.features.livetv.ui.LiveTvViewState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

/** Whether a Live TV channel (or a catch-up replay of one) is playing. */
internal val PlayerScreenRuntime.isLiveTv: Boolean
    get() = LiveTvPlayback.owns(activeProviderAddonId)

internal val PlayerScreenRuntime.usesLiveSubtitleAppearance: Boolean
    get() = isLiveTv && !LiveTvPlayback.isSportsClip(activeSourceUrl) && !LiveTvPlayback.isRecording(activeSourceUrl)

internal val PlayerScreenRuntime.isContinuousLivePlayback: Boolean
    get() = LiveTvPlayback.isContinuousLive(activeProviderAddonId, activeSourceUrl)

/** Sample the current decoder after tune-in and on video-size changes without opening another stream. */
@Composable
internal fun PlayerScreenRuntime.RememberPlayingChannelQuality() {
    if (!isContinuousLivePlayback) return
    val channelKey = activeVideoId ?: return
    val controller = playerController ?: return
    val url = activeSourceUrl
    if (playerControllerSourceUrl != url) return
    val key = activePlaybackKey
    val generation = livePlaybackGeneration
    LaunchedEffect(controller, url, key, generation, profileId) {
        val failure = sportsFeedFailures.recentFailure(profileId, channelKey) ?: return@LaunchedEffect
        fun showingVideo() = playbackSnapshotKey == key && errorMessage == null && playbackSnapshot.isPlaying &&
            !playbackSnapshot.isLoading && playbackSnapshot.videoHeight > 0
        snapshotFlow { showingVideo() }.collectLatest { playing ->
            if (!playing) return@collectLatest
            delay(5_000)
            if (key == activePlaybackKey && generation == livePlaybackGeneration &&
                controller === playerController && playerControllerSourceUrl == url && showingVideo()) {
                sportsFeedFailures.recovered(profileId, channelKey, failure)
            }
        }
    }
    // A game's channel that has played properly for a few seconds: the next time this game is
    // played (card, Watch, player), this channel is tried first.
    LaunchedEffect(controller, url, key, generation) {
        if (LiveTvPlayback.isCatchup(url) || LiveTvPlayback.isRecording(url) || LiveTvPlayback.isSportsClip(url)) return@LaunchedEffect
        fun showingVideo() = playbackSnapshotKey == key && errorMessage == null && playbackSnapshot.isPlaying &&
            !playbackSnapshot.isLoading && playbackSnapshot.videoHeight > 0
        combine(snapshotFlow { showingVideo() }, SportsLive.picked) { playing, picked -> playing to picked }.collectLatest { (playing, picked) ->
            if (!playing || picked == null || picked.first != channelKey) return@collectLatest
            delay(5_000)
            if (key == activePlaybackKey && generation == livePlaybackGeneration && controller === playerController &&
                playerControllerSourceUrl == url && showingVideo() && SportsLive.picked.value == picked) {
                SportsGameChannels.remember(LiveTvPreferences.activeProfile.value, picked.second, channelKey)
            }
        }
    }
    LaunchedEffect(controller, url, key, generation) {
        snapshotFlow {
            playbackSnapshot.takeIf { playbackSnapshotKey == key && it.isPlaying }?.videoHeight
        }.filterNotNull().distinctUntilChanged().collectLatest {
            suspend fun saveCurrentFormat(): Boolean {
                val info = try { controller.getMediaInfo() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { return false }
                if (key != activePlaybackKey || generation != livePlaybackGeneration ||
                    controller !== playerController || playerControllerSourceUrl != url) return false
                val width = info.videoWidth ?: return false
                val quality = measuredSportsQuality(width, info.videoHeight, info.videoFrameRate) ?: return false
                LiveTvPreferences.setChannelQuality(channelKey, quality.label)
                LiveTvPlayback.continuousChannel(url)?.takeIf { it.key == channelKey }?.let { channel ->
                    SportsChannelChecks.rememberPlayback(profileId, channel, width, quality.height, quality.frameRate)
                }
                return quality.frameRate > 0f
            }
            if (!saveCurrentFormat()) {
                // Some engines expose the selected track just after the first playing callback.
                delay(1_000)
                saveCurrentFormat()
            }
        }
    }
}

/**
 * Where the caption and audio choices are kept: per title, and for Live TV per channel — the one
 * now on screen, which changes as you switch channels in the player (the title it was opened
 * with stays the first channel). So captions on or off, and the sound track, are as you left
 * them on each channel, also after switching to it in the player.
 */
internal val PlayerScreenRuntime.trackPreferenceId: String
    get() = if (isLiveTv) activeVideoId?.takeIf { it.isNotBlank() } ?: parentMetaId else parentMetaId

/** The title for the controls: the channel now on screen, which changes as you switch channels. */
internal fun PlayerScreenRuntime.liveTitleOr(fallback: String): String =
    activeStreamTitle.takeIf { isLiveTv && it.isNotBlank() } ?: fallback

/** The logo for the pause screen: the channel now on screen. */
internal fun PlayerScreenRuntime.liveLogoOr(fallback: String?): String? {
    if (!isLiveTv) return fallback
    val key = activeVideoId ?: return fallback
    return LiveTvViewState.list.value.visible.firstOrNull { it.key == key }?.logo ?: fallback
}

/**
 * Where a retry after an error starts. A replay carries on where it got to; if the link that
 * just failed never played, where it was opened. A live channel has no position.
 */
internal fun liveRetryResumeMs(isReplay: Boolean, playedMs: Long, openedAtMs: Long): Long = when {
    !isReplay -> 0L
    playedMs > 0L -> playedMs
    else -> openedAtMs.coerceAtLeast(0L)
}

/** Changes channel in place (the channel panel or a swipe), keeping the player open. */
internal fun PlayerScreenRuntime.switchLiveChannel(channel: LiveChannel, nowTitle: String?) {
    if (channel.key == activeVideoId && LiveTvPlayback.owns(activeProviderAddonId) && errorMessage == null) return
    cancelLiveEndReconnect(resetAttempts = true)
    adaptiveBackupJob?.cancel()
    credentialRefreshJob?.cancel()
    credentialRefreshJob = scope.launch {
        try {
            val req = LiveTvPlayback.switchTo(channel)
            flushWatchProgress()
            errorMessage = null
            externalSubtitles = emptyList()
            activeSourceUrl = req.url
            activeSourceAudioUrl = null
            activeSourceHeaders = sanitizePlaybackHeaders(req.headers)
            activeStalkerMediaPolicy = req.mediaPolicy
            activeSourceResponseHeaders = sanitizePlaybackResponseHeaders(null)
            activeStreamType = req.streamType
            activeSourceIdentityKey = "url:${req.url}"
            activeSourceFilename = null
            activeStreamFilename = sourceFilenameFromUrl(req.url)
            activeStreamTitle = channel.name
            activeStreamSubtitle = nowTitle ?: channel.group
            activePauseDescription = nowTitle
            activeProviderName = channel.sourceName
            activeProviderAddonId = LiveTvPlayback.PROVIDER_ID
            activeVideoId = channel.key
            activeInitialPositionMs = 0L
            activeInitialProgressFraction = null
            // This channel's own saved audio track and captions choice, not the last one's.
            trackPreferenceRestoreApplied = false
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            errorMessage = getString(Res.string.livetv_error_open_channel)
            controlsVisible = !playerControlsLocked
        }
    }
}

/** The playback that "captions on by default" was last applied to (once per channel opened). */
private object LiveCaptionDefaults {
    var appliedFor: String? = null
}

/**
 * Closed captions on Live TV, after each track refresh: "Captions on by default" switches them on
 * once per channel (not when you've chosen something for that channel yourself).
 */
internal fun PlayerScreenRuntime.applyLiveCaptionDefaults() {
    if (!isLiveTv) return
    val captions = subtitleTracks.filter { it.id in LiveTvCaptions.ids }
    if (captions.isEmpty()) return
    val key = "$activePlaybackIdentity:$livePlaybackGeneration"
    if (LiveCaptionDefaults.appliedFor == key) return
    LiveCaptionDefaults.appliedFor = key
    if (!LiveTvPreferences.currentSettings().captionsByDefault) return
    if (isUserExplicitSubtitleSelection || useCustomSubtitles) return
    if (subtitleTracks.any { it.isSelected }) return
    if (PlayerTrackPreferenceStorage.load(trackPreferenceId)?.subtitleType != null) return
    val pick = captions.first()
    playerController?.selectSubtitleTrack(pick.index)
    selectedSubtitleIndex = pick.index
    selectedAddonSubtitleId = null
    preferredSubtitleSelectionApplied = true
}

/**
 * Captions switched on but the copy picked has shown nothing for 10 s while the other copy of
 * the same captions (the old kind or the digital kind) is carrying text: switch to that one.
 */
private fun PlayerScreenRuntime.switchToCaptionsWithText() {
    val found = LiveTvCaptions.found.value
    val selected = subtitleTracks.firstOrNull { it.isSelected } ?: return
    if (selected.id !in LiveTvCaptions.ids || selected.id in found) return
    val other = subtitleTracks.firstOrNull {
        it.id != selected.id && it.id in found && (it.id == LiveTvCaptions.CC1 || it.id == LiveTvCaptions.DIGITAL)
    } ?: return
    playerController?.selectSubtitleTrack(other.index)
    selectedSubtitleIndex = other.index
}

/** The channel panel and channel swiping, over a playing Live TV channel. */
@Composable
internal fun PlayerScreenRuntime.RenderLiveTvChannels() {
    com.nuvio.app.features.livetv.ui.sports.PlaybackScores()
    if (!isLiveTv) return
    // Headphones pulled out or Bluetooth lost: pause, rather than carry on over the speaker.
    OnAudioBecomingNoisy {
        cancelLiveEndReconnect()
        shouldPlay = false
        playerController?.pause()
    }
    // Sleep timer: stop and leave the player when its time comes.
    val sleepAt by LiveSleepTimer.sleepAtMs.collectAsStateWithLifecycle()
    // One that ran out while no channel was playing is forgotten, not acted on now.
    androidx.compose.runtime.remember { LiveSleepTimer.takeIfDue(LiveTvClock.nowMs()) }
    LaunchedEffect(sleepAt) {
        val at = sleepAt ?: return@LaunchedEffect
        // In short steps: one long wait doesn't count time the phone spends asleep.
        while (LiveTvClock.nowMs() < at) delay((at - LiveTvClock.nowMs()).coerceIn(1L, 15_000L))
        if (!LiveSleepTimer.takeIfDue(LiveTvClock.nowMs())) return@LaunchedEffect
        cancelLiveEndReconnect()
        shouldPlay = false
        playerController?.pause()
        flushWatchProgress()
        args.onBack()
    }
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    LaunchedEffect(settings.autoReconnect, shouldPlay) {
        if (!settings.autoReconnect || !shouldPlay) cancelLiveEndReconnect()
    }
    // Caption types seen carrying text: offer them in the Subtitles menu as they turn up.
    val captionsFound by LiveTvCaptions.found.collectAsStateWithLifecycle()
    LaunchedEffect(captionsFound, activeSourceUrl) {
        if (captionsFound.isEmpty()) return@LaunchedEffect
        refreshTracks()
        delay(10_000)
        refreshTracks()
        switchToCaptionsWithText()
    }
    // Freeze watcher (as on the TV): a channel stuck for 15 s is reloaded; a second freeze within
    // 3 minutes tries a backup feed of the same station. Only with "Reconnect automatically" on.
    val freezeWatch = androidx.compose.runtime.remember(activeVideoId) { LiveTvFreezeWatch() }
    LaunchedEffect(freezeWatch, isContinuousLivePlayback) {
        if (!isContinuousLivePlayback) return@LaunchedEffect
        val clock = kotlin.time.TimeSource.Monotonic.markNow()
        while (true) {
            delay(1_000)
            val snapshot = playbackSnapshot
            val busy = errorMessage != null || snapshot.isEnded || credentialRefreshJob?.isActive == true ||
                adaptiveBackupJob?.isActive == true || liveEndReconnectJob?.isActive == true ||
                playbackSnapshotKey != activePlaybackKey || playerController?.liveTimeshiftState()?.starting == true
            // Paused (by the user, the system or the app going to the background) isn't a freeze:
            // a frozen channel is still loading, or says it's playing without moving.
            val watching = LiveTvPreferences.settings.value.autoReconnect && shouldPlay && isContinuousLivePlayback && !busy &&
                (snapshot.isPlaying || snapshot.isLoading)
            val generation = livePlaybackGeneration
            when (freezeWatch.observe(generation, snapshot, watching, clock.elapsedNow().inWholeMilliseconds)) {
                LiveTvFreezeWatch.Action.RELOAD -> {
                    com.nuvio.app.features.livetv.model.LiveTvLoadReport.add(
                        "Live TV: $activeStreamTitle " + (if (freezeWatch.wasStarted) "froze" else "never started (nothing came in for 15 s)") + "; reloading")
                    reopenLiveSource()
                }
                LiveTvFreezeWatch.Action.BACKUP -> {
                    val reload = {
                        if (generation == livePlaybackGeneration) {
                            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Live TV: $activeStreamTitle kept freezing; no backup feed left, reloading")
                            reopenLiveSource()
                        }
                    }
                    if (LiveTvPreferences.settings.value.autoBackupChannel) { freezeWatch.switched(); tryFreezeBackup(reload) }
                    else reload()
                }
                null -> Unit
            }
        }
    }
    val isInPip = rememberIsInPictureInPicture()
    val openMultiview = LocalOpenMultiview.current
    val localBuffer = if (playbackSnapshot.isOpening && playerControllerSourceUrl != activeSourceUrl) null
        else playerController?.liveTimeshiftState()
    // Paused, or more than 20 seconds behind live on the pause buffer: another channel loses that place.
    val losesPausedSpot = localBuffer != null && isContinuousLivePlayback && errorMessage == null &&
        (!shouldPlay || (localBuffer.canGoLive && playbackSnapshot.durationMs - playbackSnapshot.positionMs > 20_000L))
    var leavingFor by androidx.compose.runtime.remember(activeVideoId) {
        androidx.compose.runtime.mutableStateOf<Pair<LiveChannel, String?>?>(null)
    }
    com.nuvio.app.core.ui.NuvioStatusModal(
        title = org.jetbrains.compose.resources.stringResource(Res.string.leave_paused_title),
        message = org.jetbrains.compose.resources.stringResource(Res.string.leave_paused_text),
        isVisible = leavingFor != null,
        confirmText = org.jetbrains.compose.resources.stringResource(Res.string.leave_paused_change),
        dismissText = org.jetbrains.compose.resources.stringResource(Res.string.leave_paused_keep),
        onConfirm = {
            leavingFor?.let { (channel, nowTitle) -> switchLiveChannel(channel, nowTitle) }
            leavingFor = null
        },
        onDismiss = { leavingFor = null },
    )
    LiveTvPlayerOverlay(
        currentKey = activeVideoId,
        controlsVisible = controlsVisible,
        enabled = !isInPip && !playerControlsLocked,
        bufferStarting = localBuffer?.starting == true,
        onGoLive = if (localBuffer?.canGoLive == true) ({
            if (playerController?.goToLive() == true) shouldPlay = true
        }) else null,
        matchCenterEnabled = !LiveTvPlayback.isCatchup(activeSourceUrl) && !LiveTvPlayback.isRecording(activeSourceUrl) &&
            !LiveTvPlayback.isSportsClip(activeSourceUrl),
        onPanelOpened = { controlsVisible = false },
        onSwitch = { channel, nowTitle ->
            val ask = losesPausedSpot && channel.key != activeVideoId
            if (ask) leavingFor = channel to nowTitle else switchLiveChannel(channel, nowTitle)
            !ask
        },
        // Works for any live channel: Multiview opens with this channel in the first pane.
        onOpenMultiview = if (!isMultiviewSupported || openMultiview == null) null else {
            {
                // Release the single audible source before navigation creates any pane owners.
                cancelLiveEndReconnect()
                shouldPlay = false
                playerController?.setMuted(true)
                playerController?.discardLiveTimeshift()
                playerController?.pause()
                openMultiview(activeVideoId)
            }
        },
    )
}

// Resolve against the playing URL on each switch or fallback, not the original launch.
internal val PlayerScreenRuntime.activeClearKeys: String?
    get() = activeStream?.behaviorHints?.clearKeys
        ?: if (isLiveTv) LiveTvPlayback.continuousChannel(activeSourceUrl)?.drm?.inlineClearKeys() else null

internal fun DrmInfo.inlineClearKeys(): String? {
    if (scheme != "clearkey" || "://" in license) return null
    return JsonPrimitive(license).toStreamClearKeys()
}
