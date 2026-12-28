/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.Song
import com.nuvio.mobilemedia.MediaUi
import com.nuvio.mobilemedia.MobileMedia
import com.nuvio.mobilemedia.R

/** Downloaded songs grouped like the TV's Music › Local: albums with two or more songs, else the song alone. */
internal sealed interface LocalGroup {
    val key: String
    data class Album(override val key: String, val name: String, val artist: String, val songs: List<MusicDownloadItem>, val folder: MusicFolder? = null) : LocalGroup
    data class One(val item: MusicDownloadItem) : LocalGroup {
        override val key: String
            get() = "song:" + item.videoId
    }
}

internal fun groupDownloaded(done: List<MusicDownloadItem>, folders: List<MusicFolder>): List<LocalGroup> {
    val byId = done.associateBy { it.videoId }
    val groups = mutableListOf<LocalGroup>()
    val grouped = hashSetOf<String>()
    for (folder in folders) {
        val songs = folder.ids.mapNotNull(byId::get)
        if (songs.isEmpty()) continue
        grouped.addAll(folder.ids)
        groups += LocalGroup.Album("folder:" + folder.id, folder.title, "", songs, folder)
    }
    val byAlbum = done.filterNot { it.videoId in grouped }.groupBy { it.song.albumId?.takeIf { id -> id.isNotBlank() } ?: it.song.albumName?.takeIf { n -> n.isNotBlank() }?.let { n -> "name:" + n.lowercase() } }
    byAlbum.forEach { (key, songs) ->
        if (key == null || songs.size < 2) songs.forEach { groups += LocalGroup.One(it) }
        else groups += LocalGroup.Album("album:$key", songs.first().song.albumName.orEmpty(), songs.first().song.artist, songs)
    }
    return groups.sortedBy {
        when (it) {
            is LocalGroup.Album -> it.name.lowercase()
            is LocalGroup.One -> (it.item.song.albumName ?: it.item.song.title).lowercase()
        }
    }
}

/** Every song in the order the groups show them. */
private fun List<LocalGroup>.allSongs(): List<Song> = flatMap { g ->
    when (g) {
        is LocalGroup.Album -> g.songs.map { it.song }
        is LocalGroup.One -> listOf(g.item.song)
    }
}.distinctBy { it.videoId }

@Composable
private fun LocalGroup.Album.subtitle() = when (folder?.album) {
    true -> stringResource(R.string.music_lib_kind_album)
    false -> stringResource(R.string.music_lib_kind_playlist)
    null -> artist
}

