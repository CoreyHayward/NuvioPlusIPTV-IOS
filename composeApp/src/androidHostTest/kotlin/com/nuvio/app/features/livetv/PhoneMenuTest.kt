/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.app.features.livetv

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.MenuPage
import com.nuvio.app.PhoneMenu
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.phoneMenuSettingsContent
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS")
class PhoneMenuTest {
    @get:Rule val compose = createComposeRule()
    private val all = MenuPage.entries.toSet()
    private var device = emptyMap<String, PrefValue>()

    @Before fun setup() {
        LiveTvPreferences.onProfileChanged(1)
        openStore()
    }

    private fun openStore() {
        LiveTvPreferences.installPersistence(
            load = { emptyMap() }, save = {},
            loadDevice = { device }, saveDevice = { device = it },
        )
    }

    @After fun cleanup() {
        LiveTvPreferences.onProfileChanged(1)
        LiveTvPreferences.installPersistence({ null }, {})
    }

    @Test fun onlyHomeAndSettingsAreRequiredEvenWithMalformedOrOldLayouts() {
        assertEquals(setOf(MenuPage.Home, MenuPage.Settings), all.filterNot { it.canTurnOff }.toSet())
        val layout = PhoneMenu.decode("settings:off,home:off,search:more,library:bar,library:off,unknown:off")
        assertEquals(MenuPage.Home, layout.order.first())
        assertEquals(all, layout.order.toSet())
        assertEquals(setOf(MenuPage.Home, MenuPage.Library), layout.bar)
        assertTrue(layout.hidden.isEmpty())
        assertTrue(MenuPage.Settings in PhoneMenu.morePages(layout, all))
        assertEquals(layout, PhoneMenu.decode(PhoneMenu.encode(layout)))
        PhoneMenu.turnOff(MenuPage.Home)
        PhoneMenu.turnOff(MenuPage.Settings)
        assertEquals(PhoneMenu.defaultLayout, PhoneMenu.current())
    }

    @Test fun shortcutChoicesSurviveRestartAndReorderAndStayOnThisDeviceAndProfile() {
        val original = LiveTvPreferences.rawData.value
        val shortcuts = setOf(MenuPage.Search, MenuPage.Library, MenuPage.Downloads, MenuPage.Recordings, MenuPage.Calendar)
        shortcuts.forEach(PhoneMenu::turnOff)
        assertTrue(PhoneMenu.moveByKey(PhoneMenu.rowKey(MenuPage.Downloads), PhoneMenu.rowKey(MenuPage.Library)))
        val saved = PhoneMenu.current()
        assertEquals(shortcuts, saved.hidden)
        assertEquals(original, LiveTvPreferences.rawData.value)
        assertTrue(PhoneMenu.barPages(saved, all).none { it in shortcuts })
        assertTrue(PhoneMenu.morePages(saved, all).none { it in shortcuts })
        openStore()
        assertEquals(saved, PhoneMenu.current())
        LiveTvPreferences.onProfileChanged(2)
        assertEquals(PhoneMenu.defaultLayout, PhoneMenu.current())
        LiveTvPreferences.onProfileChanged(1)
        assertEquals(saved, PhoneMenu.current())
        PhoneMenu.reset()
        assertEquals(PhoneMenu.defaultLayout, PhoneMenu.current())
    }

    @Test fun restoringAShortcutToAFullBarKeepsHomeAndMovesTheLastPageToMore() {
        PhoneMenu.turnOff(MenuPage.Downloads)
        assertEquals(MenuPage.Sports, PhoneMenu.setPlace(MenuPage.Downloads, true, all))
        val layout = PhoneMenu.current()
        assertEquals(PhoneMenu.MAX_BAR, PhoneMenu.barPages(layout, all).size)
        assertEquals(MenuPage.Home, PhoneMenu.barPages(layout, all).first())
        assertTrue(MenuPage.Downloads in PhoneMenu.barPages(layout, all))
        assertTrue(MenuPage.Sports in PhoneMenu.morePages(layout, all))
        PhoneMenu.turnOff(MenuPage.Downloads)
        PhoneMenu.setPlace(MenuPage.Downloads, false, all)
        assertTrue(MenuPage.Downloads in PhoneMenu.morePages(PhoneMenu.current(), all))
    }

