package com.nuvio.app.features.updater

import android.app.Application
import android.content.Context
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.MobileSetupSettings
import com.nuvio.app.features.livetv.data.PrefValue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdatePreferencesTest {
    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_updater", Context.MODE_PRIVATE).edit().clear().commit()
        AndroidAppUpdaterPlatform.initialize(context)
    }

    @Test
    fun onlyAnExplicitUpdateChoiceInitializesAnOtherwiseEmptySavedSetup() {
        val marker = MobileSetupSettings.CHOSE_UPDATE_CHANNEL
        LiveTvPreferences.edit { it.remove(marker) }
        val preferences = UpdatePreferences()
        assertNull(LiveTvPreferences.rawData.value[marker])
        preferences.setChannel(UpdateChannel.BETA)
        assertEquals(PrefValue.Bool(true), LiveTvPreferences.rawData.value[marker])
        LiveTvPreferences.edit { it.remove(marker) }
        AppUpdaterPlatform.setUpdateChannel("stable")
        preferences.reloadAfterRestore()
        assertEquals(UpdateChannel.STABLE, preferences.channel.value)
        assertNull(LiveTvPreferences.rawData.value[marker])
    }

    @Test
    fun oldBetaAndRestoredBetaNeedLocalConfirmation() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("nuvio_updater", Context.MODE_PRIVATE)
        prefs.edit().putString("update_channel", "beta").commit()
        val preferences = UpdatePreferences()
        assertEquals(UpdateChannel.STABLE, preferences.channel.value)
        assertEquals("stable", prefs.getString("update_channel", null))
        preferences.setChannel(UpdateChannel.BETA)
        assertEquals(UpdateChannel.BETA, UpdatePreferences().channel.value)
        preferences.setChannel(UpdateChannel.STABLE)
        prefs.edit().putString("update_channel", "beta").commit()
        preferences.reloadAfterRestore()
        assertEquals(UpdateChannel.STABLE, preferences.channel.value)
        assertEquals(UpdateChannel.STABLE, UpdatePreferences().channel.value)
    }

    @Test
    fun changingChannelClearsIgnoredRelease() {
        val preferences = UpdatePreferences()
        AppUpdaterPlatform.setIgnoredTag("1.2.0")
        preferences.setChannel(UpdateChannel.BETA)

        assertNull(AppUpdaterPlatform.getIgnoredTag())
        assertEquals(UpdateChannel.BETA, preferences.channel.value)
        assertEquals(UpdateChannel.BETA, UpdatePreferences().channel.value)
    }

    @Test
    fun initializationAndReselectingChannelPreserveIgnoredRelease() {
        AppUpdaterPlatform.setIgnoredTag("1.2.0")
        val preferences = UpdatePreferences()
        preferences.setChannel(UpdateChannel.STABLE)

        assertEquals("1.2.0", AppUpdaterPlatform.getIgnoredTag())
    }

    @Test
    fun invalidSavedChannelDefaultsToStable() {
        AppUpdaterPlatform.setUpdateChannel("unknown")

        assertEquals(UpdateChannel.STABLE, UpdatePreferences().channel.value)
        assertEquals("stable", AppUpdaterPlatform.getUpdateChannel())
    }
}
