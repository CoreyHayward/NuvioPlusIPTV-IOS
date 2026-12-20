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

@Composable
internal fun MusicTransfers() {
    val context = LocalContext.current.applicationContext
    val manager = MusicDownloads
    val state by manager.state.collectAsState()
    val drive = MusicDriveUploader
    val cloud by drive.state.collectAsState()
    val share = MusicShareServerManager
    val link by share.state.collectAsState()
    val clients = library.integrations
    val credentials by clients.drive.collectAsState()
    LaunchedEffect(drive, credentials) { drive.init(context) }
    LazyColumn {
        item {
            if (state.waitingForWifi) Text("Waiting for Wi-Fi")
            state.error?.let { Text(it) }
            if (state.starting.isNotEmpty()) LinearProgressIndicator()
            if (state.items.isEmpty() && !state.busy) Text("Download tracks from the More menu.")
            Strip {
                Choice(if (state.paused) "Resume all" else "Pause all") {
                    if (state.paused) manager.resumeAll() else manager.pauseAll()
                }
                if (state.completed.isNotEmpty()) Confirm("Remove downloaded tracks") { manager.clearCompleted() }
            }
            if (link.running) {
                Text(link.url.orEmpty())
                Choice("Stop sharing") { share.stop() }
            } else if (state.completed.isNotEmpty()) Confirm("Share downloads on the local network") { share.start(context) }
            link.error?.let { Text(it) }
            Text("Google Drive", style = MaterialTheme.typography.titleMedium)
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
        items(state.items) { item ->
            Entry(item.song.title, "${item.status} · ${item.song.artist}", item.song.thumbnailUrl) {
                if (item.status == MusicDownloadStatus.COMPLETE) MusicPlayer.playQueue(listOf(item.song))
            }
            Strip {
                when (item.status) {
                    MusicDownloadStatus.FAILED -> Choice("Retry") { manager.retry(item) }
                    MusicDownloadStatus.COMPLETE -> Confirm("Remove download") { manager.remove(item.videoId) }
                    else -> Choice("Cancel") { manager.cancel(item.videoId) }
                }
            }
        }
    }
}
