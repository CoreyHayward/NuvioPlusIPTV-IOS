package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.CatchupInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

class ChannelValueSharingTest {
    // Built at run time, so two equal values are two objects (as they are when read from a file).
    private fun fresh(text: String) = text.toCharArray().concatToString()

    @Test fun equalValuesBecomeOneCopy() {
        val shared = ChannelValueSharing()
        val first = fresh("Sports")
        assertSame(first, shared.text(first))
        assertSame(first, shared.text(fresh("Sports")))
        assertEquals("News", shared.text(fresh("News")))

        val headers = mapOf(fresh("User-Agent") to fresh("agent"))
        assertSame(headers, shared.headers(headers))
        assertSame(headers, shared.headers(HashMap(headers)))
        assertSame(emptyMap<String, String>(), shared.headers(HashMap()))

        val catchup = CatchupInfo(fresh("shift"), null, 3, 0.5)
        assertSame(catchup, shared.catchup(catchup))
        assertSame(catchup, shared.catchup(catchup.copy()))
        assertEquals(catchup.copy(days = 4), shared.catchup(catchup.copy(days = 4)))
        assertNotSame(catchup, shared.catchup(catchup.copy(days = 4)))
        assertNull(shared.catchup(null))
    }

    @Test fun guideNameIsTheChannelNameOnlyWhenTheyMatch() {
        val shared = ChannelValueSharing()
        val name = fresh("ESPN HD")
        assertSame(name, shared.tvgName(name, fresh("ESPN HD")))
        assertEquals("ESPN", shared.tvgName(name, "ESPN"))
        assertNull(shared.tvgName(name, null))
    }

    @Test fun groupIdsAreBuiltOnceForEachPlaylistAndGroup() {
        val shared = ChannelValueSharing()
        val first = shared.groupId("a", "Sports")
        assertEquals("a::Sports", first)
        assertSame(first, shared.groupId(fresh("a"), fresh("Sports")))
        assertEquals("b::Sports", shared.groupId("b", "Sports"))
        assertEquals("a::News", shared.groupId("a", "News"))
    }

    @Test fun valuesThatNeverRepeatAreNotCollected() {
        val shared = ChannelValueSharing(limit = 2)
        repeat(50) { n ->
            assertEquals("text $n", shared.text("text $n"))
            assertEquals("a::group $n", shared.groupId("a", "group $n"))
            val catchup = CatchupInfo("default", "https://example.invalid/$n", 1)
            assertSame(catchup, shared.catchup(catchup))
        }
        // The first ones seen are still shared.
        val early = fresh("text 0")
        assertNotSame(early, shared.text(early))
        val late = fresh("text 40")
        assertSame(late, shared.text(late))
    }
}
