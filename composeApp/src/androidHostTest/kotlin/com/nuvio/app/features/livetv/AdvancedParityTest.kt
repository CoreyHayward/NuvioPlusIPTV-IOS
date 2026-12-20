/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.sports.*
import com.nuvio.app.features.livetv.ui.*
import kotlin.test.*

class AdvancedParityTest {
    @Test fun constrainedTiersUseSqliteFromColdStart() {
        val policy = com.nuvio.app.features.livetv.data.GuideDemand
        fun mib(count: Int) = count.toLong() shl 20
        assertTrue(policy.constrained(false, mib(1669), mib(384)))
        assertTrue(policy.constrained(false, mib(6144), mib(192)))
        assertTrue(policy.constrained(true, mib(4096), mib(512)))
        assertFalse(policy.constrained(false, mib(8192), mib(512)))
        assertFalse(policy.constrained(false, 0, 0))
    }

    @Test fun gameSelectionIsBoundedAndSpoilerSafe() {
        val pins = listOf("a", "b", "c", "d").fold(ScorePins()) { p, id -> p.toggle(7, id) }
        val settings = SportsSettings(showInSidebar = true, hideScores = false)
        assertEquals(listOf("b", "c", "d"), pins.visible(7, settings))
        assertEquals(listOf("b", "d"), pins.toggle(7, "c").visible(7, settings))
        assertTrue(pins.visible(8, settings).isEmpty())
        assertTrue(pins.visible(7, settings.copy(hideScores = true)).isEmpty())
        assertTrue(pins.visible(7, settings.copy(pinnedScores = false)).isEmpty())
        assertEquals(listOf("e"), pins.toggle(8, "e").ids)
    }

    @Test fun scoreOptionsPreserveAbsentAndExplicitValues() {
        val settings = SportsSettings.fromJson(editSportsSettingsJson("""{"cornerCard":false}""") { it.copy(pinnedScores = true) })
        assertEquals(false, settings.cornerCard)
        assertEquals(true, settings.pinnedScores)
        assertNull(SportsSettings.fromJson(SportsSettings().toJson()).pinnedScores)
    }

    @Test fun navidromeExcludesShortAndUnknownTracksAndCapsThreshold() {
        fun eligible(duration: Long, heard: Long) =
            com.nuvio.app.features.livetv.media.eligibleForScrobble(duration, heard)
        assertFalse(eligible(-1, 240_000))
        assertFalse(eligible(29_999, 29_999))
        assertFalse(eligible(60_000, 29_999))
        assertTrue(eligible(60_000, 30_000))
        assertTrue(eligible(600_000, 240_000))
    }

    @Test fun panelOnlyOpensVisibleShortcutsAndPreservesDisabledOnes() {
        val settings = LiveTvSettings(panelRowLists = "1|hidden\n1|news\n1|news\n0|films\n1|sports",
            panelRowLast = "sports", panelRowOpens = "last")
        val allowed = setOf("news", "sports", "films")
        assertEquals(listOf("news", "sports"), com.nuvio.app.features.livetv.model.panelShortcuts(settings, allowed))
        assertEquals("sports", com.nuvio.app.features.livetv.model.openingShortcut(settings, allowed))
        assertEquals("news", com.nuvio.app.features.livetv.model.openingShortcut(settings.copy(panelRowOpens = "first"), allowed))
        assertEquals("news", com.nuvio.app.features.livetv.model.openingShortcut(settings, setOf("news")))
        val lists = com.nuvio.app.features.livetv.model.PanelRowLists
        val disabled = lists.setShown(settings, false)
        assertNull(com.nuvio.app.features.livetv.model.openingShortcut(disabled, allowed))
        assertEquals(lists.parse(settings), lists.parse(lists.setShown(disabled, true)))
    }

    @Test fun defaultsRespectOriginAndAvailability() {
        val settings = LiveTvSettings(showInSidebar = true, onDemandEnabled = true, searchStartGuide = "catalog",
            searchStartOnDemand = "live", searchOrder = "catalog,ondemand,live")
        assertEquals(listOf(LiveTvSearchSource.CATALOG), liveTvSearchSources(settings, LiveTvSearchOrigin.GUIDE))
        assertEquals(listOf(LiveTvSearchSource.LIVE), liveTvSearchSources(settings, LiveTvSearchOrigin.ON_DEMAND))
        assertFalse(LiveTvSearchSource.LIVE in liveTvSearchSources(settings.copy(showInSidebar = false), LiveTvSearchOrigin.ON_DEMAND))
        assertEquals(3, liveTvSearchSources(settings.copy(searchStartGuide = "everything"), LiveTvSearchOrigin.GUIDE).size)
    }
}
