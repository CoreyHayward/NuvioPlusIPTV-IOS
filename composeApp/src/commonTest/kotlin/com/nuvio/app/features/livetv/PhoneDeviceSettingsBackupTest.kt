package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.*
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import com.nuvio.app.features.livetv.sync.SyncParts
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.*

class PhoneDeviceSettingsBackupTest {
    private fun store() = LiveTvPreferencesStore().apply { installPersistence({ null }, {}) }
    private fun entry(type: String, value: Int) = buildJsonObject { put("t", type); put("v", value) }

    @Test fun localBufferChoicesDoNotUploadOrWakeAutomaticSync() = runTest {
        val phone = store()
        assertFalse(phone.currentSettings().timeshiftEnabled)
        assertFalse(phone.currentSettings().catchupCache)
        val portable = phone.exportForSync()
        var changes = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { phone.changes.collect { changes++ } }
        runCurrent()
        val before = changes
        phone.updateSettings { it.copy(timeshiftEnabled = true, rewindAlways = true, catchupCache = true, timeshiftMinutes = 20) }
        runCurrent()
        assertEquals(before, changes)
        assertEquals(portable, phone.exportForSync())
        assertTrue(phone.currentSettings().timeshiftEnabled)
        assertTrue(phone.currentSettings().catchupCache)
        assertEquals(20, phone.currentSettings().timeshiftMinutes)
    }

    @Test fun tvBufferChoicesNeverOptThePhoneIntoStorageWork() {
        val phone = store()
        val tv = buildJsonObject {
            for (key in listOf("timeshift_enabled", "rewind_always", "catchup_cache"))
                put(key, buildJsonObject { put("t", "b"); put("v", true) })
            put("timeshift_minutes", entry("i", 30))
            put("recording_keep_days", entry("i", 3))
        }
        phone.importFromSync(tv)
        assertFalse(phone.currentSettings().timeshiftEnabled)
        assertFalse(phone.currentSettings().rewindAlways)
        assertFalse(phone.currentSettings().catchupCache)
        for ((key, value) in tv) assertEquals(value, phone.exportForSync()[key])
        phone.updateSettings { it.copy(timeshiftEnabled = true) }
        assertEquals(tv["timeshift_enabled"], phone.exportForSync()["timeshift_enabled"])
    }

    @Test fun explicitFileRestoresPhoneChoicesAndOffDefaultsWithoutReplacingSources() = runTest {
        val source = store()
        source.updateSettings { it.copy(timeshiftEnabled = true, rewindAlways = true, catchupCache = true, timeshiftMinutes = 30) }
        val target = store()
        target.edit { it[LiveTvKeys.playlists] = PrefValue.Str("""[{"id":"local","name":"Local","url":"https://example.test/list.m3u"}]""") }
        val playlist = target.exportForSync()[LiveTvKeys.playlists]
        var reloads = 0
        val file = exportBackupFileText(source, "fixture", "Fixture", 1)
        importBackupFile(file, target) { reloads++ }.getOrThrow()
        assertTrue(target.currentSettings().timeshiftEnabled)
        assertTrue(target.currentSettings().rewindAlways)
        assertTrue(target.currentSettings().catchupCache)
        assertEquals(30, target.currentSettings().timeshiftMinutes)
        assertEquals(playlist, target.exportForSync()[LiveTvKeys.playlists])
        assertEquals(1, reloads)
        importBackupFile(file, target) { reloads++ }.getOrThrow()
        assertEquals(1, reloads)
        importBackupFile(exportBackupFileText(store(), "fixture", "Fixture", 2), target) { reloads++ }.getOrThrow()
        assertFalse(target.currentSettings().timeshiftEnabled)
        assertFalse(target.currentSettings().rewindAlways)
        assertFalse(target.currentSettings().catchupCache)
        assertEquals(playlist, target.exportForSync()[LiveTvKeys.playlists])
        assertEquals(2, reloads)
    }

    @Test fun automaticReconciliationNeverRestoresAnExplicitDeviceSnapshot() {
        val source = store()
        source.updateSettings { it.copy(timeshiftEnabled = true, catchupCache = true, timeshiftMinutes = 30) }
        val backup = source.exportForBackup()
        for (data in listOf(backup, SyncParts.strip(backup),
            LiveTvDriveSync.merge(null, store().exportForSync(), backup, false, emptySet()))) {
            val target = store()
            target.importFromSync(data)
            assertFalse(target.currentSettings().timeshiftEnabled)
            assertFalse(target.currentSettings().catchupCache)
            assertTrue(DeviceLocalSettingsBackup.entries(target.exportForSync()).isEmpty())
        }
        val saved = DeviceLocalSettingsBackup.keepSaved(source.exportForSync(), store().exportForBackup())
        val recovered = store()
        recovered.importFromBackup(saved)
        assertFalse(recovered.currentSettings().timeshiftEnabled)
    }

}
