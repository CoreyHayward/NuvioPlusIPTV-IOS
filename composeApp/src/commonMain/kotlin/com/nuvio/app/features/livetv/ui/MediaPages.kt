/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable

/** Installed by Android at startup. Never retain an Activity in the renderer. */
internal object MediaPages {
    var content: (@Composable (videos: Boolean, profile: Int, close: () -> Unit) -> Unit)? = null
    val available get() = content != null
    var videosAvailable = false
    var continueVideos: (@Composable () -> Unit)? = null
    var forget: ((Int) -> Unit)? = null
}
