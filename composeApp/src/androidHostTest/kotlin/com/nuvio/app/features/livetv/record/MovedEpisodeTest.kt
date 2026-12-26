package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.model.*
import org.junit.Test
import kotlin.test.assertEquals

class MovedEpisodeTest {
    private val channel = LiveChannel("ch", "source", "Source", "Channel", null, null, null, "group", "Group", 1, "https://example.invalid/live")
    private val rule = SeriesRule("series", ChannelSnapshot.of(channel), "Show")
    private val old = RecordingSchedule("old", ChannelSnapshot.of(channel), "Show", "S01E02", null, 10_000, 20_000, false, seriesId = "series")
    private fun show(start: Long, title: String = "Show") = EpgProgram(start, start + 10_000, title, episode = "S01E02")

    @Test fun anEpisodeThatMovedLosesItsOldTime() {
        val moved = show(40_000)
        assertEquals(listOf(old), LiveTvRecordingScheduler.movedAirings(listOf(old), rule, listOf(show(10_000, "News"), moved), listOf(moved), 0))
    }

    @Test fun aDifferentEpisodeInItsPlaceTakesTheTime() {
        val other = show(10_000).copy(episode = "S01E03")
        assertEquals(listOf(old), LiveTvRecordingScheduler.movedAirings(listOf(old), rule, listOf(other), listOf(other), 0))
        // Not when the episode is still listed there too, or the listing has no number.
        val both = listOf(show(10_000), other)
        assertEquals(emptyList(), LiveTvRecordingScheduler.movedAirings(listOf(old), rule, both, both, 0))
        val unnumbered = listOf(show(10_000).copy(episode = null))
        assertEquals(emptyList(), LiveTvRecordingScheduler.movedAirings(listOf(old), rule, unnumbered, unnumbered, 0))
    }

    @Test fun itStaysWhenStillListedOrWhenTheGuideHasNothingThere() {
        val later = show(40_000)
        val kept = listOf(show(10_000), later)
        assertEquals(emptyList(), LiveTvRecordingScheduler.movedAirings(listOf(old), rule, kept, kept, 0))
        assertEquals(emptyList(), LiveTvRecordingScheduler.movedAirings(listOf(old), rule, listOf(later), listOf(later), 0))
    }
}
