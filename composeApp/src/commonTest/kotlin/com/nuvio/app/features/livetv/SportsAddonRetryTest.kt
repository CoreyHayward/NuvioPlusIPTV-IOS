package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.sports.ChannelMatch
import com.nuvio.app.features.livetv.sports.ChannelNameTags
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.MatchReason
import com.nuvio.app.features.livetv.sports.SportsAddonRetry
import com.nuvio.app.features.livetv.sports.SportsAddonSource
import com.nuvio.app.features.livetv.sports.SportsEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SportsAddonRetryTest {
    private val start = 1_800_000_000_000L
    private val minute = 60_000L

    private fun game(state: GameState = GameState.PRE, hasTime: Boolean = true) =
        SportsEvent("game", "nfl", start, hasTime, state, "North Owls vs South Bears", null, null, null, null)

    private fun wait(minutesToStart: Long, rounds: Int = 1, found: Boolean = false) =
        SportsAddonRetry.nextDelayMs(game(), rounds, found, start - minutesToStart * minute)

    @Test
    fun aPageOpenedEarlyIsStillLookingWhenTheGameStarts() {
        assertEquals(15 * minute, wait(300))
        assertEquals(5 * minute, wait(58, rounds = 40))
        assertEquals(90_000L, wait(20, rounds = 40))
        assertEquals(90_000L, wait(-29, rounds = 40))
        assertNull(wait(-31, rounds = 40))
    }

    @Test
    fun afterSomethingIsFoundItKeepsLookingSlowlyForTheOthers() {
        assertEquals(5 * minute, wait(10, found = true))
        assertEquals(15 * minute, wait(300, found = true))
        assertNull(wait(-31, found = true))
    }

    @Test
    fun aGameLongUnderWayOrWithNoTimeIsLookedForTwentyTimesAtMost() {
        assertEquals(90_000L, wait(-90, rounds = 19))
        assertNull(wait(-90, rounds = 20))
        assertNull(SportsAddonRetry.nextDelayMs(game(hasTime = false), 20, false, start))
        assertNull(SportsAddonRetry.nextDelayMs(game(GameState.POST), 1, false, start))
    }

    private fun stream(addon: String, index: Int, url: String) = ChannelMatch(
        channel = LiveChannel(
            key = "addon:$addon:game:$index", sourceId = SportsAddonSource.SOURCE_ID, sourceName = addon,
            name = "Feed $index", tvgId = null, tvgName = null, logo = null,
            groupId = SportsAddonSource.SOURCE_ID, group = addon, number = 0, url = url,
        ),
        score = SportsAddonSource.ADDON_SCORE, how = MatchReason.FromAddon(addon), program = null,
        quality = null, catchup = false,
    )

    @Test
    fun earlierStreamsStayInOrderUntilTheirOwnAddonAnswers() {
        val asked = linkedSetOf("a", "b", "c")
        val before = SportsAddonRetry.update(null, listOf(stream("a", 0, "a1"), stream("c", 0, "c1")), asked, start, finished = true)
        val part = SportsAddonRetry.update(before, listOf(stream("b", 0, "b2")), asked, start + minute, finished = false)
        assertEquals(listOf("a1", "b2", "c1"), part.streams.map { it.channel.url })
        val done = SportsAddonRetry.update(part, listOf(stream("b", 0, "b2"), stream("c", 0, "c2")), asked, start + 2 * minute, finished = true)
        assertEquals(listOf("a1", "b2", "c2"), done.streams.map { it.channel.url })
    }

    @Test
    fun streamsAnAddonStoppedGivingGoAfterHalfAnHourButNotTheOnePlaying() {
        val asked = linkedSetOf("a", "b")
        val before = SportsAddonRetry.update(null, listOf(stream("a", 0, "a1"), stream("b", 0, "b1")), asked, start, finished = true)
        val later = start + 31 * minute
        val part = SportsAddonRetry.update(before, listOf(stream("b", 0, "b2")), asked, later, finished = false)
        assertEquals(listOf("a1", "b2"), part.streams.map { it.channel.url })
        assertEquals(listOf("b2"), SportsAddonRetry.update(part, listOf(stream("b", 0, "b2")), asked, later, finished = true).streams.map { it.channel.url })
        val playing = SportsAddonRetry.update(part, emptyList(), asked, later, finished = true, playing = "addon:a:game:0")
        assertEquals(listOf("a1", "b2"), playing.streams.map { it.channel.url })
    }

    @Test
    fun aNewLinkIsOnlyUsedForTheSameStream() {
        assertEquals(1, SportsAddonRetry.sameStream(listOf("HD", "HD"), "HD", 1))
        assertEquals(0, SportsAddonRetry.sameStream(listOf("Home", "Away"), "Home", 1))
        assertNull(SportsAddonRetry.sameStream(listOf("HD", "HD", "4K"), "HD", 2))
        assertNull(SportsAddonRetry.sameStream(listOf("Away"), "Home", 0))
    }

    @Test
    fun aLaterAnswerReplacesThatAddonsStreamsAndKeepsTheOthers() {
        val earlier = listOf(stream("a", 0, "old"), stream("a", 1, "gone"), stream("b", 0, "kept"))
        val merged = SportsAddonRetry.merge(earlier, listOf(stream("a", 0, "new")))
        assertEquals(listOf("new", "kept"), merged.map { it.channel.url })
        assertEquals(earlier, SportsAddonRetry.merge(earlier, emptyList()))
    }

    @Test
    fun anAddonThatWasRemovedOrSwitchedOffLosesItsStreams() {
        val earlier = listOf(stream("a", 0, "quiet"), stream("b", 0, "removed"))
        assertEquals(listOf("quiet"), SportsAddonRetry.merge(earlier, emptyList(), setOf("a")).map { it.channel.url })
        assertTrue(SportsAddonRetry.merge(earlier, emptyList(), emptySet()).isEmpty())
        assertEquals(earlier, SportsAddonRetry.merge(earlier, emptyList(), null))
    }

    @Test
    fun linksToWebPagesAreNotStreams() {
        val base = "https://sports.example.invalid"
        for (page in listOf("$base/health", "$base/abc/Configure/?from=player", "https://www.example.invalid", "https://shop.example.invalid/")) {
            assertTrue(SportsAddonSource.isNoticeLink(page), page)
        }
        for (video in listOf("$base/m3u/1/live.m3u8?token=a/health", "$base/health/live.ts", "https://example.invalid?id=1")) {
            assertFalse(SportsAddonSource.isNoticeLink(video), video)
        }
    }

    @Test
    fun longStreamNamesEndOnAWholePartAndKeepOneDot() {
        val name = SportsAddonSource.shortLabel("Feed (Strong) · US : ONE · 1280x720 · Stereo · ~7.2 Mbps · Feed (Strong) · small delay")
        assertEquals("Feed (Strong) · US : ONE · 1280x720 · Stereo · ~7.2 Mbps", name)
        assertEquals("Feed (Strong) · US : ONE · Stereo · ~7.2 Mbps", ChannelNameTags.withoutQualityWords(name))
    }
}
