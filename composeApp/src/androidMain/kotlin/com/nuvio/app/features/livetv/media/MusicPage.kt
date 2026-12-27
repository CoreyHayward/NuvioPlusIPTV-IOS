/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.media

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.nuvio.app.R
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import kotlinx.coroutines.*

/** The player outlives the sheet only while the profile and its playback policy allow that. */
internal object MusicPlayback {
    var current by mutableStateOf<MusicSession?>(null)
    private var platform: MediaSession? = null

    fun open(context: Context, profile: Int): MusicSession {
        current?.takeIf { it.profile == profile }?.let { return it }
        close()
        return MusicSession(context.applicationContext, profile).also { current = it; it.load() }
    }

    fun pause() { current?.pause() }
    fun releaseSession() { platform?.release(); platform = null }
    fun close() {
        releaseSession()
        current?.close()
        current = null
    }

    fun session(context: Context): MediaSession? {
        val player = current?.activePlayer ?: return null
        return platform ?: MediaSession.Builder(context, player).setId("personal-music").build().also { platform = it }
    }
}

internal class MusicService : MediaSessionService() {
    override fun onCreate() {
        super.onCreate()
        MusicPlayback.session(this)?.let { addSession(it) } ?: stopSelf()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = MusicPlayback.session(this)
    override fun onDestroy() {
        MusicPlayback.releaseSession()
        super.onDestroy()
    }
}

@Composable
internal fun MusicLifecycle() {
    val profile by LiveTvPreferences.activeProfile.collectAsState()
    val settings by LiveTvPreferences.settings.collectAsState()
    val context = LocalContext.current
    LinkedLifecycle(context.applicationContext, profile, settings.musicEnabled, settings.musicBackgroundPlay)
    val session = MusicPlayback.current ?: return
    LaunchedEffect(session, profile, settings.musicEnabled) {
        if (session.profile != profile || !settings.musicEnabled) MusicPlayback.close()
    }
    LaunchedEffect(session, session.playing, settings.musicBackgroundPlay) {
        val intent = Intent(context, MusicService::class.java)
        if (settings.musicBackgroundPlay && session.playing) {
            runCatching { context.startService(intent) }.onFailure { session.pause() }
        } else if (!settings.musicBackgroundPlay) context.stopService(intent)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!settings.musicBackgroundPlay) session.pause()
    }
}

// Library traversal adapted from the Nuvio + IPTV TV Music screen (GPLv3).
private data class LibraryPage(val title: String, val kind: String, val id: String = "")
private data class MusicListing(val pages: List<LibraryPage> = emptyList(), val tracks: List<Song> = emptyList())

private fun MusicSession.browse(context: Context, page: LibraryPage): MusicListing = when (page.kind) {
    "server" -> {
        val offset = page.id.toIntOrNull() ?: 0
        val server = navidrome()
        val albums = server.albums(offset).getOrThrow()
        MusicListing(buildList {
            if (offset == 0) add(LibraryPage(context.getString(R.string.music_code_server_playlists), "playlists"))
            albums.forEach { add(LibraryPage(it.name + "  ·  " + it.artist, "album", it.id)) }
            if (albums.size == 60) add(LibraryPage(context.getString(R.string.music_code_more_albums), "server", (offset + 60).toString()))
        })
    }
    "playlists" -> MusicListing(navidrome().playlists().getOrThrow().map { LibraryPage(it.name, "playlist", it.id) })
    "playlist" -> MusicListing(tracks = navidrome().playlist(page.id).getOrThrow().songs)
    "album" -> MusicListing(tracks = navidrome().album(page.id).getOrThrow().songs)
    "dav" -> {
        val entries = directory(page.id)
        MusicListing(
            entries.filter { it.isDirectory }.map { LibraryPage(it.name, "dav", relativePath(it.url).trimEnd('/') + "/") },
            entries.filterNot { it.isDirectory }.map {
                val id = "webdav:" + relativePath(it.url)
                Song(id, it.name, "WebDAV", localUri = id)
            }
        )
    }
    else -> MusicListing()
}