    @Test fun homeAndSettingsRemainReachableWhenEverythingElseIsOff() {
        all.filter { it.localShortcut }.forEach(PhoneMenu::turnOff)
        val featuresOff = LiveTvPreferences.currentSettings().copy(
            showInSidebar = false, onDemandEnabled = false, musicEnabled = false, videosEnabled = false,
        )
        val layout = PhoneMenu.current()
        val visible = all.filterTo(mutableSetOf()) { PhoneMenu.isOn(it, layout, featuresOff, sportsOn = false) }
        assertEquals(listOf(MenuPage.Home), PhoneMenu.barPages(layout, visible))
        assertEquals(listOf(MenuPage.Settings), PhoneMenu.morePages(layout, visible))
        PhoneMenu.setPlace(MenuPage.Settings, true, visible)
        assertEquals(listOf(MenuPage.Home, MenuPage.Settings), PhoneMenu.barPages(PhoneMenu.current(), visible))
    }

    @Test fun aSecondaryProfilesOnDemandChangeLeavesThePrimaryProfileEnabled() {
        LiveTvPreferences.onProfileChanged(2)
        PhoneMenu.turnOff(MenuPage.OnDemand)
        assertFalse(LiveTvPreferences.currentSettings().onDemandEnabled)
        LiveTvPreferences.onProfileChanged(1)
        assertTrue(LiveTvPreferences.currentSettings().onDemandEnabled)
        LiveTvPreferences.onProfileChanged(2)
        assertFalse(LiveTvPreferences.currentSettings().onDemandEnabled)
    }

    @Test fun theActualMenuHidesShortcutsAndRestoresThemToMore() {
        showMenu()
        for ((page, label) in listOf(
            MenuPage.Search to "Search", MenuPage.Library to "Library", MenuPage.Calendar to "Calendar",
            MenuPage.Recordings to "Recordings", MenuPage.Downloads to "Downloads",
        )) {
            click(page, label, "Off")
            assertTrue(page in PhoneMenu.current().hidden)
            click(page, label, "More")
            assertTrue(page in PhoneMenu.morePages(PhoneMenu.current(), all))
        }
    }

    @Test fun onDemandUsesItsOwnFeatureSwitchAndLeavesOtherChoicesAlone() {
        showMenu()
        val before = LiveTvPreferences.currentSettings()
        click(MenuPage.OnDemand, "On Demand", "Off")
        compose.onNodeWithText("Nowhere", substring = true).performClick()
        assertEquals(before.copy(onDemandEnabled = false), LiveTvPreferences.currentSettings())
        assertFalse(MenuPage.OnDemand in PhoneMenu.current().hidden)
        compose.waitUntil { !LiveTvPreferences.settings.value.onDemandEnabled }
        click(MenuPage.OnDemand, "On Demand", "More")
        assertEquals(before, LiveTvPreferences.currentSettings())
    }

    @Test fun onDemandCanLeaveThisPhonesMenuAndStayOnEverywhereElse() {
        showMenu()
        val before = LiveTvPreferences.currentSettings()
        click(MenuPage.OnDemand, "On Demand", "Off")
        compose.onNodeWithText("Off the menu only").performClick()
        compose.waitForIdle()
        assertEquals(before, LiveTvPreferences.currentSettings())
        val layout = PhoneMenu.decode(PhoneMenu.encode(PhoneMenu.current()))
        assertTrue(MenuPage.OnDemand in layout.hidden)
        assertFalse(MenuPage.OnDemand in PhoneMenu.barPages(layout, all) + PhoneMenu.morePages(layout, all))
        PhoneMenu.setPlace(MenuPage.OnDemand, false, all)
        assertTrue(MenuPage.OnDemand in PhoneMenu.morePages(PhoneMenu.current(), all))
    }

    private fun showMenu() {
        compose.setContent {
            NuvioTheme {
                LazyColumn(Modifier.testTag("menu")) { phoneMenuSettingsContent(isTablet = false) }
            }
        }
    }

    private fun click(page: MenuPage, label: String, choice: String) {
        compose.onNodeWithTag("menu").performScrollToKey(PhoneMenu.rowKey(page))
        // Each visible row has the same chips. Pick the one aligned with this page's label.
        val y = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.center.y
        compose.onNode(hasText(choice) and SemanticsMatcher("in the $label row") {
            y in it.boundsInRoot.top..it.boundsInRoot.bottom
        }).performClick()
        compose.waitForIdle()
    }
}
