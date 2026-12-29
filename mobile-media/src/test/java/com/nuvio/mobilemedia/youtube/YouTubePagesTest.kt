package com.nuvio.mobilemedia.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubePagesTest {
    private fun load(pages: List<List<Int>>, hidden: Set<Int> = emptySet(), fail: Int = -1) = loadShownPage(
        from = -1,
        fetch = { at -> if (at + 1 == fail) error("offline") else (at + 1).takeIf { it in pages.indices } },
        shown = { at -> pages[at].filter { it !in hidden } },
        hasItems = { at -> pages[at].isNotEmpty() },
        hasNext = { at -> at < pages.lastIndex },
    )

    @Test fun `a page your filters hide leads to the next one`() {
        val page = load(listOf(listOf(1, 2), listOf(3), listOf(4)), hidden = setOf(1, 2))
        assertEquals(listOf(3), page.items)
        assertTrue(page.canLoadMore)
        assertFalse(page.failed)
    }

    @Test fun `a page that fails can be asked for again`() {
        val page = load(listOf(listOf(1), listOf(2)), hidden = setOf(1), fail = 1)
        assertTrue(page.failed)
        assertTrue(page.canLoadMore)
        assertEquals(0, page.group)
    }

    @Test fun `the last page ends the list`() {
        assertFalse(load(listOf(listOf(1))).canLoadMore)
    }

    @Test fun `a hidden channel is known by its name when the card has no id`() {
        val names = setOf(youtubeChannelKey("Some Channel"))
        assertTrue(fromHiddenChannel(null, "Some Channel • @some • 1.2M views • 2 days ago", setOf("id"), names))
        assertFalse(fromHiddenChannel("other", "Some Channel", setOf("id"), names))
        assertTrue(fromHiddenChannel("id", null, setOf("id"), emptySet()))
        assertFalse(fromHiddenChannel(null, null, setOf("id"), names))
    }

    @Test fun `louder than normal is a boost, quieter is the player's own volume`() {
        assertEquals(1f, nuTubePlayerVolume(6), 0f)
        assertEquals(600, nuTubeBoostMillibels(6))
        assertEquals(0, nuTubeBoostMillibels(-6))
        assertEquals(0.501f, nuTubePlayerVolume(-6), 0.001f)
    }

    @Test fun `a video card shows the channel, then views and upload time`() {
        fun info(a: String?, m: String?, t: String? = null, name: String? = null) =
            youtubeCardInfo(a, m, t, name).let { it.channel to it.details }
        val full = "Some Channel" to "69K views · 2 weeks ago"
        assertEquals(full, info("Some Channel", "69K views • 2 weeks ago"))
        assertEquals(full, info("Some Channel • @some • 69K views • 2 weeks ago", null))
        assertEquals(full, info("Some Channel", "Some Channel • 69K views • 2 weeks ago", "2 weeks ago"))
        assertEquals(full, info("Some Channel", "69K views", "2 weeks ago"))
        assertEquals(full, info("Some Channel", null, "69K views • 2 weeks ago"))
        assertEquals(full, info(null, "69K views • 2 weeks ago", name = "Some Channel"))
        assertEquals("" to "69K views · 2 weeks ago", info(null, "69K views • 2 weeks ago"))
        assertEquals("Sky Sports | Boxing" to "3 days ago", info("Sky Sports | Boxing", "3 days ago"))
        assertEquals("Some Channel" to "69 mil vistas · hace 2 semanas", info("Some Channel", "69 mil vistas • hace 2 semanas", "hace 2 semanas"))
        assertEquals("Some Channel" to "", info("Some Channel", null))
        assertEquals("" to "", info(null, null))
    }
}
