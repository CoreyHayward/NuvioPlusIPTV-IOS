package com.nuvio.app.features.trailer

expect object TrailerPlaybackResolver {
    suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource?

    /** One URL with video and audio together, for playing a YouTube video as a stream. */
    suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String?

    /** A direct progressive MP4, when the source exposes one, for background file downloads. */
    suspend fun resolveProgressiveMp4FromYouTubeUrl(youtubeUrl: String): String?
}
