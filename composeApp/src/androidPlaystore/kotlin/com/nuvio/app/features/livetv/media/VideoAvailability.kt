/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

internal const val includesVideos = false

internal fun pauseOnlineMusic() = Unit
internal suspend fun clearLinkedMedia(app: android.content.Context, id: Int) = Unit

@androidx.compose.runtime.Composable
internal fun LinkedLifecycle(app: android.content.Context, profile: Int, enabled: Boolean, background: Boolean) = Unit

@androidx.compose.runtime.Composable
internal fun LinkedMedia(
    video: Boolean,
    profile: Int,
    title: String,
    onBack: (() -> Unit)?,
    local: @androidx.compose.runtime.Composable () -> Unit,
) {
    // No online services in this build: the page's heading, then what's on this phone.
    com.nuvio.app.core.ui.NuvioScreenHeader(title = title, includeStatusBarPadding = false, onBack = onBack)
    local()
}

internal fun installContinueVideos() = Unit

internal fun installMediaOptions() = Unit

internal fun installMediaDownloads(app: android.content.Context) = Unit
