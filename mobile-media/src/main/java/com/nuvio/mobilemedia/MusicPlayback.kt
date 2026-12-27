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
            if (current == null) Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_choose_a_track_to_start_a_queue))
            else {
                Entry(current.title, listOfNotNull(current.artist, state.playbackSource).joinToString(" · "), current.thumbnailUrl) {
                    select(current)
                }
                if (state.durationMs > 0) Slider(state.positionMs.toFloat().coerceIn(0f, state.durationMs.toFloat()),
                    { player.seekTo(it.toLong()) }, valueRange = 0f..state.durationMs.toFloat())
                Strip {
                    Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_shuffle), state.shuffle) { player.setShuffle(!state.shuffle) }
                    Choice(androidx.compose.ui.res.stringResource(when (state.repeatMode) { com.nuvio.mobilemedia.music.RepeatMode.OFF -> com.nuvio.mobilemedia.R.string.music_share_repeat_off; com.nuvio.mobilemedia.music.RepeatMode.ALL -> com.nuvio.mobilemedia.R.string.touch_music_ui_repeat_all; else -> com.nuvio.mobilemedia.R.string.touch_music_ui_repeat_one })) { player.cycleRepeat() }
                    Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_save_queue)) { MusicLibrary.importPlaylist(current.title, state.queue) }
                    Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_clear_upcoming)) { player.clearUpcoming(); MusicPartyManager.clearAdditions() }
                }
                Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_sleep_timer))
                Strip { listOf(0, 15, 30, 45, 60, 90).forEach {
                    Choice(if (it == 0) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mopt_off) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_n_min, it), (state.sleepTimerMinutes ?: 0) == it) {
                        player.setSleepTimer(it.takeIf { value -> value != 0 })
                    }
                } }
            }
        }
        itemsIndexed(state.queue) { i, song ->
            val guest = MusicPartyManager.addedBy(song.videoId)
            val addedBy = androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_added_by_x)
            val detail = listOfNotNull(if (i == state.index) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_playing) else song.artist, guest?.let { addedBy.format(it) })
            Entry(song.title, detail.joinToString(" · "), song.thumbnailUrl, { select(song) }) { player.jumpTo(i) }
            if (i > state.index) Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_remove)) {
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
                if (!cloud.busy && !cloud.connected && cloud.signIn == null) Confirm(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_remove_drive_client)) {
                    drive.resetClient()
                    clients.store(true, "", "")
                }
                cloud.message?.let { Text(it) }
                cloud.signIn?.let {
                    Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_enter_x_at_y, it.userCode.toString(), it.url.toString()))
                    Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_cancel)) { drive.cancelSignIn() }
                }
                if (cloud.busy) LinearProgressIndicator()
                else if (cloud.connected) {
                    Strip {
                        Confirm(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_upload_all_downloads_to_drive)) { drive.uploadAll(context) }
                        Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_disconnect_drive)) { drive.disconnect() }
                    }
                } else Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_connect_drive)) { drive.connect(context) }
            }
        }
    }
}
