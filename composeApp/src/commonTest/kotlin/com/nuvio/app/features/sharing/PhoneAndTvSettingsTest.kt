package com.nuvio.app.features.sharing

import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import com.nuvio.app.features.livetv.sync.SyncParts
import com.nuvio.app.features.livetv.sync.SyncPart
import com.nuvio.app.features.livetv.data.MobileSetupSettings
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvPreferencesStore
import com.nuvio.app.features.livetv.data.PrefValue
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
        for (id in listOf("live/compact_rows", "live/phone_channel_names", "live/phone_channel_numbers"))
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

    @Test fun allProfilesListsMergeWithoutOverwritingEitherDevice() {
        val favorite = field("live/favorites")
        install(SharingRules().withScope(favorite, 1, SharingScope.ALL_PROFILES))
        val wire = SharingTransfer.wire(favorite, 1)
        assertEquals("settings_share_v1_tv_shared/live/favorites", wire)
        val phone = setup(wire to SharingTransfer.entry(favorite, 1, SharingValue.encode("""["phone"]""")))
        val tv = setup(wire to SharingTransfer.entry(favorite, 1, SharingValue.encode("""["tv"]""")))
        val out = LiveTvDriveSync.merge(null, phone, tv, false, emptySet())
        val incoming = assertNotNull(SharingTransfer.incoming(wire, out.getValue(wire)))
        assertEquals(SharingValue.encode("""["tv","phone"]"""), incoming.value)
        assertEquals(incoming.value, out["favorites_all"])
    }

    @Test fun missingWireIsNotAnExplicitDeletionAndDisabledSharingIsKeptLocal() {
        install()
        val existing = setup(FAVORITES to shared("""["tv"]"""))
        assertEquals(existing[FAVORITES], LiveTvDriveSync.merge(existing, setup(), existing, false, emptySet())[FAVORITES])
        val favorite = field("live/favorites")
        install(SharingRules().withSync(favorite, 1, false))
        assertEquals(SyncParts.partOf("favorites"), SyncParts.partOf(FAVORITES))
        assertNull(SharingTransfer.incoming(FAVORITES, existing.getValue(FAVORITES)))
        assertTrue(SyncParts.strip(existing).isEmpty())
        assertEquals(existing, SyncParts.keep(setup(), existing))
    }

    @Test fun explicitPlaylistDeletionDoesNotRemoveOtherDevicesFavorites() {
        install()
        val deleted = "11111111-1111-1111-1111-111111111111"
        val other = "22222222-2222-2222-2222-222222222222"
        val mine = "$deleted|tv|one"
        val theirs = "$other|tv|two"
        val list = """["$mine","$theirs"]"""
        val phone = LiveTvPreferencesStore().apply { installPersistence({ null }, {}) }
        phone.editImported { preferences ->
            for (key in listOf("favorites", "favorites_p2", "favorites_all"))
                preferences[key] = PrefValue.Str(list)
        }
        assertEquals(0, phone.forgetDeletedPlaylists(emptySet()))
        phone.forgetDeletedPlaylists(setOf(deleted))
        for (key in listOf("favorites", "favorites_p2", "favorites_all"))
            assertEquals(PrefValue.Str("""["$theirs"]"""), phone.rawData.value[key], key)
    }

    @Test fun updateTimesSync() {
        install()
        for (key in listOf("playlist_refresh_hours", "epg_refresh_hours")) {
            val phone = setup(key to SharingValue.encode(6)); val saved = setup(key to SharingValue.encode(24))
            assertEquals(phone, SyncParts.strip(phone), key)
            assertEquals(saved, LiveTvDriveSync.merge(setup("x" to on), phone, saved, false, emptySet()), key)
            assertEquals(saved, LiveTvDriveSync.merge(null, phone, saved, true, emptySet()), key)
        }
    }

    @Test fun clockGroupsHeadingsEpisodeNumbersAndSearchCross() {
        install()
        for (key in FORMER_LOOKS) {
            val field = field("live/$key")
            val local = setup(key to on)
            val saved = setup(key to off)
            assertEquals(SyncPart.BEHAVIOR, SyncParts.partOf(key), key)
            assertEquals(local, SyncParts.strip(local), key)
            assertTrue("_tv_" in SharingTransfer.wire(field, 1), key)
            assertFalse(MobileSetupSettings.isLocalLayout(key, LiveTvPreferences.settingDefaults), key)
            // The saved account wins on first contact, including when local would normally win.
            assertEquals(saved, LiveTvDriveSync.merge(null, local, saved, true, emptySet()), key)
            assertEquals(saved + ("x" to on), LiveTvDriveSync.merge(setup("x" to on), JsonObject(local + ("x" to on)), JsonObject(saved + ("x" to on)), false, emptySet()), key)
            // Normal changes in either direction win after agreeing on a baseline.
            assertEquals(local, LiveTvDriveSync.merge(saved, local, saved, false, emptySet()), key)
            assertEquals(local, LiveTvDriveSync.merge(saved, saved, local, false, emptySet()), key)
            install(SharingRules().withScope(field, 2, SharingScope.THIS_PROFILE))
            assertEquals("settings_share_v1_tv_p2/live/$key", SharingTransfer.wire(field, 2), key)
            install()
        }
        for (key in listOf("show_channel_numbers", "show_channel_logos", "show_posters")) {
            assertTrue(SyncParts.strip(setup(key to on)).isEmpty(), key)
            assertTrue("_mobile_" in SharingTransfer.wire(field("live/$key"), 1), key)
        }
    }

    @Test fun oldLookBaselineIsForgottenOnlyDuringMigration() {
        install()
        for (key in FORMER_LOOKS) {
            val alias = MobileSetupSettings.LAYOUT + key
            val wire = SharingTransfer.wire(field("live/$key"), 1)
            val oldBase = setup(key to off, "${key}_p2" to off, "${key}_all" to off, wire to off, alias to on, "x" to on)
            val migrated = SyncParts.withoutFormerLooks(oldBase, met = false)
            assertEquals(setup(alias to on, "x" to on), migrated, key)
            assertEquals(oldBase, SyncParts.withoutFormerLooks(oldBase, met = true), key)
            for (raw in listOf(key, "${key}_p2", "${key}_all")) {
                val before = setup(raw to off, alias to on, "x" to on)
                val phone = setup(raw to on, alias to on, "x" to on)
                val firstBase = SyncParts.withoutFormerLooks(before, met = false)
                assertEquals(before, LiveTvDriveSync.merge(firstBase, phone, before, false, emptySet()), raw)
                assertEquals(phone, LiveTvDriveSync.merge(before, phone, before, false, emptySet()), raw)
            }
        }
    }

    private companion object {
        const val FAVORITES = "settings_share_v1_tv_p1/live/favorites"
        val FORMER_LOOKS = listOf("clock_24h", "show_favorites_group", "show_recent_group", "show_all_group",
            "group_playlist_headings", "show_episode_numbers", "show_in_search")
    }
}
