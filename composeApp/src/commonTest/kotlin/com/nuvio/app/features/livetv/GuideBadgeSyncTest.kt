/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.*
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuideBadgeSyncTest {
    private val key = LiveTvKeys.showQualityBadges
    private val alias = MobileSetupSettings.LAYOUT + key
    private fun bool(value: Boolean) = buildJsonObject { put("t", "b"); put("v", value) }
    private fun phone(saved: Map<String, PrefValue> = emptyMap()) =
        LiveTvPreferencesStore().apply { installPersistence({ saved }, {}) }

    private fun merge(base: JsonObject?, local: JsonObject, remote: JsonObject) =
        LiveTvDriveSync.merge(base, local, remote, localWinsWithoutBase = false, removedHere = emptySet())

    @Test fun freshAndMigratedPhonesDoNotInventAnIndependentBadgeChoice() {
        val fresh = phone()
        assertTrue(fresh.currentSettings().showQualityBadges)
        assertFalse(key in fresh.exportForSync())
        val legacy = phone(mapOf(key to PrefValue.Bool(false)))
        assertFalse(legacy.currentSettings().showQualityBadges)
        assertFalse(alias in legacy.exportForSync())
    }

    @Test fun incomingTvChoiceSurvivesRepeatedImportsAndAnUnrelatedPhoneEdit() {
        for (hasPlaylist in listOf(false, true)) for (enabled in listOf(false, true)) {
            val mobile = phone()
            val old = buildJsonObject {
                put(key, bool(!enabled))
                put(alias, bool(!enabled))
                if (hasPlaylist) put(LiveTvKeys.playlists, buildJsonObject {
                    put("t", "str")
                    put("v", LiveTvCodec.encodePlaylists(listOf(PlaylistSource("a", "Test", "https://example.invalid/list"))))
                })
            }
            mobile.importFromSync(old, applyVpnBackup = false)
            val tv = JsonObject(old + (key to bool(enabled)))
            var base = old
            repeat(3) {
                val received = merge(base, mobile.exportForSync(), tv)
                mobile.importFromSync(received, applyVpnBackup = false)
                assertEquals(enabled, mobile.currentSettings().showQualityBadges)
                mobile.updateSettings { it.copy(showProgramTimes = !it.showProgramTimes) }
                val published = merge(received, mobile.exportForSync(), tv)
                assertEquals(bool(enabled), published[key])
                base = received
            }
        }
    }

    @Test fun previouslyAppliedStaleAliasDoesNotCountAsANewEditButAnExplicitChangeDoes() {
        val previous = buildJsonObject { put(key, bool(true)); put(alias, bool(false)) }
        val mobile = phone(mapOf(key to PrefValue.Bool(false), alias to PrefValue.Bool(false)))
        val healed = merge(previous, mobile.exportForSync(), previous)
        assertEquals(bool(true), healed[key])
        mobile.importFromSync(healed, applyVpnBackup = false)
        mobile.updateSettings { it.copy(showQualityBadges = false) }
        val edited = mobile.exportForSync()
        assertFalse(alias in edited)
        assertEquals(bool(false), merge(healed, edited, previous)[key])
    }

    @Test fun profileAliasesCannotOverrideCanonicalSlotsOrChangeOtherMobileLayoutOptions() {
        val mobile = phone()
        val unrelated = LiveTvKeys.showProgramTimes
        mobile.importFromSync(buildJsonObject {
            put(key, bool(true))
            put(key + "_p2", bool(false))
            put(alias + "_p2", bool(true))
            put(unrelated, bool(true))
            put(MobileSetupSettings.LAYOUT + unrelated, bool(false))
        }, applyVpnBackup = false)
        assertTrue(mobile.currentSettings().showQualityBadges)
        assertEquals(bool(false), mobile.exportForSync()[key + "_p2"])
        assertFalse(mobile.currentSettings().showProgramTimes)
    }
}
