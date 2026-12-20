/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

import com.music.bitchord.data.model.Song

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun Queue(state: MusicPlayerStore.State, select: (Song) -> Unit) {
    val player = MusicPlayer
    val current = state.song
    LazyColumn {
        item {
            if (current == null) Text("Choose a track to start a queue.")
            else {
                Entry(current.title, listOfNotNull(current.artist, state.playbackSource).joinToString(" · "), current.thumbnailUrl) {
                    select(current)
                }
                if (state.durationMs > 0) Slider(state.positionMs.toFloat().coerceIn(0f, state.durationMs.toFloat()),
                    { player.seekTo(it.toLong()) }, valueRange = 0f..state.durationMs.toFloat())
                Strip {
                    Choice("Shuffle", state.shuffle) { player.setShuffle(!state.shuffle) }
                    Choice("Repeat ${state.repeatMode}") { player.cycleRepeat() }
                    Choice("Save queue") { MusicLibrary.importPlaylist(current.title, state.queue) }
                    Choice("Clear upcoming") { player.clearUpcoming(); MusicPartyManager.clearAdditions() }
                }
                Text("Sleep timer")
                Strip { listOf(0, 15, 30, 45, 60, 90).forEach {
                    Choice(if (it == 0) "Off" else "$it min", (state.sleepTimerMinutes ?: 0) == it) {
                        player.setSleepTimer(it.takeIf { value -> value != 0 })
                    }
                } }
            }
        }
        itemsIndexed(state.queue) { i, song ->
            val guest = MusicPartyManager.addedBy(song.videoId)
            val detail = listOfNotNull(if (i == state.index) "Playing" else song.artist, guest?.let { "Added by $it" })
            Entry(song.title, detail.joinToString(" · "), song.thumbnailUrl, { select(song) }) { player.jumpTo(i) }
            if (i > state.index) Choice("Remove") {
                if (player.removeUpcoming(song.videoId)) MusicPartyManager.forgetAddition(song.videoId)
            }
        }
    }
}

/** Google Drive for downloaded songs (opened from Music › Local's ⋯): connect, upload them all, disconnect. */
@Composable
internal fun MusicDrivePage() {
    val context = LocalContext.current.applicationContext
    val drive = MusicDriveUploader
    val cloud by drive.state.collectAsState()
    val clients = library.integrations
    val credentials by clients.drive.collectAsState()
    LaunchedEffect(drive, credentials) { drive.init(context) }
    LazyColumn {
        item {
            if (!credentials.ready) {
                ClientForm(true)
            } else {
                if (!cloud.busy && !cloud.connected && cloud.signIn == null) Confirm("Remove Drive client") {
                    drive.resetClient()
                    clients.store(true, "", "")
                }
                cloud.message?.let { Text(it) }
                cloud.signIn?.let {
                    Text("Enter ${it.userCode} at ${it.url}")
                    Choice("Cancel") { drive.cancelSignIn() }
                }
                if (cloud.busy) LinearProgressIndicator()
                else if (cloud.connected) {
                    Strip {
                        Confirm("Upload all downloads to Drive") { drive.uploadAll(context) }
                        Choice("Disconnect Drive") { drive.disconnect() }
                    }
                } else Choice("Connect Drive") { drive.connect(context) }
            }
        }
    }
}
