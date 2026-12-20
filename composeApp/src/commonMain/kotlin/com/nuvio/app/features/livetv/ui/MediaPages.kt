/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Installed by Android at startup. Never retain an Activity in the renderer. */
internal object MediaPages {
    const val VIDEOS = "videos"
    const val MUSIC = "music"

    var content: (@Composable (videos: Boolean, profile: Int, close: () -> Unit) -> Unit)? = null
    val available get() = content != null
    var videosAvailable = false
    var continueVideos: (@Composable () -> Unit)? = null
    var forget: ((Int) -> Unit)? = null

    private val _showing = MutableStateFlow<String?>(null)
    /** NuTube ([VIDEOS]) or Music ([MUSIC]) while one is open, from anywhere in the app. */
    val showing: StateFlow<String?> = _showing.asStateFlow()

    /** The profile the host last saw, so only a real switch closes the open page. */
    internal var hostProfile: Int? = null

    fun open(which: String) { _showing.value = which }
    fun close() { _showing.value = null }
}

/**
 * Draws NuTube or Music over the app while one is open (from the menu bar, More, Live TV or
 * Settings). Put once near the top of the app.
 */
@Composable
internal fun MediaPagesHost() {
    val showing by MediaPages.showing.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    // Closed on a profile switch, like the old page in Live TV.
    LaunchedEffect(profile) {
        if (MediaPages.hostProfile != null && MediaPages.hostProfile != profile) MediaPages.close()
        MediaPages.hostProfile = profile
    }
    val which = showing ?: return
    val allowed = if (which == MediaPages.VIDEOS) MediaPages.videosAvailable && settings.videosEnabled
    else MediaPages.available && settings.musicEnabled
    if (!allowed) return
    MediaPages.content?.invoke(which == MediaPages.VIDEOS, profile) { MediaPages.close() }
}
