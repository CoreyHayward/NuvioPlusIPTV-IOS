package com.nuvio.app.features.trailer

actual object TrailerPlaybackResolver {
    private val extractor by lazy { InAppYouTubeExtractor() }

    actual suspend fun resolveFromYouTubeUrl(
        youtubeUrl: String,
        maxAudioBitrateKbps: Int?,
        preferredVideoHeight: Int?,
        preferredVideoCodec: String?,
    ): TrailerPlaybackSource? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractPlaybackSource(
            youtubeUrl,
            maxAudioBitrateKbps,
            preferredVideoHeight,
            preferredVideoCodec,
        )
    }

    actual suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractSingleUrl(youtubeUrl)
    }

    actual suspend fun resolveProgressiveMp4FromYouTubeUrl(youtubeUrl: String): String? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractProgressiveMp4Url(youtubeUrl)
    }

    actual suspend fun resolveProgressiveMp4OptionsFromYouTubeUrl(
        youtubeUrl: String,
    ): List<TrailerProgressiveDownloadOption> {
        if (youtubeUrl.isBlank()) return emptyList()
        return extractor.extractProgressiveMp4Options(youtubeUrl)
    }

    actual suspend fun resolveAudioDownloadOptionFromYouTubeUrl(
        youtubeUrl: String,
        excludedClients: Set<String>,
        maxAudioBitrateKbps: Int?,
    ): TrailerAudioDownloadOption? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractAudioDownloadOption(youtubeUrl, excludedClients, maxAudioBitrateKbps)
    }
}