@Composable
internal fun ColumnScope.MusicPage(profile: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember(profile) { MusicPlayback.open(context, profile) }
    DisposableEffect(session) {
        onDispose { if (!LiveTvPreferences.currentSettings().musicWhileBrowsing) session.pause() }
    }
    var history by remember { mutableStateOf(emptyList<LibraryPage>()) }
    var listing by remember { mutableStateOf(MusicListing()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var server by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveAs by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    val page = history.lastOrNull()
    fun open(next: LibraryPage) { history = history + next; search = "" }
    val device = LibraryPage(stringResource(R.string.nt_device), "device")
    // Opened from Music › Local's Navidrome or WebDAV line: go straight there (or to its set-up when it isn't set up).
    var start by remember { mutableStateOf(com.nuvio.app.features.livetv.ui.MediaPages.localStart) }
    LaunchedEffect(session.ready, start) {
        val spot = start ?: return@LaunchedEffect
        if (!session.ready) return@LaunchedEffect
        start = null
        com.nuvio.app.features.livetv.ui.MediaPages.localStart = null
        when (spot) {
            "navidrome" -> if (session.hasNavi) open(LibraryPage("Navidrome", "server")) else server = "Navidrome"
            "webdav" -> if (session.hasWeb) open(LibraryPage("WebDAV", "dav")) else server = "WebDAV"
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) open(device) else failed = true
    }
    LaunchedEffect(page, session.ready, session.collections, session.queue, revision) {
        if (!session.ready) return@LaunchedEffect
        loading = true
        failed = false
        listing = MusicListing()
        try {
            listing = when (page?.kind) {
                null -> MusicListing(session.collections.keys.sorted().map { LibraryPage(it, "collection", it) })
                "queue" -> MusicListing(tracks = session.queue)
                "collection" -> MusicListing(tracks = session.collections[page.id].orEmpty())
                "device" -> withContext(Dispatchers.IO) { MusicListing(tracks = LocalMusicRepository.scan(context)) }
                else -> withContext(Dispatchers.IO) { session.browse(context, page) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    session.song?.let {
        session.activePlayer?.let { player -> PlaybackControls(player, false) { session.resetPlayer() } }
    }
    ActionStrip {
        if (page != null) {
            TextButton(onClick = { history = history.dropLast(1); search = "" }) { Text(stringResource(R.string.nt_back)) }
            Text(page.title)
        } else {
            Button(onClick = {
                if (LocalMusicRepository.hasPermission(context)) open(device)
                else permission.launch(LocalMusicRepository.requiredPermission())
            }) { Text(device.title) }
            if (session.hasNavi) TextButton(onClick = { open(LibraryPage("Navidrome", "server")) }) { Text("Navidrome") }
            if (session.hasWeb) TextButton(onClick = { open(LibraryPage("WebDAV", "dav")) }) { Text("WebDAV") }
            TextButton(enabled = session.ready, onClick = { server = "Navidrome" }) { Text(stringResource(R.string.nt_setup)) }
        }
    }
    if (page?.kind == "server" && page.id.isBlank()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.music_code_send_plays), Modifier.weight(1f))
            Switch(checked = session.reportPlays, onCheckedChange = session::reportNavidromePlays)
        }
    }
    if (session.queue.isNotEmpty()) {
        val queueLabel = stringResource(R.string.nt_queue)
        ActionStrip {
            TextButton(onClick = { open(LibraryPage(queueLabel, "queue")) }) { Text(queueLabel + " · " + session.queue.size) }
            TextButton(onClick = { saving = true }) { Text(stringResource(R.string.nt_save_queue)) }
        }
    }
    if (!session.ready || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (session.failed || failed) Text(stringResource(R.string.nt_failed))
    if (listing.pages.isNotEmpty() || listing.tracks.isNotEmpty()) {
        OutlinedTextField(value = search, onValueChange = { search = it }, singleLine = true,
            label = { Text(stringResource(R.string.nt_filter)) }, modifier = Modifier.fillMaxWidth())
    } else if (!loading && session.ready) Text(stringResource(if (page == null) R.string.nt_music_prompt else R.string.nt_empty))
    val tracks = remember(listing, search) {
        if (search.isBlank()) listing.tracks else listing.tracks.filter {
            it.title.contains(search, true) || it.artist.contains(search, true) || it.albumName?.contains(search, true) == true
        }
    }
    LazyColumn(Modifier.weight(1f)) {
        items(listing.pages.filter { it.title.contains(search, true) }) { group ->
            Row(Modifier.fillMaxWidth().clickable { open(group) }.padding(vertical = 14.dp)) {
                Text(group.title, Modifier.weight(1f))
                Text("›")
            }
        }
        itemsIndexed(tracks) { index, song ->
            Row(Modifier.fillMaxWidth().clickable { session.play(tracks, index) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (song.starred != null && (page?.kind == "album" || page?.kind == "playlist")) {
                    var starred by remember(song) { mutableStateOf(song.starred == true) }
                    var busy by remember(song) { mutableStateOf(false) }
                    val localScope = rememberCoroutineScope()
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        val api = session.navidrome()
                        val value = !starred
                        localScope.launch {
                            val result = withContext(Dispatchers.IO) { api.setStarred(song, value) }
                            if (result.isSuccess) starred = value else failed = true
                            busy = false
                        }
                    }) { Text(stringResource(if (starred) R.string.music_code_unstar else R.string.music_code_star)) }
                }
                if (page?.kind == "collection") TextButton(onClick = {
                    session.save(page.id, listing.tracks.toMutableList().also { it.remove(song) })
                }) { Text(stringResource(R.string.nt_remove)) }
                TextButton(onClick = { session.enqueue(song) }) { Text(stringResource(R.string.nt_enqueue)) }
            }
        }
    }
    if (saving) AlertDialog(onDismissRequest = { saving = false }, title = { Text(stringResource(R.string.nt_save_queue)) },
        text = { OutlinedTextField(value = saveAs, onValueChange = { saveAs = it }, singleLine = true,
            label = { Text(stringResource(R.string.nt_name)) }) },
        confirmButton = { Button(enabled = saveAs.isNotBlank(), onClick = {
            session.save(saveAs.trim(), session.queue); saving = false; saveAs = ""
        }) { Text(stringResource(if (saveAs.trim() in session.collections) R.string.nt_replace else R.string.nt_save)) } })
    server?.let { selected ->
        var url by remember(selected) { mutableStateOf("") }
        var username by remember(selected) { mutableStateOf("") }
        var password by remember(selected) { mutableStateOf("") }
        var connecting by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(false) }
        fun configure(remove: Boolean) {
            connecting = true
            scope.launch {
                try {
                    session.configure(selected == "WebDAV", if (remove) "" else url, username, password)
                    revision++
                    server = null
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { error = true }
                finally { connecting = false }
            }
        }
        AlertDialog(onDismissRequest = { if (!connecting) server = null },
            title = { Text(stringResource(R.string.nt_setup)) },
            text = {
                LazyColumn {
                    item {
                        ActionStrip {
                            for (type in listOf("Navidrome", "WebDAV")) com.nuvio.app.core.ui.Chip(type, selected == type,
                                onClick = { server = type; error = false }, enabled = !connecting)
                        }
                        OutlinedTextField(url, { url = it }, singleLine = true, label = { Text("https://") })
                        OutlinedTextField(username, { username = it }, singleLine = true, label = { Text(stringResource(R.string.nt_user)) })
                        OutlinedTextField(password, { password = it }, singleLine = true, label = { Text(stringResource(R.string.nt_password)) },
                            visualTransformation = PasswordVisualTransformation())
                        if (error) Text(stringResource(R.string.nt_failed))
                        if (connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }, confirmButton = { Button(enabled = url.isNotBlank() && !connecting, onClick = { configure(false) }) {
                Text(stringResource(R.string.nt_connect))
            } }, dismissButton = {
                if (if (selected == "WebDAV") session.hasWeb else session.hasNavi)
                    TextButton(enabled = !connecting, onClick = { configure(true) }) { Text(stringResource(R.string.nt_disconnect)) }
            })
    }
}