/**
 * Music › Local: songs you downloaded first (grouped by album, with the ones still downloading on top), then this
 * phone's own music and your servers. Downloaded and phone songs play in Music's own player.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicLocalScreen(
    ui: MediaUi,
    onPlay: (List<Song>, Int) -> Unit,
    onOpenDrive: () -> Unit,
) {
    val context = LocalContext.current
    val downloads by MusicDownloads.state.collectAsState()
    val folder by MusicDownloads.songFiles.folder.collectAsState()
    val moving by MusicDownloads.songFiles.moving.collectAsState()
    val share = MusicShareServerManager
    val link by share.state.collectAsState()
    val menu = LocalTrackMenu.current
    var openAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf(false) }
    var albumMenu by remember { mutableStateOf<LocalGroup.Album?>(null) }
    var confirmRemove by remember { mutableStateOf<LocalGroup.Album?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    var folderSheet by remember { mutableStateOf<FolderSheetMode?>(null) }
    var phone by rememberSaveable { mutableStateOf(false) }

    if (phone) {
        PhoneMusic(onBack = { phone = false }, onPlay = onPlay)
        return
    }

    val active = downloads.items.filter { it.status != MusicDownloadStatus.COMPLETE }
    val done = downloads.completed
    val folders by MusicDownloads.songFiles.collections.collectAsState()
    val pods by MusicPodcasts.state.collectAsState()
    // Podcast episodes have their own list below and stay out of Shuffle all, Play all and the album groups.
    val (episodes, music) = remember(done, pods.songs, pods.shows, pods.labelled) { done.partition { pods.isPodcast(it.song) } }
    val groups = remember(music, folders) { groupDownloaded(music, folders) }
    val shows = remember(episodes) { groupShows(episodes) }
    val count = downloads.items.size
    // What the header names: the songs, without the podcasts.
    val songCount = count - episodes.size
    val songBytes = downloads.totalBytes - episodes.sumOf { it.totalBytes }
    var closedShows by rememberSaveable { mutableStateOf(emptyList<String>()) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "dl-head") {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Download, null, tint = MusicPalette.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.music_dl_downloaded), color = MusicPalette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(
                    listOfNotNull(
                        pluralStringResource(R.plurals.music_dl_songs, songCount, songCount),
                        songBytes.takeIf { it > 0 }?.let(::formatDownloadBytes),
                    ).joinToString(" · "),
                    color = MusicPalette.textMuted, fontSize = 12.5.sp, modifier = Modifier.weight(1f), maxLines = 1,
                )
                IconButton(onClick = { options = true }) {
                    Icon(Icons.Default.MoreHoriz, stringResource(R.string.music_dl_options), tint = MusicPalette.textSecondary)
                }
            }
        }
        if (music.size > 1) item(key = "dl-play") {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigAction(Icons.Default.Shuffle, stringResource(R.string.pod_shuffle_all), filled = true) { onPlay(music.shuffled().map { it.song }, 0) }
                BigAction(null, stringResource(R.string.music_dl_play_all), filled = false) { onPlay(groups.allSongs(), 0) }
            }
        }
        if (link.running) item(key = "dl-share") {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Wifi, null, tint = MusicPalette.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.music_dl_sharing, link.url.orEmpty()), color = MusicPalette.textSecondary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { share.stop() }) { Text(stringResource(R.string.music_dl_share_stop)) }
            }
        }
        listOfNotNull(downloads.error, link.error).forEach { message ->
            item { Text(message, color = MusicPalette.error, fontSize = 12.5.sp, modifier = Modifier.padding(vertical = 4.dp)) }
        }
        if (moving) item(key = "dl-moving") {
            Column(Modifier.padding(vertical = 6.dp)) {
                Text(stringResource(R.string.music_dl_moving), color = MusicPalette.textSecondary, fontSize = 12.5.sp)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        if (downloads.starting.isNotEmpty()) item(key = "dl-starting") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (downloads.items.isEmpty() && !downloads.busy) item(key = "dl-empty") {
            Text(stringResource(R.string.music_local_empty), color = MusicPalette.textMuted, fontSize = 13.5.sp, modifier = Modifier.padding(vertical = 10.dp))
        }
        items(active, key = { "a:" + it.videoId }) { item -> ActiveRow(item) }
        groups.forEach { group ->
            when (group) {
                is LocalGroup.Album -> {
                    val expanded = openAlbum == group.key
                    item(key = group.key) {
                        LocalLine(
                            cover = group.songs.first().song.thumbnailUrl,
                            title = group.name,
                            sub = listOf(group.subtitle(), pluralStringResource(R.plurals.music_dl_songs, group.songs.size, group.songs.size),
                                formatDownloadBytes(group.songs.sumOf { it.totalBytes })).filter { it.isNotBlank() }.joinToString(" · "),
                            onClick = { openAlbum = if (expanded) null else group.key },
                            onLongClick = { albumMenu = group },
                        ) {
                            IconButton(onClick = { openAlbum = if (expanded) null else group.key }) {
                                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, group.name, tint = MusicPalette.textSecondary)
                            }
                        }
                    }
                    if (expanded) {
                        val songs = group.songs.map { it.song }
                        items(group.songs, key = { group.key + "/" + it.videoId }) { item ->
                            val index = group.songs.indexOf(item)
                            AlbumSongRow(index + 1, item, onClick = { onPlay(songs, index) }, onMenu = { menu(item.song) })
                        }
                        item(key = group.key + "/actions") {
                            Row(Modifier.fillMaxWidth().padding(start = 64.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SmallAction(Icons.Default.PlayArrow, stringResource(R.string.music_dl_play_all)) { onPlay(songs, 0) }
                                SmallAction(Icons.Default.Shuffle, stringResource(R.string.music_dl_shuffle)) { onPlay(songs.shuffled(), 0) }
                                SmallAction(Icons.Default.MoreHoriz, stringResource(R.string.music_dl_options)) { albumMenu = group }
                            }
                        }
                    }
                }
                is LocalGroup.One -> item(key = group.key) {
                    val song = group.item.song
                    LocalLine(
                        cover = song.thumbnailUrl,
                        title = song.title,
                        sub = listOf(song.artist, formatDownloadBytes(group.item.totalBytes)).filter { it.isNotBlank() }.joinToString(" · "),
                        onClick = { onPlay(listOf(song), 0) },
                        onLongClick = { menu(song) },
                    ) {
                        IconButton(onClick = { menu(song) }) { Icon(Icons.Default.MoreVert, stringResource(R.string.music_dl_options), tint = MusicPalette.textSecondary) }
                    }
                }
            }
        }

        if (shows.isNotEmpty()) {
            item(key = "pod-head") {
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.pod_title), color = MusicPalette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        listOfNotNull(
                            pluralStringResource(R.plurals.pod_shows, shows.size, shows.size),
                            pluralStringResource(R.plurals.pod_episodes, episodes.size, episodes.size),
                            episodes.sumOf { it.totalBytes }.takeIf { it > 0 }?.let(::formatDownloadBytes),
                        ).joinToString(" · "),
                        color = MusicPalette.textMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            items(shows, key = { it.key }) { show ->
                PodcastShowBox(
                    show, open = show.key !in closedShows,
                    onToggle = { closedShows = if (show.key in closedShows) closedShows - show.key else closedShows + show.key },
                    onPlay = onPlay, onMenu = { menu(it) },
                )
            }
        }

        item(key = "phone-head") {
            Text(stringResource(R.string.music_local_on_phone), color = MusicPalette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
        }
        item(key = "phone-music") {
            SourceRow(Icons.Default.Smartphone, stringResource(R.string.music_local_phone_music), stringResource(R.string.music_local_phone_sub)) { phone = true }
        }
        item(key = "phone-navidrome") {
            SourceRow(Icons.Default.Dns, "Navidrome", stringResource(R.string.music_local_navidrome_sub)) {
                MobileMedia.localStart = "navidrome"; ui.personal = "navidrome"
            }
        }
        item(key = "phone-webdav") {
            SourceRow(Icons.Default.Folder, "WebDAV", stringResource(R.string.music_local_webdav_sub)) {
                MobileMedia.localStart = "webdav"; ui.personal = "webdav"
            }
        }
        item(key = "phone-queues") {
            SourceRow(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.music_local_queues), stringResource(R.string.music_local_queues_sub)) {
                MobileMedia.localStart = "queues"; ui.personal = "queues"
            }
        }
    }

    if (options) LocalSheet(onDismiss = { options = false }) {
        SheetTitle(stringResource(R.string.music_dl_downloaded),
            listOfNotNull(pluralStringResource(R.plurals.music_dl_songs, count, count), downloads.totalBytes.takeIf { it > 0 }?.let(::formatDownloadBytes)).joinToString(" · "))
        SheetRow(Icons.Default.Folder, stringResource(R.string.music_dl_save_songs_to), folderLabel(folder)) {
            options = false; folderSheet = FolderSheetMode.SaveTo
        }
        SheetRow(if (downloads.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
            stringResource(if (downloads.paused) R.string.music_dl_resume_all else R.string.music_dl_pause_all)) {
            if (downloads.paused) MusicDownloads.resumeAll() else MusicDownloads.pauseAll()
            options = false
        }
        if (link.running) SheetRow(Icons.Default.Wifi, stringResource(R.string.music_dl_share_stop), link.url) { share.stop(); options = false }
        else SheetRow(Icons.Default.Wifi, stringResource(R.string.music_dl_share), stringResource(R.string.music_dl_share_sub)) {
            share.start(context.applicationContext); options = false
        }
        SheetRow(Icons.Default.Delete, stringResource(R.string.music_dl_remove_all), danger = true) { options = false; confirmAll = true }
    }

    albumMenu?.let { album ->
        LocalSheet(onDismiss = { albumMenu = null }) {
            SheetHeader(album.songs.first().song.thumbnailUrl, album.name,
                listOf(album.subtitle(), pluralStringResource(R.plurals.music_dl_songs, album.songs.size, album.songs.size), formatDownloadBytes(album.songs.sumOf { it.totalBytes })).filter { it.isNotBlank() }.joinToString(" · "))
            val songs = album.songs.map { it.song }
            SheetRow(Icons.Default.PlayArrow, stringResource(R.string.music_dl_play)) { albumMenu = null; onPlay(songs, 0) }
            SheetRow(Icons.Default.Shuffle, stringResource(R.string.music_dl_shuffle)) { albumMenu = null; onPlay(songs.shuffled(), 0) }
            val files = album.songs.filter { it.file }
            if (files.isNotEmpty()) SheetRow(Icons.Default.DriveFileMove, stringResource(R.string.music_dl_move_to),
                pluralStringResource(R.plurals.music_dl_move_files, files.size, files.size)) {
                albumMenu = null; folderSheet = FolderSheetMode.Move(files.map { it.videoId })
            }
            SheetRow(Icons.Default.Delete, stringResource(R.string.music_dl_remove), danger = true) { albumMenu = null; confirmRemove = album }
        }
    }

    confirmRemove?.let { album ->
        val shared = folders.filterNot { it.id == album.folder?.id }.flatMapTo(hashSetOf()) { it.ids }
        val remove = album.songs.filterNot { it.videoId in shared }
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text(stringResource(R.string.music_dl_remove_q, album.name)) },
            text = { Text(stringResource(
                if (remove.size == album.songs.size) R.string.music_dl_remove_album else R.string.music_dl_remove_shared,
                remove.size, album.name
            )) },
            confirmButton = { TextButton({
                confirmRemove = null
                album.folder?.let { MusicDownloads.songFiles.forgetFolder(it.id) }
                remove.forEach { MusicDownloads.remove(it.videoId) }
            }) { Text(stringResource(R.string.music_dl_remove)) } },
            dismissButton = { TextButton({ confirmRemove = null }) { Text(stringResource(R.string.touch_action_cancel)) } },
        )
    }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false },
        title = { Text(stringResource(R.string.music_dl_remove_all_q)) },
        text = { Text(stringResource(R.string.music_dl_remove_all_body)) },
        confirmButton = { TextButton({ confirmAll = false; MusicDownloads.removeAll() }) { Text(stringResource(R.string.music_dl_remove)) } },
        dismissButton = { TextButton({ confirmAll = false }) { Text(stringResource(R.string.touch_action_cancel)) } },
    )
    folderSheet?.let { mode -> SongFolderSheet(mode, onDismiss = { folderSheet = null }) }
}

internal sealed interface FolderSheetMode {
    data object SaveTo : FolderSheetMode
    data class Move(val videoIds: List<String>) : FolderSheetMode
}

@Composable
private fun folderLabel(folder: SongFolder): String = when (folder) {
    SongFolder.PhoneMusic -> stringResource(R.string.music_dl_folder_music_short)
    SongFolder.OtherDownloads -> stringResource(R.string.music_dl_folder_downloads)
    is SongFolder.Picked -> folder.label.ifBlank { stringResource(R.string.music_dl_folder_pick) }
}

/**
 * "Save songs to" (where new downloads go) or "Move to" (where picked songs' files go): the phone's Music folder,
 * the app's download folder, or a folder you choose.
 */
