/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.app.features.updater

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.settings.UpdateChannelSettingsRow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w400dp-h800dp-mdpi")
class UpdateChannelDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyConfirmationEnablesTestBuilds() {
        AndroidAppUpdaterPlatform.initialize(RuntimeEnvironment.getApplication())
        val preferences = UpdatePreferences.shared
        preferences.setChannel(UpdateChannel.STABLE)
        compose.setContent { NuvioTheme { UpdateChannelSettingsRow(isTablet = false) } }

        fun tap(text: String) {
            compose.onNodeWithText(text).performClick()
            compose.waitForIdle()
        }

        tap("Update channel")
        tap("Beta")
        compose.onNodeWithText("Switch to Beta?").assertIsDisplayed()
        assertEquals(UpdateChannel.STABLE, preferences.channel.value)
        tap("Cancel")
        assertEquals(UpdateChannel.STABLE, preferences.channel.value)
        tap("Update channel")
        tap("Beta")
        tap("Switch to Beta")
        assertEquals(UpdateChannel.BETA, UpdatePreferences().channel.value)
        tap("Update channel")
        tap("Stable")
        assertEquals(UpdateChannel.STABLE, UpdatePreferences().channel.value)
    }
}
