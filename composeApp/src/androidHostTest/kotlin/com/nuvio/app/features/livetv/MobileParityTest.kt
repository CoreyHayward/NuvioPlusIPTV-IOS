/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.LiveTvCodec
import com.nuvio.app.features.livetv.data.browsingChannels
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.ui.guideRowWindow
import kotlin.test.*

class MobileParityTest {
    @Test fun sportsOnlySurvivesBackupWithoutChangingLineupOrder() {
        val public = PlaylistSource("1", "A", "https://example.org/1")
        val sports = public.copy(id = "2", sportsOnly = true)
        val encoded = LiveTvCodec.encodePlaylists(listOf(public, sports))
        val restored = LiveTvCodec.decodePlaylists(encoded)
        assertEquals(listOf(false, true), restored.map { it.sportsOnly })
        val channels = listOf("1", "2", "1").mapIndexed { i, id ->
            LiveChannel("$i", id, "", "Channel $i", null, null, null, "G", "Group", i, "")
        }
        assertSame(channels, browsingChannels(channels, emptySet()))
        assertEquals(listOf("0", "2"), browsingChannels(channels, setOf("2")).map { it.key })
        assertEquals(3, channels.size)
    }

    @Test fun cleanupLeavesRealNamesAlone() {
        val cleaner = com.nuvio.app.features.livetv.model.ChannelNameCleaner
        assertEquals("Sky Sports", cleaner.clean("|UK| Sky Sports"))
        assertEquals("US Open", cleaner.clean("US Open"))
        assertEquals("France 24", cleaner.clean("France 24"))
    }

    @Test fun missingEventsAreNotGuideCoverage() {
        val channel = LiveChannel("1", "1", "", "Home", null, null, null, "g", "Group", 1, "")
        for (title in listOf("No scheduled events.", "No scheduled event", "No events scheduled")) {
            assertTrue(com.nuvio.app.features.livetv.model.isGuidePlaceholder(
                com.nuvio.app.features.livetv.model.EpgProgram(0, 600_000, title), channel))
        }
    }

    @Test fun sportsDesignAndTvOnlyChoicesSurviveAnEdit() {
        val raw = """{"pinnedScores":false,"cornerCard":false,"logoProvider":"future"}"""
        val edited = com.nuvio.app.features.livetv.sports.editSportsSettingsJson(raw) {
            it.copy(cardDesign = "split", hideScores = true)
        }
        val changed = com.nuvio.app.features.livetv.sports.SportsSettings.fromJson(edited)
        assertEquals("split", changed.cardDesign)
        val json = com.nuvio.app.features.livetv.data.liveTvJson.parseToJsonElement(edited) as kotlinx.serialization.json.JsonObject
        assertEquals(kotlinx.serialization.json.JsonPrimitive(false), json["pinnedScores"])
        assertEquals(kotlinx.serialization.json.JsonPrimitive(false), json["cornerCard"])
        assertEquals(kotlinx.serialization.json.JsonPrimitive("future"), json["logoProvider"])
        assertFalse("tsdbKey" in json)
    }

    @Test fun guideBoundsAtStartEndAndAfterGroupChange() {
        assertTrue(guideRowWindow(0, 8, 0).isEmpty())
        for (i in 0 until 34935 step 7) {
            val range = guideRowWindow(i, i + 14, 34935)
            assertTrue(i in range && minOf(i + 14, 34934) in range)
            assertTrue(range.first >= 0 && range.last < 34935 && range.count() <= 48)
        }
        assertEquals(0..2, guideRowWindow(600, 612, 3))
    }
}