@Composable
internal fun SongFolderSheet(mode: FolderSheetMode, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val current by MusicDownloads.songFiles.folder.collectAsState()
    val hasDownloads = remember { MobileMedia.downloadsFolder() != null }
    fun pick(folder: SongFolder) {
        when (mode) {
            FolderSheetMode.SaveTo -> MusicDownloads.songFiles.setFolder(folder)
            is FolderSheetMode.Move -> MusicDownloads.songFiles.move(mode.videoIds, folder)
        }
        onDismiss()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val label = runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':')
        pick(SongFolder.Picked(uri.toString(), label))
    }
    LocalSheet(onDismiss = onDismiss) {
        when (mode) {
            FolderSheetMode.SaveTo -> SheetTitle(stringResource(R.string.music_dl_save_songs_to), stringResource(R.string.music_dl_save_hint))
            is FolderSheetMode.Move -> SheetTitle(stringResource(R.string.music_dl_move_to),
                pluralStringResource(R.plurals.music_dl_move_files, mode.videoIds.size, mode.videoIds.size))
        }
        val saveTo = mode == FolderSheetMode.SaveTo
        RadioRow(saveTo && current == SongFolder.PhoneMusic, stringResource(R.string.music_dl_folder_music), stringResource(R.string.music_dl_folder_music_sub)) {
            pick(SongFolder.PhoneMusic)
        }
        RadioRow(saveTo && current == SongFolder.OtherDownloads, stringResource(R.string.music_dl_folder_downloads),
            stringResource(if (hasDownloads) R.string.music_dl_folder_downloads_sub else R.string.music_dl_folder_downloads_none), enabled = hasDownloads) {
            pick(SongFolder.OtherDownloads)
        }
        RadioRow(saveTo && current is SongFolder.Picked, (current as? SongFolder.Picked)?.takeIf { saveTo }?.label?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.music_dl_folder_pick), stringResource(R.string.music_dl_folder_pick_sub)) {
            runCatching { picker.launch(null) }
        }
    }
}

