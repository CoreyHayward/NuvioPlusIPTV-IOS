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
        // Between phones only.
        assertTrue(MediaSettingsShare.isWire("settings_share_v1_phone_p2/media:nutube/poster_columns"))
        assertFalse(MediaSettingsShare.isWire("settings_share_v1_phone_p2/media:nutube/hide_shorts"))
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

    @Test fun aSettingJustMadeOneProfilesOwnStaysThatWay() {
        val all = MediaSettingsShare.sharedWire(shorts)
        val mine = MediaSettingsShare.wire(shorts, 1)
        val base = mapOf(all to saved(off, true))
        val out = (base + (mine to saved(on))).toMutableMap()
        MediaSettingsShare.mergeFirstTime(out, JsonObject(base), JsonObject(base + (mine to saved(on))), JsonObject(base))
        assertEquals(base + (mine to saved(on)), out.toMap())
    }

    /** A phone with two profiles; [setup] is what its sync carries. */
    private inner class Phone(val setup: MutableMap<String, String>) {
        val own = HashMap<Pair<String, Int>, JsonElement>()
        val notes = HashMap<String, String>()
        var rules = SharingRules()
        fun run(): Phone {
            // Each run starts the next while something changes, as on the phone.
            repeat(3) {
                val plan = MediaSettingsShare.plan(listOf(1, 2), rules, setup, notes) { f, p -> own[f to p] }
                own.putAll(plan.own)
                plan.setup.forEach { (k, v) -> if (v == null) setup.remove(k) else setup[k] = v }
                plan.notes.forEach { (k, v) -> if (v == null) notes.remove(k) else notes[k] = v }
                rules = plan.rules
                if (it == 2) assertTrue(plan.own.isEmpty() && plan.setup.isEmpty() && plan.notes.isEmpty(), "not settled: ${plan.own} ${plan.setup} ${plan.notes}")
            }
            return this
        }
        fun scope(field: String, profile: Int, to: SharingScope) {
            val f = SharingCatalog.byId.getValue(field)
            if (to == SharingScope.ALL_PROFILES && profile == 1) own[field to 1]?.let { v -> (1..2).forEach { if ("$field@$it" !in rules.individual) own[field to it] = v } }
            rules = AccountSwitches.chooseScope(rules, f, profile, to, joining = to == SharingScope.ALL_PROFILES && profile != 1)
        }
        fun sync(field: String, profile: Int, on: Boolean) {
            rules = AccountSwitches.choose(rules, SharingCatalog.byId.getValue(field), profile, on)
        }
        operator fun get(profile: Int, field: String = shorts) = own[field to profile]
        operator fun set(profile: Int, value: JsonElement) { own[shorts to profile] = value }
        fun scopeOf(profile: Int) = rules.scope(SharingCatalog.byId.getValue(shorts), profile)
    }

    @Test fun eachProfileKeepsItsOwnUntilToldOtherwise() {
        val setup = HashMap<String, String>()
        val a = Phone(setup); val b = Phone(setup)
        a[1] = on; a[2] = off
        a.run(); b.run()
        assertEquals(on, b[1]); assertEquals(off, b[2])
        b[1] = off; b.run(); a.run()
        assertEquals(off, a[1]); assertEquals(off, a[2])
    }

    @Test fun allProfilesReachesEveryProfileOnEveryDevice() {
        val setup = HashMap<String, String>()
        val a = Phone(setup); val b = Phone(setup)
        a[1] = on; a[2] = off
        a.run(); b.run()
        a.scope(shorts, 1, SharingScope.ALL_PROFILES); a.run(); b.run()
        assertEquals(setOf(MediaSettingsShare.sharedWire(shorts)), setup.keys)
        for (phone in listOf(a, b)) for (p in 1..2) { assertEquals(on, phone[p]); assertEquals(SharingScope.ALL_PROFILES, phone.scopeOf(p)) }
        // Any profile changes it for all of them.
        b[2] = off; b.run(); a.run()
        for (phone in listOf(a, b)) for (p in 1..2) assertEquals(off, phone[p])
        // One profile goes its own way again.
        a.scope(shorts, 2, SharingScope.THIS_PROFILE); a[2] = on; a.run(); b.run()
        for (phone in listOf(a, b)) {
            assertEquals(off, phone[1]); assertEquals(on, phone[2])
            assertEquals(SharingScope.ALL_PROFILES, phone.scopeOf(1)); assertEquals(SharingScope.THIS_PROFILE, phone.scopeOf(2))
        }
        // And joins the others: it takes theirs.
        b.scope(shorts, 2, SharingScope.ALL_PROFILES); b.run(); a.run()
        for (phone in listOf(a, b)) for (p in 1..2) { assertEquals(off, phone[p]); assertEquals(SharingScope.ALL_PROFILES, phone.scopeOf(p)) }
    }

    @Test fun aTvsAllProfilesChoiceIsTakenOver() {
        val setup = hashMapOf(MediaSettingsShare.sharedWire(shorts) to MediaSettingsShare.entry(on, true),
            MediaSettingsShare.wire(shorts, 2) to MediaSettingsShare.entry(off, false))
        val before = HashMap(setup)
        val phone = Phone(setup).run()
        assertEquals(on, phone[1]); assertEquals(off, phone[2])
        assertEquals(SharingScope.ALL_PROFILES, phone.scopeOf(1)); assertEquals(SharingScope.THIS_PROFILE, phone.scopeOf(2))
        assertEquals<Map<String, String>>(before, setup)
    }

    @Test fun onlyThisDeviceStaysHere() {
        val setup = HashMap<String, String>()
        val a = Phone(setup); val b = Phone(setup)
        a[1] = on; a.run(); b.run()
        b.sync(shorts, 1, false); b[1] = off; b.run(); a.run()
        assertEquals(on, a[1])
        a[1] = on; a.run(); b.run()
        assertEquals(off, b[1])
        // Kept here but for all profiles: they still share it on this phone.
        b.scope(shorts, 1, SharingScope.ALL_PROFILES); b.sync(shorts, 1, false); b.run()
        b[2] = on; b.run()
        assertEquals(on, b[1])
        assertEquals(setOf(MediaSettingsShare.wire(shorts, 1)), setup.keys)
    }

    @Test fun switchingSharingOnSendsThisPhonesValue() {
        val quality = "${MediaSettingsShare.NUTUBE}/preferred_height"
        val setup = hashMapOf(MediaSettingsShare.wire(quality, 1) to MediaSettingsShare.entry(SharingValue.encode(1080), false))
        val phone = Phone(setup)
        phone.own[quality to 1] = SharingValue.encode(480)
        phone.run()
        assertEquals(SharingValue.encode(480), phone[1, quality])
        phone.sync(quality, 1, true); phone.run()
        assertEquals(MediaSettingsShare.entry(SharingValue.encode(480), false), setup[MediaSettingsShare.wire(quality, 1)])
        // Switched on by another device: that one's value.
        val other = Phone(setup)
        other.own[quality to 1] = SharingValue.encode(720)
        other.run()
        other.rules = AccountSwitches.receive(other.rules, phone.rules.switches.mapValues { it.value.drop(1) })
        other.run()
        assertEquals(SharingValue.encode(480), other[1, quality])
    }
}
