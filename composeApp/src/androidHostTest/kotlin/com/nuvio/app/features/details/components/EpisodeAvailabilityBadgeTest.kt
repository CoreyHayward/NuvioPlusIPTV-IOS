/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.app.features.details.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.nuvio.app.features.details.MetaVideo
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EpisodeAvailabilityBadgeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun futureBadgeExpiresWhileDetailsStayOpenAndProviderBlockRemains() {
        val release = Instant.now().plusSeconds(60).toString()
        val next = MetaVideo(id = "1", title = "Episode", released = release)
        compose.setContent {
            Column {
                EpisodeAvailabilityBadge(next, Modifier.testTag("timed"))
                EpisodeAvailabilityBadge(next.copy(available = false), Modifier.testTag("blocked"))
                EpisodeAvailabilityBadge(next.copy(released = null), Modifier.testTag("unknown"))
                EpisodeAvailabilityBadge(next.copy(released = LocalDate.now().minusDays(1).toString()), Modifier.testTag("past"))
            }
        }

        compose.onNodeWithTag("timed").assertExists()
        compose.onNodeWithTag("blocked").assertExists()
        compose.onNodeWithTag("unknown").assertDoesNotExist()
        compose.onNodeWithTag("past").assertDoesNotExist()

        compose.mainClock.advanceTimeBy(61_000)
        compose.onNodeWithTag("timed").assertDoesNotExist()
        compose.onNodeWithTag("blocked").assertExists()
    }
}
