package com.nuvio.app.features.player.openings

import com.nuvio.app.features.player.skip.SkipInterval

/** The episode in the player, for recognizing its opening and ending by their sound. */
internal class OpeningRequest(
    /** The file: samples of another one are not this episode's. */
    val sourceUrl: String,
    val show: String,
    val season: Int,
    val episode: Int,
    val videoId: String?,
    val title: String,
    /** The show's seasons, as far as they are known by then. */
    val seasons: () -> List<Int>,
    val fileSize: Long?,
    val filename: String?,
    val isSharing: Boolean,
    /** Called on the main thread with everything found so far. */
    val onFound: (List<SkipInterval>) -> Unit,
)

/** Recognizes openings and endings by their music (Settings, Playback, Skip segments). Android only, with ExoPlayer. */
internal expect object OpeningSoundPlatform {
    val isSupported: Boolean

    fun open(request: OpeningRequest)

    /** Another file, or the end of playback. What was heard is kept, and shared if that is turned on. */
    fun close(request: OpeningRequest)

    /** What the player knows of the file's openings and endings has changed. */
    fun onSegments(segments: List<SkipInterval>)

    /**
     * Where a skip may go for now. Another season's opening can be longer than here, so while it goes on,
     * only as far as it was heard.
     */
    fun skippableEnd(interval: SkipInterval): Double

    /** Whether an automatic skip is worth it already: a moment later more of that opening will have been heard. */
    fun isSkippable(interval: SkipInterval, position: Double): Boolean
}
