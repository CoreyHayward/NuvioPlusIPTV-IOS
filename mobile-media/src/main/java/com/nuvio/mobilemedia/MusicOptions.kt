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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

import androidx.compose.ui.text.input.PasswordVisualTransformation

/**
 * Every Music setting. The page's ⚙ and Settings › Music both draw this list, so the two match.
 * [appSwitches]: the app's own Music switches (play while browsing, background play), shown on the page's ⚙;
 * Settings › Music already has them above this list. [scroll]: false inside Settings, whose list already scrolls.
 */
@Composable
internal fun MusicOptions(appSwitches: Boolean = true, scroll: Boolean = true, inSettings: Boolean = false) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val settings = MusicSettings
    val player = MusicPlayer
    val registry = MusicAddonRegistry
    val scrobbler = MusicScrobbler
    LaunchedEffect(app) {
        settings.init(app)
        registry.init(app)
        MusicLosslessOutput.init(app)
        MusicLosslessOutput.refresh()
        scrobbler.init(app)
    }
    val audio by settings.audioQuality.collectAsState()
    val downloadQuality by settings.downloadQuality.collectAsState()
    val autoplay by settings.autoplay.collectAsState()
    val silence by settings.skipSilence.collectAsState()
    val speed by settings.playbackSpeed.collectAsState()
    val fade by settings.fadeSeconds.collectAsState()
    val equalizer by settings.equalizerPreset.collectAsState()
    val prefer by settings.preferAddonSources.collectAsState()
    val addons by registry.configs.collectAsState()
    val account by scrobbler.config.collectAsState()
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    @Composable fun s(id: Int) = stringResource(id)
    // Who the setting above is for and whether other devices get it.
    @Composable fun who(title: Int, key: String) { if (inSettings) MobileMedia.appliesTo?.invoke(s(title), listOf("media:music/$key")) }
    Column(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
        if (appSwitches) MobileMedia.musicSwitches?.invoke()
        // Which rows Music Home shows, and in what order.
        var editHome by remember { mutableStateOf(false) }
        ListItem(
            headlineContent = { Text(s(R.string.mhome_home_rows)) },
            supportingContent = { Text(s(R.string.mhome_home_rows_sub)) },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            modifier = Modifier.clickable { editHome = true },
        )
        if (editHome) MusicTheme { MusicHomeRowsSheet { editHome = false } }
        // Song download folder, Wi-Fi and Google Drive live in Settings › Downloads; so does the download quality, also set below.
        Text(s(R.string.mopt_streaming_quality))
        Strip { MusicAudioQuality.entries.forEach { Choice(s(it.labelRes), it == audio) { player.setAudioQuality(it) } } }
        who(R.string.mopt_streaming_quality, "audio_quality")
        Text(s(R.string.mopt_download_quality))
        Strip { MusicAudioQuality.entries.forEach { Choice(s(it.labelRes), it == downloadQuality) { settings.setDownloadQuality(it) } } }
        who(R.string.mopt_download_quality, "download_quality")
        Toggle(s(R.string.mopt_autoplay), autoplay, player::setAutoplay)
        who(R.string.mopt_autoplay, "autoplay")
        Toggle(s(R.string.mopt_skip_silence), silence, player::setSkipSilence)
        who(R.string.mopt_skip_silence, "skip_silence")
        Text(s(R.string.mopt_speed))
        Strip { listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f).forEach { Choice("$it×", it == speed) { player.setPlaybackSpeed(it) } } }
        who(R.string.mopt_speed, "playback_speed")
        Text(s(R.string.mopt_fade))
        Strip { listOf(0, 1, 2, 3, 4, 5, 8, 10).forEach { Choice(stringResource(R.string.mopt_seconds, it), it == fade) { player.setFadeSeconds(it) } } }
        who(R.string.mopt_fade, "fade_seconds")
        Text(s(R.string.mopt_equalizer))
        Strip { MusicEqualizerPreset.entries.forEach { Choice(s(it.labelRes), it == equalizer) { player.setEqualizerPreset(it) } } }
        who(R.string.mopt_equalizer, "equalizer_preset")
        Text(s(R.string.mopt_music_addons), style = MaterialTheme.typography.titleMedium)
        Toggle(s(R.string.mopt_prefer_addons), prefer, settings::setPreferAddonSources)
        who(R.string.mopt_prefer_addons, "prefer_addon_sources")
        var testStatus by remember { mutableStateOf("") }
        if (testStatus.isNotEmpty()) Text(testStatus)
        val checking = s(R.string.mopt_checking)
        val connected = s(R.string.mopt_connected)
        val unreachable = s(R.string.mopt_unreachable)
        addons.forEach { addon ->
            Toggle(addon.name, addon.enabled) { registry.setEnabled(addon.id, it) }
            Strip {
                addon.qualities.forEach { Choice(it.label, addon.quality == it.value) { registry.setQuality(addon.id, it.value) } }
                Choice(s(R.string.mopt_test_connection)) {
                    if (!busy) scope.launch {
                        busy = true
                        try {
                            testStatus = checking.format(addon.name)
                            val ok = withContext(Dispatchers.IO) { registry.test(addon.baseUrl).isSuccess }
                            testStatus = (if (ok) connected else unreachable).format(addon.name)
                        } finally { busy = false }
                    }
                }
                Confirm(s(R.string.mopt_remove_addon)) { registry.remove(addon.id) }
            }
        }
        SearchBox(url, s(R.string.mopt_manifest_url), { url = it }, s(R.string.mopt_install)) {
            if (!busy && url.isNotBlank()) scope.launch {
                busy = true
                val entered = url.trim()
                error = withContext(Dispatchers.IO) { registry.add(entered).isFailure }
                if (!error) url = ""
                busy = false
            }
        }
        if (busy) LinearProgressIndicator()
        if (error) Text(s(R.string.mopt_connect_failed))
        Text("Last.fm", style = MaterialTheme.typography.titleMedium)
        val clients = library.integrations
        val keys by clients.lastFm.collectAsState()
        if (!keys.ready) ClientForm(false)
        else if (account.configured) {
            Toggle(stringResource(R.string.mopt_scrobble_as, account.username), account.enabled) { scrobbler.setEnabled(app, it) }
            Choice(s(R.string.mopt_disconnect)) { scrobbler.logout(app) }
        } else {
            if (!busy) Confirm(s(R.string.mopt_remove_lastfm_keys)) { clients.store(false, "", "") }
            OutlinedTextField(username, { username = it }, label = { Text(s(R.string.mopt_lastfm_username)) }, singleLine = true)
            OutlinedTextField(password, { password = it }, label = { Text(s(R.string.mopt_lastfm_password)) },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
            Choice(s(R.string.mopt_connect_lastfm)) {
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
            Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.media_party), style = MaterialTheme.typography.titleLarge)
            Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_let_guests_on_your_local_network_request))
            party.error?.let { Text(it) }
            if (party.running) {
                Text(party.url.orEmpty())
                Toggle("Lock queue", party.locked, manager::setLocked)
                Toggle("Approve requests", party.requireApproval, manager::setRequireApproval)
                Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_end_party)) { manager.stop() }
            } else Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_start_party)) { manager.start(app) }
        }
        items(party.pending) { request ->
            Text("${request.guestName} · ${request.song.title}")
            Strip {
                Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_approve)) { manager.approvePending(request.id) }
                Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_decline)) { manager.rejectPending(request.id) }
            }
        }
    }
}

@Composable
internal fun ClientForm(drive: Boolean) {
    var id by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    Text(stringResource(if (drive) R.string.mopt_drive_client_note else R.string.mopt_lastfm_client_note))
    Text(stringResource(R.string.mopt_stored_encrypted), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(id, { id = it }, label = { Text(stringResource(if (drive) R.string.mopt_client_id else R.string.mopt_api_key)) },
        singleLine = true, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(secret, { secret = it }, label = { Text(stringResource(if (drive) R.string.mopt_client_secret else R.string.mopt_shared_secret)) },
        singleLine = true, visualTransformation = PasswordVisualTransformation())
    Button({ library.integrations.store(drive, id, secret); id = ""; secret = "" },
        enabled = id.isNotBlank() && secret.isNotBlank()) { Text(stringResource(R.string.mopt_save_on_device)) }
}
