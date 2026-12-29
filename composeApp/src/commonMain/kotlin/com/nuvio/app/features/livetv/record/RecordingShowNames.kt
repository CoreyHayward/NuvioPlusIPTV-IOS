package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.sports.SportsCatalog

/** Which show a recording's title or channel names, so its poster is the show's and not some title called like the episode. */
internal object RecordingShowNames {
    private val TWENTY_FOUR_SEVEN = Regex("""(?i)\b24\s*[/\\|\-x]?\s*7\b""")
    private val SHOW_PREFIX = Regex("""(?i)^\s*[A-Z]{2,3}\s*[:|\-]\s*""")
    private val SHOW_NOISE = Regex("""(?i)\b(fhd|uhd|hd|sd|4k|hevc|h265|live|tv|channel|marathon|non\s*-?\s*stop|all\s+episodes)\b""")
    private val SHOW_PUNCT = Regex("""[\[\](){}|:•·\-]+""")
    private val SPACES = Regex("""\s+""")

    /** A title that opens with an episode number: "S4.E26 · The Maid", "S04E26 - The Maid", "4x26 The Maid". */
    private val EPISODE_FIRST = Regex(
        """(?i)^\s*(?:(?:new|live|premiere|repeat)\s*[:!\-–]\s*)?(?:s\s*\d{1,3}\s*[.\-:,]?\s*ep?\.?\s*\d{1,4}|\d{1,2}x\d{2,3})\b"""
    )

    /** What follows the number is the episode's name, not the show's: looking it up finds another title. */
    fun isEpisodeTitle(title: String): Boolean = EPISODE_FIRST.containsMatchIn(SportsCatalog.withoutSmallMarks(title))

    fun is247(channelName: String?): Boolean = channelName != null && TWENTY_FOUR_SEVEN.containsMatchIn(channelName)

    /** "US: 24/7 South Park HD" -> "South Park"; null when nothing of a name is left. */
    fun showOf(channelName: String): String? =
        SportsCatalog.withoutSmallMarks(channelName).replace(TWENTY_FOUR_SEVEN, " ").replace(SHOW_PREFIX, " ")
            .replace(SHOW_NOISE, " ").replace(SHOW_PUNCT, " ").replace(SPACES, " ").trim().takeIf { it.length >= 2 }
}