/** A song that's downloading, waiting, paused or didn't finish. */
@Composable
private fun ActiveRow(item: MusicDownloadItem) {
    val status = when (item.status) {
        MusicDownloadStatus.DOWNLOADING -> stringResource(R.string.music_dl_downloading_pct, (item.progress * 100).toInt())
        MusicDownloadStatus.QUEUED -> stringResource(R.string.music_dl_waiting)
        MusicDownloadStatus.PAUSED -> stringResource(R.string.music_dl_paused)
        MusicDownloadStatus.FAILED -> item.error ?: stringResource(R.string.music_dl_failed)
        MusicDownloadStatus.COMPLETE -> ""
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(MusicPalette.surface)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(item.song.thumbnailUrl, 46)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.song.title, color = MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(item.song.artist, status).filter { it.isNotBlank() }.joinToString(" · "),
                color = if (item.status == MusicDownloadStatus.FAILED) MusicPalette.error else MusicPalette.textMuted,
                fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.status == MusicDownloadStatus.DOWNLOADING || item.status == MusicDownloadStatus.PAUSED) {
                LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
        when (item.status) {
            MusicDownloadStatus.DOWNLOADING, MusicDownloadStatus.QUEUED -> if (item.file) IconButton(onClick = { MusicDownloads.pause(item.videoId) }) {
                Icon(Icons.Default.Pause, stringResource(R.string.music_dl_pause), tint = MusicPalette.textSecondary)
            }
            MusicDownloadStatus.PAUSED -> IconButton(onClick = { if (item.file) MusicDownloads.resume(item.videoId) else MusicDownloads.resumeAll() }) {
                Icon(Icons.Default.PlayArrow, stringResource(R.string.music_dl_resume), tint = MusicPalette.textSecondary)
            }
            MusicDownloadStatus.FAILED -> IconButton(onClick = { MusicDownloads.retry(item) }) {
                Icon(Icons.Default.Refresh, stringResource(R.string.music_dl_try_again), tint = MusicPalette.textSecondary)
            }
            MusicDownloadStatus.COMPLETE -> Unit
        }
        IconButton(onClick = { MusicDownloads.cancel(item.videoId) }) {
            Icon(Icons.Default.Close, stringResource(R.string.music_dl_cancel), tint = MusicPalette.textSecondary)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalLine(
    cover: String?,
    title: String,
    sub: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    end: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(cover, 52)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = MusicPalette.textMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumSongRow(number: Int, item: MusicDownloadItem, onClick: () -> Unit, onMenu: () -> Unit) {
    val playing by MusicPlayer.state.collectAsState()
    val current = playing.song?.videoId == item.videoId
    Row(
        Modifier.fillMaxWidth().padding(start = 64.dp)
            .combinedClickable(onClick = onClick, onLongClick = onMenu).padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$number", color = MusicPalette.textMuted, fontSize = 12.5.sp, modifier = Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            Text(item.song.title, color = if (current) MusicPalette.accent else MusicPalette.text, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(item.song.durationText, formatDownloadBytes(item.totalBytes)).joinToString(" · "),
                color = MusicPalette.textMuted, fontSize = 12.sp, maxLines = 1)
        }
        IconButton(onClick = onMenu) { Icon(Icons.Default.MoreVert, stringResource(R.string.music_dl_options), tint = MusicPalette.textSecondary) }
    }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 36.dp).clip(CircleShape).background(MusicPalette.surface).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MusicPalette.text, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = MusicPalette.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SourceRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MusicPalette.surfaceRaised), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MusicPalette.textSecondary, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(sub, color = MusicPalette.textMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MusicPalette.textMuted)
    }
}

