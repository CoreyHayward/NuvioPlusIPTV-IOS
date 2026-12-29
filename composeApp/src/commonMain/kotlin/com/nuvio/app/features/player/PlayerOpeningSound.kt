package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.nuvio.app.features.player.openings.OpeningRequest
import com.nuvio.app.features.player.openings.OpeningSoundPlatform

/** Recognizes the opening and ending of the episode that plays by their sound, while that is turned on. */
@Composable
internal fun PlayerScreenRuntime.BindOpeningSound() {
    if (!OpeningSoundPlatform.isSupported) return
    val isOn = playerSettingsUiState.skipIntroEnabled && playerSettingsUiState.recognizeOpenings
    val season = activeSeasonNumber?.takeIf { it > 0 }
    val episode = activeEpisodeNumber?.takeIf { it > 0 }
    // A torrent plays from an address of its own, once it has one.
    val sourceUrl = if (activeTorrentInfoHash != null) p2pResolvedSourceUrl else activeSourceUrl
    DisposableEffect(sourceUrl, parentMetaId, activeVideoId, season, episode, isOn, playerSettingsUiState.shareOpenings) {
        soundSkipIntervals = emptyList()
        val request = if (!isOn || isLiveTv || sourceUrl == null || season == null || episode == null || parentMetaId.isBlank()) null else OpeningRequest(
            sourceUrl = sourceUrl,
            show = parentMetaId,
            season = season,
            episode = episode,
            videoId = activeVideoId,
            title = title,
            seasons = { playerMetaVideos.mapNotNull { it.season }.distinct() },
            fileSize = activeStream?.behaviorHints?.videoSize,
            filename = activeSourceFilename ?: activeTorrentFilename,
            isSharing = playerSettingsUiState.shareOpenings,
            onFound = { found ->
                soundSkipIntervals = found
                recomputeMergedSkipIntervals()
            },
        )
        request?.let(OpeningSoundPlatform::open)
        onDispose { request?.let(OpeningSoundPlatform::close) }
    }
}
