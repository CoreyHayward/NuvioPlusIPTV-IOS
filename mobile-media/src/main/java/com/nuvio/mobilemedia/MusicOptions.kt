/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable
internal fun MusicOptions() {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val settings = MusicSettings
    val player = MusicPlayer
    val audio by settings.audioQuality.collectAsState()
    val download by settings.downloadQuality.collectAsState()
    val autoplay by settings.autoplay.collectAsState()
    val silence by settings.skipSilence.collectAsState()
    val speed by settings.playbackSpeed.collectAsState()
    val fade by settings.fadeSeconds.collectAsState()
    val equalizer by settings.equalizerPreset.collectAsState()
    val wifi by settings.wifiOnlyDownloads.collectAsState()
    val prefer by settings.preferAddonSources.collectAsState()
    val registry = MusicAddonRegistry
    val addons by registry.configs.collectAsState()
    val scrobbler = MusicScrobbler
    val account by scrobbler.config.collectAsState()
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("Streaming quality")
        Strip { MusicAudioQuality.entries.forEach { Choice(it.label, it == audio) { player.setAudioQuality(it) } } }
        Text("Download quality")
        Strip { MusicAudioQuality.entries.forEach { Choice(it.label, it == download) { settings.setDownloadQuality(it) } } }
        Toggle("Wi-Fi only downloads", wifi, settings::setWifiOnlyDownloads)
        Toggle("Autoplay", autoplay, player::setAutoplay)
        Toggle("Skip silence", silence, player::setSkipSilence)
        Text("Playback speed")
        Strip { listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f).forEach { Choice("$it×", it == speed) { player.setPlaybackSpeed(it) } } }
        Text("Fade")
        Strip { listOf(0, 1, 2, 3, 5, 8, 10).forEach { Choice("$it s", it == fade) { player.setFadeSeconds(it) } } }
        Text("Equalizer")
        Strip { MusicEqualizerPreset.entries.forEach { Choice(it.label, it == equalizer) { player.setEqualizerPreset(it) } } }
        Text("Music add-ons", style = MaterialTheme.typography.titleMedium)
        Toggle("Prefer add-on sources", prefer, settings::setPreferAddonSources)
        var testStatus by remember { mutableStateOf("") }
        if (testStatus.isNotEmpty()) Text(testStatus)
        addons.forEach { addon ->
            Toggle(addon.name, addon.enabled) { registry.setEnabled(addon.id, it) }
            Strip {
                addon.qualities.forEach { Choice(it.label, addon.quality == it.value) { registry.setQuality(addon.id, it.value) } }
                Choice("Test connection") {
                    if (!busy) scope.launch {
                        busy = true
                        try {
                            testStatus = "Checking “${addon.name}”…"
                            val ok = withContext(Dispatchers.IO) { registry.test(addon.baseUrl).isSuccess }
                            testStatus = if (ok) "Connected to “${addon.name}”" else "Could not reach “${addon.name}”"
                        } finally { busy = false }
                    }
                }
                Confirm("Remove add-on") { registry.remove(addon.id) }
            }
        }
        SearchBox(url, "Manifest URL", { url = it }, "Install") {
            if (!busy && url.isNotBlank()) scope.launch {
                busy = true
                val entered = url.trim()
                error = withContext(Dispatchers.IO) { registry.add(entered).isFailure }
                if (!error) url = ""
                busy = false
            }
        }
        if (busy) LinearProgressIndicator()
        if (error) Text("Could not connect. Check the details and try again.")
        Text("Last.fm", style = MaterialTheme.typography.titleMedium)
        val clients = library.integrations
        val keys by clients.lastFm.collectAsState()
        if (!keys.ready) ClientForm(false)
        else if (account.configured) {
            Toggle("Scrobble as ${account.username}", account.enabled) { scrobbler.setEnabled(app, it) }
            Choice("Disconnect") { scrobbler.logout(app) }
        } else {
            if (!busy) Confirm("Remove Last.fm API settings") { clients.store(false, "", "") }
            OutlinedTextField(username, { username = it }, label = { Text("Last.fm username") }, singleLine = true)
            OutlinedTextField(password, { password = it }, label = { Text("Last.fm password") },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
            Choice("Connect Last.fm") {
                if (!busy) scope.launch {
                    busy = true
                    try { error = scrobbler.login(app, username, password).isFailure }
                    finally { password = ""; busy = false }
                }
            }
        }
    }
}

@Composable
internal fun Party() {
    val app = LocalContext.current.applicationContext
    val manager = MusicPartyManager
    val party by manager.state.collectAsState()
    LazyColumn {
        item {
            Text("Party", style = MaterialTheme.typography.titleLarge)
            Text("Let guests on your local network request songs. Only share the link with people you trust.")
            party.error?.let { Text(it) }
            if (party.running) {
                Text(party.url.orEmpty())
                Toggle("Lock queue", party.locked, manager::setLocked)
                Toggle("Approve requests", party.requireApproval, manager::setRequireApproval)
                Choice("End party") { manager.stop() }
            } else Choice("Start party") { manager.start(app) }
        }
        items(party.pending) { request ->
            Text("${request.guestName} · ${request.song.title}")
            Strip {
                Choice("Approve") { manager.approvePending(request.id) }
                Choice("Decline") { manager.rejectPending(request.id) }
            }
        }
    }
}

@Composable
internal fun ClientForm(drive: Boolean) {
    var id by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    Text(if (drive) "Use your Google Drive device-flow OAuth client." else "Use your Last.fm API credentials.")
    Text("Stored encrypted for this profile on this device.", style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(id, { id = it }, label = { Text(if (drive) "Client ID" else "API key") },
        singleLine = true, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(secret, { secret = it }, label = { Text(if (drive) "Client secret" else "Shared secret") },
        singleLine = true, visualTransformation = PasswordVisualTransformation())
    Button({ library.integrations.store(drive, id, secret); id = ""; secret = "" },
        enabled = id.isNotBlank() && secret.isNotBlank()) { Text("Save on device") }
}
