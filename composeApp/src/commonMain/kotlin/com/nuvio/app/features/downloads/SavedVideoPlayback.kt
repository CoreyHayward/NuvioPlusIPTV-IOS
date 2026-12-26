package com.nuvio.app.features.downloads

import com.nuvio.app.features.player.PlayerLaunch

/**
 * A downloaded NuTube video in the app's main player (or the external one). It isn't a movie or an
 * episode, so Continue watching, Watch Stats, Trakt/Simkl and add-ons never hear of it; where you'd got to
 * is kept with the download itself.
 */
internal object SavedVideoPlayback {
    const val CONTENT_TYPE = "nutube"
    private const val PREFIX = "nutube-download:"

    fun owns(videoId: String?): Boolean = videoId?.startsWith(PREFIX) == true

    fun launch(
        profileId: Int,
        id: String,
        title: String,
        detail: String,
        artwork: String?,
        uri: String,
        positionMs: Long,
    ) = PlayerLaunch(
        profileId = profileId,
        title = title,
        sourceUrl = uri,
        poster = artwork,
        background = artwork,
        streamTitle = title,
        streamSubtitle = detail.takeIf { it.isNotBlank() },
        providerName = "NuTube",
        contentType = CONTENT_TYPE,
        videoId = PREFIX + id,
        parentMetaId = PREFIX + id,
        parentMetaType = CONTENT_TYPE,
        initialPositionMs = positionMs.coerceAtLeast(0L),
    )

    /** Keeps where [videoId] has got to. Does nothing for anything but a downloaded video. */
    fun note(profileId: Int, videoId: String?, positionMs: Long, durationMs: Long, ended: Boolean) {
        if (videoId == null || !owns(videoId)) return
        MediaDownloads.source?.notePosition(profileId, videoId.removePrefix(PREFIX), positionMs, durationMs, ended)
    }
}
