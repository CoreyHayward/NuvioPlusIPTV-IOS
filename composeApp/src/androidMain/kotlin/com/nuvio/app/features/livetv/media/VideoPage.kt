/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import coil3.compose.AsyncImage
import com.nuvio.app.R
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun ColumnScope.VideoPage(profile: Int) {
    val context = LocalContext.current
    val prefs = remember(profile) { context.getSharedPreferences("nutube_$profile", 0) }
    val directory = remember(profile) { NuTubeDownloads.directory(context, profile) }
    var history by remember { mutableStateOf(VideoLibrary.decode(prefs.getString("history", null))) }
    var saved by remember { mutableStateOf(VideoLibrary.decode(prefs.getString("saved", null))) }
    var later by remember { mutableStateOf(VideoLibrary.decode(prefs.getString("later", null))) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Clip>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val player = remember { newPlayer(context, video = true) }
    var playing by remember { mutableStateOf<Clip?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    var resolution by remember { mutableStateOf<Job?>(null) }
    fun stopPlayback() {
        resolution?.cancel()
        player.stop()
        player.clearMediaItems()
        playing = null
        fullscreen = false
    }
    androidx.activity.compose.BackHandler(enabled = playing != null || busy) {
        if (fullscreen) fullscreen = false else if (busy) resolution?.cancel() else stopPlayback()
    }
    var pending by remember { mutableStateOf<Clip?>(null) }
    val transfer by NuTubeDownloads.status.collectAsState()
    val queue by NuTubeDownloads.queue.collectAsState()
    val revision by NuTubeDownloads.revision.collectAsState()
    val savedVideos by produceState(emptyList<SavedVideo>(), directory, revision) {
        value = withContext(Dispatchers.IO) { NuTubeDownloads.saved(context, profile) }
    }
    val downloads = remember(savedVideos) { savedVideos.map { it.clip } }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    DisposableEffect(player) { onDispose { player.release() } }
    // The video downloading now, else one that failed (the Downloads page lists the rest of the queue).
    val active = transfer?.takeIf { it.profile == profile }
        ?: queue.firstOrNull { it.profile == profile && it.failed }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        val clip = downloads.firstOrNull { it.id == exportId }
        exportId = null
        if (uri != null && clip != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                        val from = checkNotNull(savedVideos.firstOrNull { it.clip.id == clip.id }).uri
                        checkNotNull(context.contentResolver.openInputStream(from)).use { it.copyTo(out) }
                    }
                }.isSuccess
            }
            Toast.makeText(context, if (result) R.string.nt_copied else R.string.nt_failed, Toast.LENGTH_SHORT).show()
        }
    }
    fun search() {
        if (busy || query.isBlank()) return
        val text = query.trim()
        focus.clearFocus()
        busy = true
        error = false
        tab = 0
        resolution = scope.launch {
            try {
                results = VideoLibrary.search(text)
                if (results.isEmpty()) error = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
                results = emptyList()
            } finally { busy = false }
        }
    }
    fun play(clip: Clip) {
        if (busy) return
        busy = true
        focus.clearFocus()
        error = false
        resolution = scope.launch {
            try {
                val uri = savedVideos.firstOrNull { it.clip.id == clip.id }?.uri
                    ?: Uri.parse(checkNotNull(TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(clip.watch)))
                ensureActive()
                pauseOnlineMusic()
                MusicPlayback.pause()
                player.setMediaItem(MediaItem.Builder().setUri(uri)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(clip.title).build()).build())
                player.prepare()
                player.play()
                playing = clip
                history = (listOf(clip) + history).distinctBy { it.id }.take(100)
                prefs.edit().putString("history", VideoLibrary.encode(history)).apply()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally { busy = false }
        }
    }
    fun toggle(key: String, clips: List<Clip>, clip: Clip): List<Clip> {
        val rest = clips.filterNot { it.id == clip.id }
        val changed = if (rest.size < clips.size) rest else listOf(clip) + clips
        prefs.edit().putString(key, VideoLibrary.encode(changed)).apply()
        return changed
    }
    val downloadedIds = remember(downloads) { downloads.mapTo(HashSet()) { it.id } }
    val options = listOf(R.string.nt_search, R.string.nt_saved, R.string.nt_later, R.string.nt_history, R.string.nt_downloads)
    val rows = when (tab) {
        1 -> saved
        2 -> later
        3 -> history
        4 -> downloads
        else -> results
    }
    if (playing != null) {
        PlaybackControls(player, true, fullscreen, { fullscreen = !fullscreen }, ::stopPlayback)
        if (fullscreen) return
        val current = playing
        if (current != null && downloads.none { it.id == current.id } && !NuTubeDownloads.queued(profile, current.id)) {
            TextButton(onClick = { pending = current }) { Text(stringResource(R.string.nt_download)) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text(stringResource(R.string.nt_search_hint)) }, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }))
            TextButton(enabled = !busy, onClick = ::search) { Text(stringResource(R.string.nt_search)) }
        }
    }
    if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(Modifier.weight(1f))
        TextButton(onClick = { resolution?.cancel() }) { Text(stringResource(android.R.string.cancel)) }
    }
    if (error) Text(stringResource(R.string.nt_unavailable))
    if (active != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val message = when {
                active.failed -> stringResource(R.string.nt_download_failed)
                active.percent < 0 -> stringResource(R.string.nt_downloading)
                else -> active.percent.toString() + "%"
            }
            Text(message + " · " + active.clip.title, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { NuTubeDownloads.drop(context, active.requestId) }) {
                Text(stringResource(if (active.failed) R.string.nt_close else android.R.string.cancel))
            }
        }
    }
    ActionStrip {
        options.forEachIndexed { index, label ->
            com.nuvio.app.core.ui.Chip(stringResource(label), index == tab, onClick = { tab = index; error = false })
        }
        if (tab == 3 && history.isNotEmpty()) TextButton(onClick = {
            prefs.edit().remove("history").apply()
            history = emptyList()
        }) { Text(stringResource(R.string.nt_clear)) }
    }
    if (rows.isEmpty() && !busy) Text(stringResource(if (tab == 0) R.string.nt_prompt else R.string.nt_empty))
    LazyVerticalGrid(columns = GridCells.Adaptive(325.dp), modifier = Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rows, key = { it.id }) { clip ->
            val local = clip.id in downloadedIds
            ElevatedCard {
                Row(Modifier.fillMaxWidth().clickable { play(clip) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!local) AsyncImage(clip.thumbnail, null, Modifier.width(108.dp).aspectRatio(16f / 9))
                    Column {
                        Text(clip.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(listOf(clip.channel, clip.duration).filter { it.isNotBlank() }.joinToString(" · "),
                            maxLines = 1, style = MaterialTheme.typography.bodySmall)
                    }
                }
                ActionStrip {
                    TextButton(onClick = { play(clip) }) { Text(stringResource(R.string.nt_play)) }
                    if (local) {
                        TextButton(onClick = { exportId = clip.id; saveCopy.launch("NuTube-" + clip.id + ".mp4") }) {
                            Text(stringResource(R.string.nt_copy))
                        }
                        TextButton(enabled = exportId == null, onClick = { pending = clip }) { Text(stringResource(R.string.nt_remove)) }
                    } else {
                        TextButton(enabled = !NuTubeDownloads.queued(profile, clip.id), onClick = { pending = clip }) {
                            Text(stringResource(R.string.nt_download))
                        }
                    }
                    com.nuvio.app.core.ui.Chip(stringResource(R.string.nt_saved), saved.any { it.id == clip.id }, onClick = { saved = toggle("saved", saved, clip) })
                    com.nuvio.app.core.ui.Chip(stringResource(R.string.nt_later), later.any { it.id == clip.id }, onClick = { later = toggle("later", later, clip) })
                }
            }
        }
    }
    pending?.let { clip ->
        if (downloads.none { it.id == clip.id }) {
            VideoDownloadDialog(profile, clip) { pending = null }
            return@let
        }
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(clip.title) },
            text = { Text(stringResource(R.string.nt_remove_detail)) },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) } },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    scope.launch {
                        if (playing?.id == clip.id) stopPlayback()
                        val removed = withContext(Dispatchers.IO) { NuTubeDownloads.remove(context, profile, clip.id) }
                        if (!removed) error = true
                    }
                }) { Text(stringResource(R.string.nt_remove)) }
            })
    }
}
