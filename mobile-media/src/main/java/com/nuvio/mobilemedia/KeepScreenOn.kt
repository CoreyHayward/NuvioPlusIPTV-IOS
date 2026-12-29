/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.media3.common.Player

private fun Player.playsOrLoads(): Boolean =
    playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)

/**
 * True while [player] plays or loads a video, so the phone's screen has to stay on. False once it's paused, over or
 * failed: the screen then turns off after the phone's own time again.
 */
@Composable
internal fun rememberKeepScreenOn(player: Player): State<Boolean> {
    val on = remember(player) { mutableStateOf(player.playsOrLoads()) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                on.value = player.playsOrLoads()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                on.value = player.playsOrLoads()
            }
        }
        player.addListener(listener)
        on.value = player.playsOrLoads()
        onDispose { player.removeListener(listener) }
    }
    return on
}
