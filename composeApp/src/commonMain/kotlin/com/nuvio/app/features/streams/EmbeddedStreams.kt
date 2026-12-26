package com.nuvio.app.features.streams

import com.nuvio.app.features.details.MetaDetailsRepository

/**
 * Links a metadata add-on puts on an episode itself. They are listed with the results of the
 * stream add-ons, never instead of them: some add-ons only attach a trailer to an episode.
 */
internal object EmbeddedStreams {
    const val GROUP_ID = "embedded"

    fun group(videoId: String, rules: StreamBadgeRules): AddonStreamGroup? {
        val streams = MetaDetailsRepository.findEmbeddedStreams(videoId)
        if (streams.isEmpty()) return null
        val group = AddonStreamGroup(
            addonName = streams.first().addonName,
            addonId = GROUP_ID,
            streams = streams.sortedBy(::isExtra),
            isLoading = false,
        )
        return StreamBadgePresentation.apply(groups = listOf(group), rules = rules).firstOrNull() ?: group
    }

    /** A web page: most likely a trailer or an info link, not the episode. */
    private fun isExtra(stream: StreamItem): Boolean =
        stream.shouldOpenExternally && stream.externalOpenUrl?.startsWith("nuvio://", ignoreCase = true) != true

    /** Playable links go first, since they are there before any add-on answers. Extras go last. */
    fun place(others: List<AddonStreamGroup>, embedded: AddonStreamGroup): List<AddonStreamGroup> =
        if (embedded.streams.all(::isExtra)) others + embedded else listOf(embedded) + others
}

/**
 * The streams auto-play may choose from now. Embedded links wait until every source has answered
 * (or the time to choose is up), so they don't win just by being there first.
 */
internal fun StreamsUiState.autoPlayStreams(includeEmbedded: Boolean = groups.none { it.isLoading }): List<StreamItem> =
    groups.filter { includeEmbedded || it.addonId != EmbeddedStreams.GROUP_ID }.flatMap { it.streams }
