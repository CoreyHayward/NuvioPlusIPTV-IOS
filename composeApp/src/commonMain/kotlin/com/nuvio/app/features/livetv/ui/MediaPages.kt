/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

    /**
     * Draws NuTube or Music. [inline]: the layout to fill as a page above the menu bar (the bar stays visible), or
     * null to open it over everything with a back arrow.
     */
    var content: (@Composable (videos: Boolean, profile: Int, close: () -> Unit, inline: Modifier?) -> Unit)? = null

    /** True while the menu-bar screen is showing the open page itself, so [MediaPagesHost] leaves it alone. */
    internal var hostedInline by mutableStateOf(false)
    val available get() = content != null

    /** Where the phone's own music page opens when Music › Local sends you there (navidrome, webdav, queues); read once. */
    var localStart: String? = null
    /** The page's ⚙ list (NuTube or Music) for Settings › NuTube / Settings › Music, so both places match. */
    var options: (@Composable (videos: Boolean, profile: Int) -> Unit)? = null
    /** NuTube's or Music's Google sign-in on its own, for first-time setup; null where it isn't built in. */
    var signIn: (@Composable (videos: Boolean, profile: Int) -> Unit)? = null
    var videosAvailable = false
    /** Sync changed whether Home shows the NuTube row: draw it again. */
    var homeRowChanged: (() -> Unit)? = null
    var continueVideos: (@Composable () -> Unit)? = null
    /**
     * The music bar shown above the menu bar on every page while a song is loaded (Android). Draws into the given
     * modifier's spot and returns true while it's on screen; its own Now Playing opens the Music page when needed.
     */
    var musicBar: (@Composable (Modifier) -> Boolean)? = null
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
    if (MediaPages.hostedInline) return
    val allowed = if (which == MediaPages.VIDEOS) MediaPages.videosAvailable && settings.videosEnabled
    else MediaPages.available && settings.musicEnabled
    if (!allowed) return
    MediaPages.content?.invoke(which == MediaPages.VIDEOS, profile, { MediaPages.close() }, null)
}

/**
 * NuTube or Music as a page of the menu-bar screen: drawn in [modifier]'s room, under the menu bar, so the bar stays
 * on screen like it does for Library or Live TV. Only while that screen is the one showing.
 */
@Composable
internal fun MediaPagesInline(modifier: Modifier) {
    val showing by MediaPages.showing.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val which = showing
    val allowed = which != null && (if (which == MediaPages.VIDEOS) MediaPages.videosAvailable && settings.videosEnabled
        else MediaPages.available && settings.musicEnabled)
    DisposableEffect(allowed) {
        MediaPages.hostedInline = allowed
        onDispose { MediaPages.hostedInline = false }
    }
    if (!allowed) return
    MediaPages.content?.invoke(which == MediaPages.VIDEOS, profile, { MediaPages.close() }, modifier)
}