@Composable
internal fun Cover(url: String?, size: Int) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(MusicPalette.surfaceRaised)) {
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** This phone's own songs (not the downloaded ones), played in Music's player. */
@Composable
private fun PhoneMusic(onBack: () -> Unit, onPlay: (List<Song>, Int) -> Unit) {
    val context = LocalContext.current
    val repo = LocalMusicRepository
    val tracks by repo.tracks.collectAsState()
    val scanning by repo.scanning.collectAsState()
    val downloaded by MusicDownloads.songFiles.files.collectAsState()
    var allowed by remember { mutableStateOf(repo.hasPermission(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (ok) repo.scan(context)
    }
    LaunchedEffect(allowed) { if (allowed) repo.scan(context) else runCatching { ask.launch(repo.requiredPermission()) } }
    androidx.activity.compose.BackHandler(onBack = onBack)
    // Downloaded songs in the Music folder show above, not twice.
    val ids = remember(downloaded) { downloaded.mapNotNull { it.uri?.let(Uri::parse)?.lastPathSegment }.toSet() }
    val songs = remember(tracks, ids) {
        tracks.filter { t ->
            t.localPath?.contains("/Nuvio + IPTV/") != true &&
                (t.localUri?.let(Uri::parse)?.takeIf { it.authority == android.provider.MediaStore.AUTHORITY }?.lastPathSegment !in ids)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.music_tab_local)) }
            Text(stringResource(R.string.music_local_phone_music), color = MusicPalette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (songs.isNotEmpty()) SmallAction(Icons.Default.Shuffle, stringResource(R.string.music_dl_shuffle)) { onPlay(songs.shuffled(), 0) }
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!allowed) {
            TextButton(onClick = { runCatching { ask.launch(repo.requiredPermission()) } }) { Text(stringResource(R.string.music_local_permission)) }
        } else if (songs.isEmpty() && !scanning) {
            Text(stringResource(R.string.music_local_phone_empty), color = MusicPalette.textMuted, fontSize = 13.5.sp, modifier = Modifier.padding(vertical = 10.dp))
        }
        val menu = LocalTrackMenu.current
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(songs.size, key = { songs[it].videoId + "#" + it }) { index ->
                val song = songs[index]
                LocalLine(song.thumbnailUrl, song.title, listOfNotNull(song.artist.takeIf { it.isNotBlank() }, song.albumName).joinToString(" · "),
                    onClick = { onPlay(songs, index) }, onLongClick = { menu(song) }) {}
            }
        }
    }
}

// ---- Bottom sheets, as on the mockup ----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MusicPalette.surface,
        contentColor = MusicPalette.text,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), content = content)
    }
}

@Composable
internal fun SheetTitle(title: String, sub: String?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MusicPalette.text)
        if (!sub.isNullOrBlank()) Text(sub, fontSize = 13.sp, color = MusicPalette.textMuted)
    }
    HorizontalDivider(color = MusicPalette.border.copy(alpha = 0.4f))
}

@Composable
internal fun SheetHeader(cover: String?, title: String, sub: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(cover, 56)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MusicPalette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 13.sp, color = MusicPalette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(color = MusicPalette.border.copy(alpha = 0.4f))
}

@Composable
internal fun SheetRow(icon: ImageVector, title: String, sub: String? = null, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val tint = when {
        danger -> MusicPalette.error
        !enabled -> MusicPalette.textMuted
        else -> MusicPalette.text
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) MusicPalette.error else MusicPalette.textSecondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = tint, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            if (!sub.isNullOrBlank()) Text(sub, color = MusicPalette.textMuted, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RadioRow(selected: Boolean, title: String, sub: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) MusicPalette.text else MusicPalette.textMuted, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = MusicPalette.textMuted, fontSize = 12.5.sp)
        }
    }
}
