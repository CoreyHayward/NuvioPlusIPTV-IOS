/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app

import android.app.Application
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NuTubeRotationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun phoneToLandscape() = checkRotation(startWide = false)
    @Test fun landscapeToPhone() = checkRotation(startWide = true)

    private fun checkRotation(startWide: Boolean) {
        val wide = mutableStateOf(startWide)
        val open = mutableStateOf(true)
        var tablet = !startWide
        var disposals = 0
        compose.setContent {
            val layout = rememberTabLayout(wide.value, keepNuTubeHost = open.value)
            SideEffect { tablet = layout }
            if (open.value) DisposableEffect(layout) {
                onDispose { disposals++ }
            }
        }
        compose.runOnIdle {
            assertEquals(startWide, tablet)
            wide.value = !startWide
        }
        compose.runOnIdle {
            assertEquals(startWide, tablet)
            assertEquals(0, disposals)
            open.value = false
        }
        compose.runOnIdle {
            assertEquals(!startWide, tablet)
            assertEquals(1, disposals)
            open.value = true
        }
        compose.runOnIdle { assertEquals(!startWide, tablet) }
    }
}
