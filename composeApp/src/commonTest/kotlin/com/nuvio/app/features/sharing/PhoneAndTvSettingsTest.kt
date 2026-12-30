package com.nuvio.app.features.sharing

import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import com.nuvio.app.features.livetv.sync.SyncParts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What you watch and how it works is one choice for phones and TVs; how it looks is each one's own. */
class PhoneAndTvSettingsTest {
    private val on = SharingValue.encode(true)
    private val off = SharingValue.encode(false)
    private fun setup(vararg entries: Pair<String, JsonElement>) = JsonObject(entries.toMap())
    private fun field(id: String) = SharingCatalog.byId.getValue(id)
    private fun install(rules: SharingRules = SharingRules()) = SharingPolicy.install(rules.encode()) { true }

    @Test fun looksNeverCross() {
        install()
        for (key in listOf("compact_rows", "compact_rows_p2", "compact_rows_all", "modern_flags", "modern_guide_favorite_badge",
            "two_line_program_titles", "show_channel_logos", "side_menu_order", "show_program_times")) {
            assertTrue(SyncParts.strip(setup(key to on)).isEmpty(), key)
            // The TV's value stays in the setup, whatever the phone has.
            assertEquals(setup(key to off), SyncParts.keep(setup(key to on), setup(key to off)), key)
        }
        assertEquals(1, SyncParts.strip(setup("mobile_setting_v1_layout_compact_rows" to on)).size)
    }

    @Test fun howItWorksCrosses() {
        install()
        for (key in listOf("open_group", "channel_sort", "auto_backup_channel", "clean_channel_names", "show_quality_badges", "sports_in_sidebar"))
            assertEquals(setup(key to on), SyncParts.strip(setup(key to on)), key)
        // Each device's own unless someone shares them.
        for (key in listOf("buffer_size", "auto_play_last", "music_enabled")) assertTrue(SyncParts.strip(setup(key to on)).isEmpty(), key)
        install(SharingRules().withSync(field("live/buffer_size"), 1, true))
        assertEquals(1, SyncParts.strip(setup("buffer_size" to SharingValue.encode("large"))).size)
    }

    @Test fun whoItIsForReachesTheTv() {
        val group = field("live/open_group")
        install(SharingRules().withScope(group, 2, SharingScope.THIS_PROFILE))
        assertEquals("settings_share_v1_tv_shared/live/open_group", SharingTransfer.wire(group, 1))
        assertEquals("settings_share_v1_tv_p2/live/open_group", SharingTransfer.wire(group, 2))
        for (id in listOf("live/compact_rows", "live/phone_channel_names", "live/sports#phoneGoalPopups"))
            assertTrue("_mobile_" in SharingTransfer.wire(field(id), 1), id)
    }

    @Test fun theTvsOwnEntriesAreRead() {
        install()
        val saved = JsonObject(mapOf("t" to JsonPrimitive("str"), "v" to JsonPrimitive(
            """{"version":1,"scope":"THIS_PROFILE","value":{"t":"str","v":"FAVORITES"}}""")))
        val key = "settings_share_v1_tv_p2/live/open_group"
        val read = assertNotNull(SharingTransfer.incoming(key, saved))
        assertEquals(2, read.profile); assertEquals(SharingScope.THIS_PROFILE, read.scope)
        assertEquals(SharingValue.encode("FAVORITES"), read.value)
        assertEquals(setup(key to saved), SyncParts.strip(setup(key to saved)))
        // How a TV looks, and what older phones sent each other for a setting now shared with TVs.
        assertNull(SharingTransfer.incoming("settings_share_v1_tv_p2/live/compact_rows", saved))
        assertNull(SharingTransfer.incoming("settings_share_v1_mobile_p2/live/open_group", saved))
        assertNotNull(SharingTransfer.incoming("settings_share_v1_mobile_p2/live/open_group", saved, force = true))
        assertFalse(SharingTransfer.isTvWire("settings_share_v1_tv_p2/media:nutube/hide_shorts"))
    }

    @Test fun theFirstTimeTheTvsChoiceStays() {
        install()
        for (key in listOf("open_group", "settings_share_v1_tv_shared/live/open_group")) {
            val phone = setup(key to SharingValue.encode("LAST")); val tv = setup(key to SharingValue.encode("FAVORITES"))
            assertEquals(tv, LiveTvDriveSync.merge(setup("x" to on), JsonObject(phone + ("x" to on)), JsonObject(tv + ("x" to on)), false, emptySet()).let { JsonObject(it - "x") })
            // Later, the side that changed it wins.
            assertEquals(phone, LiveTvDriveSync.merge(tv, phone, tv, false, emptySet()))
        }
    }

    private fun shared(list: String) = JsonObject(mapOf("t" to JsonPrimitive("str"), "v" to JsonPrimitive(
        """{"version":1,"scope":"THIS_PROFILE","value":{"t":"str","v":${JsonPrimitive(list)}}}""")))
    private fun merged(base: JsonObject?, phone: JsonObject, saved: JsonObject): Any? {
        val out = LiveTvDriveSync.merge(base, phone, saved, false, emptySet())
        val value = assertNotNull(SharingTransfer.incoming(FAVORITES, out.getValue(FAVORITES))).value
        assertEquals(value, out["favorites_p1"])
        return value
    }

    @Test fun favoritesOfBothAreKept() {
        install()
        val plain = setup("favorites" to SharingValue.encode("""["a","b"]"""))
        // Only one side picked who they are for, whichever it is; synced before or not.
        for (base in listOf(null, plain)) {
            assertEquals(SharingValue.encode("""["a","b","c"]"""), merged(base, setup(FAVORITES to shared("""["b","c"]""")), plain))
            assertEquals(SharingValue.encode("""["b","c","a"]"""), merged(base, plain, setup(FAVORITES to shared("""["b","c"]"""))))
        }
        // Later: what each side added stays, what one removed goes.
        val base = setup(FAVORITES to shared("""["a","b"]"""))
        assertEquals(SharingValue.encode("""["a","tv","phone"]"""),
            merged(base, setup(FAVORITES to shared("""["a","phone"]""")), setup(FAVORITES to shared("""["a","b","tv"]"""))))
    }

    @Test fun updateTimesSync() {
        install()
        for (key in listOf("playlist_refresh_hours", "epg_refresh_hours")) {
            val phone = setup(key to SharingValue.encode(6)); val saved = setup(key to SharingValue.encode(24))
            assertEquals(phone, SyncParts.strip(phone), key)
            assertEquals(saved, LiveTvDriveSync.merge(setup("x" to on), phone, saved, false, emptySet()), key)
        }
    }

    private companion object { const val FAVORITES = "settings_share_v1_tv_p1/live/favorites" }
}
