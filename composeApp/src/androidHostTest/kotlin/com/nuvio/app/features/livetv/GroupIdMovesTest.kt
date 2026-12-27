package com.nuvio.app.features.livetv

import android.app.Application
import com.nuvio.app.features.livetv.data.LiveTvPreferencesStore
import com.nuvio.app.features.livetv.data.groupIdMoves
import com.nuvio.app.features.livetv.model.LiveChannel
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GroupIdMovesTest {
    private fun channel(source: String, group: String, multi: Boolean) = LiveChannel(
        "$source|$group", source, source, "Channel", null, null, null,
        if (multi) "$source::$group" else group, group, 1, "https://example.invalid/live")

    private fun store() = LiveTvPreferencesStore().apply { installPersistence(load = { null }, save = {}) }

    @Test fun savedGroupChoicesStayWhenPlaylistsChange() {
        val prefs = store()
        val one = listOf(channel("a", "Sports", false), channel("a", "News", false))
        prefs.setGroupLocked("Sports", true)
        prefs.setGroupHidden("News", true)

        val two = listOf(channel("a", "Sports", true), channel("a", "News", true), channel("b", "Sports", true))
        prefs.moveGroupIds(groupIdMoves(one, two, multi = true))
        // Only the playlist that had the plain name: the new one's group wasn't chosen.
        assertEquals(setOf("a::Sports"), prefs.currentUserState().lockedGroups)
        assertEquals(setOf("a::News"), prefs.currentUserState().hiddenGroups)

        prefs.moveGroupIds(groupIdMoves(two, one, multi = false))
        assertEquals(setOf("Sports"), prefs.currentUserState().lockedGroups)
        assertEquals(setOf("News"), prefs.currentUserState().hiddenGroups)
    }

    @Test fun withNoEarlierListEveryPlaylistWithTheGroupGetsTheChoice() {
        val moves = groupIdMoves(emptyList(), listOf(channel("a", "Sports", true), channel("b", "Sports", true)), multi = true)
        assertEquals(mapOf("Sports" to listOf("a::Sports", "b::Sports")), moves)
    }
}
