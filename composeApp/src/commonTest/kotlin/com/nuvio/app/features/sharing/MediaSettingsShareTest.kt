package com.nuvio.app.features.sharing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class MediaSettingsShareTest {
    private val shorts = "${MediaSettingsShare.NUTUBE}/hide_shorts"
    private val channels = "${MediaSettingsShare.NUTUBE}/hidden_channels"
    private val on = SharingValue.encode(true)
    private val off = SharingValue.encode(false)

    private fun saved(value: JsonElement, forAll: Boolean = false): JsonElement =
        JsonObject(mapOf("t" to JsonPrimitive("str"), "v" to JsonPrimitive(MediaSettingsShare.entry(value, forAll))))

    private fun merge(base: Map<String, JsonElement>?, local: Map<String, JsonElement>, remote: Map<String, JsonElement>): Map<String, JsonElement> =
        remote.toMutableMap().also { MediaSettingsShare.mergeFirstTime(it, base?.let(::JsonObject), JsonObject(local), JsonObject(remote)) }

    @Test fun readsATvsEntry() {
        val tv = """{"version":1,"scope":"THIS_PROFILE","value":{"t":"b","v":true}}"""
        assertEquals(on, MediaSettingsShare.value(shorts, tv))
        assertEquals(tv, MediaSettingsShare.entry(on, false))
        assertNull(MediaSettingsShare.value(shorts, """{"version":1,"scope":"THIS_PROFILE","value":null}"""))
        assertNull(MediaSettingsShare.value(shorts, """{"version":1,"value":{"t":"i","v":1}}"""))
        assertNull(MediaSettingsShare.value("${MediaSettingsShare.MUSIC}/playback_speed", MediaSettingsShare.entry(SharingValue.encode(9f), false)))
    }

    @Test fun onlyTheCommonSettingsCross() {
        assertTrue(MediaSettingsShare.isWire("settings_share_v1_tv_p2/media:nutube/hide_shorts"))
        assertTrue(MediaSettingsShare.isWire("settings_share_v1_tv_shared/media:music/autoplay"))
        assertFalse(MediaSettingsShare.isWire("settings_share_v1_tv_p2/media:nutube/poster_columns"))
        assertFalse(MediaSettingsShare.isWire("settings_share_v1_mobile_p2/media:nutube/hide_shorts"))
    }

    @Test fun theSideThatChangedWins() {
        assertEquals(MediaSettingsShare.Step.Leave, MediaSettingsShare.settle(shorts, on, on, null))
        assertEquals(MediaSettingsShare.Step.Give(on), MediaSettingsShare.settle(shorts, on, null, null))
        assertEquals(MediaSettingsShare.Step.Take(on), MediaSettingsShare.settle(shorts, null, on, null))
        assertEquals(MediaSettingsShare.Step.Give(on), MediaSettingsShare.settle(shorts, on, off, off))
        assertEquals(MediaSettingsShare.Step.Take(off), MediaSettingsShare.settle(shorts, on, off, on))
        assertEquals(MediaSettingsShare.Step.Take(off), MediaSettingsShare.settle(shorts, on, off, null))
    }

    @Test fun hiddenChannelsOfBothAreKeptTheFirstTime() {
        val phone = SharingValue.encode(setOf("a|A", "b|B"))
        val tv = SharingValue.encode(setOf("b|B renamed", "c|C"))
        val both = SharingValue.encode(setOf("a|A", "b|B renamed", "c|C"))
        assertEquals(MediaSettingsShare.Step.Both(both), MediaSettingsShare.settle(channels, phone, tv, null))
        val key = MediaSettingsShare.wire(channels, 1)
        for (base in listOf(null, emptyMap<String, JsonElement>()))
            assertEquals(mapOf(key to saved(both)), merge(base, mapOf(key to saved(phone)), mapOf(key to saved(tv))))
        // Afterwards the usual combining decides.
        assertEquals(mapOf(key to saved(tv)), merge(mapOf(key to saved(tv)), mapOf(key to saved(phone)), mapOf(key to saved(tv))))
    }

    @Test fun firstTimeTheTvsChoiceStaysAndMissingOnesAreAdded() {
        val key = MediaSettingsShare.wire(shorts, 1)
        assertEquals(mapOf(key to saved(off)), merge(emptyMap(), mapOf(key to saved(on)), mapOf(key to saved(off))))
        assertEquals(mapOf(key to saved(on)), merge(null, mapOf(key to saved(on)), emptyMap()))
    }

    @Test fun aChoiceForAllProfilesIsNotSplitUp() {
        val all = MediaSettingsShare.sharedWire(channels)
        val local = mapOf(
            MediaSettingsShare.wire(channels, 1) to saved(SharingValue.encode(setOf("a|A"))),
            MediaSettingsShare.wire(channels, 2) to saved(SharingValue.encode(setOf("b|B"))),
        )
        val merged = merge(emptyMap(), local, mapOf(all to saved(SharingValue.encode(setOf("c|C")), true)))
        assertEquals(mapOf(all to saved(SharingValue.encode(setOf("a|A", "b|B", "c|C")), true)), merged)
    }
}
