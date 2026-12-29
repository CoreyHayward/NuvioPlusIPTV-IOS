package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class XtreamBackupHostsSyncTest {
    private val hosts = listOf("https://backup.example")
    private val login = PlaylistSource(
        id = "account", name = "Provider", url = "",
        xtreamServer = "https://provider.example", xtreamUsername = "fixture", xtreamPassword = "test"
    )

    private fun encode(source: PlaylistSource) = LiveTvCodec.encodePlaylists(listOf(source))
    private fun setup(value: List<String>?) = LiveTvBackup.exportForSync(
        mapOf(LiveTvKeys.playlists to PrefValue.Str(encode(login.copy(xtreamBackupHosts = value))))
    )
    private fun imported(here: PlaylistSource, incoming: List<String>?) = LiveTvCodec.decodePlaylists(
        LiveTvBackup.importInto(mapOf(LiveTvKeys.playlists to PrefValue.Str(encode(here))), setup(incoming)).data.str(LiveTvKeys.playlists)
    ).single().xtreamBackupHosts
    private fun merged(base: List<String>?, here: List<String>?, saved: List<String>?) = LiveTvCodec.decodePlaylists(
        LiveTvBackup.valueOf(LiveTvDriveSync.merge(setup(base), setup(here), setup(saved), false, emptySet()), LiveTvKeys.playlists)
    ).single().xtreamBackupHosts

    @Test
    fun aDeviceKeepsTheServersItReceives() {
        assertEquals(hosts, imported(login, hosts))
        assertEquals(hosts, merged(base = hosts, here = null, saved = hosts))
    }

    @Test
    fun serversMissingFromAnOlderAppsCopyStay() {
        val here = login.copy(xtreamBackupHosts = hosts)
        assertEquals(hosts, imported(here, null))
        assertNull(imported(here.copy(xtreamPassword = "other"), null))
        assertEquals(hosts, merged(base = hosts, here = hosts, saved = null))
    }

    @Test
    fun clearingThemClearsThemEverywhere() {
        assertEquals(emptyList(), imported(login.copy(xtreamBackupHosts = hosts), emptyList()))
        assertEquals(emptyList(), merged(base = hosts, here = emptyList(), saved = hosts))
        assertEquals(emptyList(), merged(base = hosts, here = hosts, saved = emptyList()))
    }
}
