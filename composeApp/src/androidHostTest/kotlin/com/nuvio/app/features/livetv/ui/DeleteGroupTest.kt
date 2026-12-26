package com.nuvio.app.features.livetv.ui

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.livetv.data.LiveTvPreferencesStore
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.features.livetv.model.ChannelGroup
import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DeleteGroupTest {
    @get:Rule val compose = createComposeRule()

    private var saved: Map<String, PrefValue> = emptyMap()
    private fun store() = LiveTvPreferencesStore().apply { installPersistence(load = { saved }, save = { saved = it }) }

    @Test fun onlyYourOwnUnlockedGroupsCanBeDeleted() {
        val own = ChannelGroup(ChannelGroup.CUSTOM_PREFIX + "a", "Mine", 0)
        assertTrue(canDeleteGroup(own))
        assertFalse(canDeleteGroup(own.copy(locked = true)))
        assertFalse(canDeleteGroup(ChannelGroup("News", "News", 0)))
        assertFalse(canDeleteGroup(ChannelGroup(ChannelGroup.FAVORITES, "Favorites", 0, special = true)))
    }

    @Test fun deletingAsksFirstAndKeepsChannelsAndFavorites() {
        val channels = listOf(LiveChannel(key = "news", sourceId = "p", sourceName = "P", name = "News One",
            tvgId = null, tvgName = null, logo = null,
            number = 1, group = "News", groupId = "News", url = "http://example.invalid/1"))
        val first = store()
        val group = first.createCustomGroup("Mine")
        val spot = ChannelPlacement.keyFor("news", group)
        first.addToCustomGroup(group, "news")
        first.toggleFavorite("news")
        first.toggleFavorite(spot)
        var deleted = 0
        compose.setContent {
            NuvioTheme { DeleteGroupDialog("Mine", onDelete = { deleted++; first.deleteCustomGroup(group) }, onDismiss = {}) }
        }
        compose.onNodeWithText("Only the group is removed. Its channels, favorites and recordings stay.").assertExists()
        compose.runOnIdle { assertEquals(0, deleted) }
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle {
            assertEquals(1, deleted)
            val after = store().currentUserState() // as after a restart
            assertTrue(after.customGroups.isEmpty())
            assertEquals(listOf("news", spot), after.favorites)
            val view = LiveTvViewState.build(channels, after, LiveTvSettings(), hasSources = true)
            assertEquals(listOf("news", spot), view.sections.first { it.group.id == ChannelGroup.FAVORITES }.channels.map { it.key })
            assertTrue(view.sections.any { it.group.id == "News" })
            assertFalse(view.sections.any { it.group.id == group })
        }
    }

    @Test fun deletingALockedGroupDropsItsLockOnceNoProfileHasIt() {
        val first = store()
        val group = first.createCustomGroup("Mine")
        first.setGroupLocked(group, true)
        first.setGroupLocked("News", true)
        first.copyProfileChoices(1, 2)

        first.deleteCustomGroup(group)
        assertEquals(setOf(group, "News"), store().currentUserState().lockedGroups) // the second profile still has it

        first.onProfileChanged(2)
        first.deleteCustomGroup(group)
        assertEquals(setOf("News"), store().currentUserState().lockedGroups)
    }
}
