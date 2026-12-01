package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvPreferencesSnapshot
import platform.Foundation.NSUserDefaults

/** Persists Live TV's shared and per-device settings on iOS. */
internal object LiveTvPreferencesIos {
    private const val PREFERENCES_KEY = "livetv_preferences_v1"
    private const val DEVICE_PREFERENCES_KEY = "livetv_device_preferences_v1"

    private var installed = false

    fun initialize() {
        if (installed) return
        installed = true
        val defaults = NSUserDefaults.standardUserDefaults
        LiveTvPreferences.installPersistence(
            load = { LiveTvPreferencesSnapshot.decode(defaults.stringForKey(PREFERENCES_KEY)) },
            save = { defaults.setObject(LiveTvPreferencesSnapshot.encode(it), forKey = PREFERENCES_KEY) },
            loadDevice = { LiveTvPreferencesSnapshot.decode(defaults.stringForKey(DEVICE_PREFERENCES_KEY)) },
            saveDevice = { defaults.setObject(LiveTvPreferencesSnapshot.encode(it), forKey = DEVICE_PREFERENCES_KEY) },
        )
    }
}
