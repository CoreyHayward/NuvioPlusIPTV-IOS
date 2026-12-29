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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class PanelOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

internal data class MusicOwner(val id: Int, val key: Any = Any())

object MobileMedia {
    /** Fixed playback stage, HTTP code and timing only. Never include URLs or account data. */
    @Volatile var report: (String) -> Unit = {}
    var beforeMusic: () -> Unit = {}
    /** The app's download folder (a picked folder's address), for Music's "Save songs to › With your other downloads". */
    @Volatile var downloadsFolder: () -> String? = { null }
    /** Where the phone's own music page opens when Music › Local sends you there (navidrome, webdav, queues); read once. */
    @Volatile var localStart: String? = null
    fun takeLocalStart(): String? = localStart.also { localStart = null }
    private var music: MusicOwner? = null
    private val switching = Mutex()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun pause() { MusicRuntime.current?.musicPlayer?.pause() }

    fun closeMusic(context: Context) {
        val owner = music ?: return
        music = null
        MusicRuntime.current?.close(context.applicationContext)
        io.launch { switching.withLock { YouTubeAccountScopes.closeMusic(owner.key) } }
    }

    fun checkProfile(context: Context, profile: Int, enabled: Boolean) {
        if (!enabled || music?.id != profile) closeMusic(context)
    }

    suspend fun forget(context: Context, profile: Int) {
        withContext(Dispatchers.Main.immediate) {
            if (music?.id == profile) closeMusic(context)
        }
        withContext(Dispatchers.IO) {
            switching.withLock { MediaProfileCleanup(context.applicationContext).removeProfile(profile) }
        }
    }

    /** Draws the app's own Music switches (play while browsing, background play) at the top of the page's ⚙. */
    var musicSwitches: (@Composable () -> Unit)? = null
    /** The app's "All profiles · All devices" line under a setting, on Settings › NuTube and Settings › Music. */
    var appliesTo: (@Composable (title: String, settings: List<String>) -> Unit)? = null

    /** Starts Music for [profile] if it isn't running yet (Settings › Downloads reads its song settings). */
    suspend fun ensureMusic(app: Context, profile: Int): Boolean = switching.withLock {
        if (MusicRuntime.current?.profile == profile) true else startMusic(app, profile)
    }

    /** Starts Music for [profile] (once), like opening the Music page. False if another start replaced it. Call under [switching]. */
    private suspend fun startMusic(app: Context, profile: Int): Boolean {
        checkProfile(app, profile, true)
        val holder = music ?: MusicOwner(profile).also { music = it }
        val scope = withContext(Dispatchers.IO) {
            YouTubeAccountScopes.openMusic(app, profile, holder.key)
        }
        if (music !== holder) return false
        if (MusicRuntime.current == null) {
            val session = MusicRuntime.attach(profile, scope)
            try {
                withContext(Dispatchers.IO) { session.prepare(app) }
                if (music !== holder) return false
                session.musicPlayer.init(app)
            } catch (e: Exception) {
                if (music === holder) closeMusic(app)
                throw e
            }
        }
        return true
    }

    /**
     * The qualities [videoId] can be downloaded in, found the way NuTube's player finds its streams. Works with NuTube
     * closed too (a retry on the Downloads page): the profile's sign-in is opened just for the lookup.
     */
    suspend fun videoDownload(
        context: Context, profile: Int, videoId: String, refused: Set<String> = emptySet(),
    ): VideoDownloadLinks = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val key = Any()
        val job = currentCoroutineContext()
        val opened = switching.withLock {
            if (YouTubeAccountScopes.currentOrNull() != null) false
            else { YouTubeAccountScopes.open(app, profile, key); true }
        }
        try {
            VideoDownloadLookup.find(app, videoId, refused) { job.ensureActive() }
        } finally {
            if (opened) withContext(NonCancellable) {
                switching.withLock { YouTubeAccountScopes.leaveVideos(app, profile, key) }
            }
        }
    }

    /**
     * Settings › NuTube and Settings › Music: the same settings list the page's ⚙ shows, inside the app's settings
     * list (no scrolling of its own). Opens the section's sign-in and storage like the page does, without pausing music.
     */
    @Composable
    fun Options(profile: Int, video: Boolean) = key(profile, video) {
        val app = LocalContext.current.applicationContext
        val owner = remember { PanelOwner() }
        var started by remember { mutableStateOf<Boolean?>(null) }
        DisposableEffect(owner) {
            onDispose {
                owner.viewModelStore.clear()
                if (video) io.launch { switching.withLock { YouTubeAccountScopes.leaveVideos(app, profile, owner) } }
            }
        }
        LaunchedEffect(owner) {
            try {
                switching.withLock {
                    if (video) withContext(Dispatchers.IO) { YouTubeAccountScopes.open(app, profile, owner) }
                    else if (!startMusic(app, profile)) return@LaunchedEffect
                    started = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                started = false
            }
        }
        when (started) {
            null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            false -> Text(stringResource(R.string.mopt_start_failed))
            true -> if (video) {
                // No Home feed: this view model is only for "Clear search history".
                val feed = viewModel<YouTubeViewModel>(viewModelStoreOwner = owner) { YouTubeViewModel(app, loadHome = false) }
                VideoOptions(feed, scroll = false, refreshOnClose = false, inSettings = true)
            } else MusicOptions(appSwitches = false, scroll = false, inSettings = true)
        }
    }

    /** First-time setup: only the section's Google sign-in, without starting its page or its player. */
    @Composable
    fun SignIn(profile: Int, video: Boolean) = key(profile, video) {
        val app = LocalContext.current.applicationContext
        val owner = remember { PanelOwner() }
        var started by remember { mutableStateOf<Boolean?>(null) }
        DisposableEffect(owner) {
            onDispose {
                owner.viewModelStore.clear()
                io.launch {
                    switching.withLock {
                        if (video) YouTubeAccountScopes.leaveVideos(app, profile, owner) else YouTubeAccountScopes.closeMusic(owner)
                    }
                }
            }
        }
        LaunchedEffect(owner) {
            try {
                switching.withLock {
                    withContext(Dispatchers.IO) {
                        if (video) YouTubeAccountScopes.open(app, profile, owner) else YouTubeAccountScopes.openMusic(app, profile, owner)
                    }
                    started = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                started = false
            }
        }
        when (started) {
            null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            false -> Text(stringResource(R.string.mopt_start_failed))
            true -> {
                val accounts = viewModel<YouTubeAccountViewModel>(viewModelStoreOwner = owner) { YouTubeAccountViewModel(app) }
                LaunchedEffect(accounts) { accounts.refresh() }
                Accounts(accounts, if (video) "NuTube" else "Music")
            }
        }
    }

    @Composable
    fun Panel(
        profile: Int,
        video: Boolean,
        resume: String? = null,
        whileBrowsing: Boolean,
        download: (String, String, String) -> Unit,
        save: (String, String, String, String) -> Unit,
        /** The page's name (NuTube or Music) for the heading. */
        title: String,
        /** Back arrow beside the name when the page was opened over another page; null in the menu bar. */
        onBack: (() -> Unit)?,
        personal: @Composable () -> Unit,
    ) {
        val app = LocalContext.current.applicationContext
        var online by rememberSaveable(profile, video) { mutableStateOf(true) }
        val ui = remember(profile, video) { MediaUi() }
        ui.inline = onBack == null
        // The heading: the page's name and its icons, or the page opened from them with a back arrow.
        val panelTitle = when (ui.panel) {
            "Account" -> stringResource(R.string.media_account)
            "Settings" -> stringResource(R.string.media_settings)
            "Party" -> stringResource(R.string.media_party)
            "Queue" -> stringResource(R.string.media_queue)
            "Lyrics" -> stringResource(R.string.media_lyrics)
            "Downloads" -> stringResource(R.string.media_downloads)
            "Drive" -> "Google Drive"
            else -> null
        }
        if (ui.watching && online) {
            // A video is playing: no heading or tabs over it.
        } else if (panelTitle != null) {
            MediaHeader(panelTitle, onBack = { ui.panel = "" })
        } else {
            MediaHeader(title, onBack) {
                MediaIconButton(MediaIcons.Search, stringResource(R.string.media_search)) {
                    online = true; ui.personal = null
                    if (video) ui.searchOpen = !ui.searchOpen else ui.musicTab = MusicTab.SEARCH
                }
                if (!video) MediaIconButton(MediaIcons.Party, stringResource(R.string.media_party)) {
                    online = true; ui.personal = null; ui.panel = "Party"
                }
                MediaIconButton(MediaIcons.Account, stringResource(R.string.media_account)) {
                    online = true; ui.personal = null; ui.panel = "Account"
                }
                MediaIconButton(MediaIcons.Settings, stringResource(R.string.media_settings)) {
                    online = true; ui.personal = null; ui.panel = "Settings"
                }
            }
            // Places to browse only; the page's own saved things (NuTube) or this phone's music come last.
            val local = stringResource(if (video) R.string.media_saved else R.string.media_on_this_phone)
            MediaTabRow {
                if (video) {
                    val tabs = remember { YouTubeSettings.visibleTabs(app) }
                    val current = ui.videoTab ?: tabs.firstOrNull()
                    tabs.forEach { tab ->
                        MediaChip(stringResource(tab.titleRes), online && current == tab && !ui.searchOpen) {
                            online = true; ui.searchOpen = false; ui.videoTab = tab
                        }
                    }
                } else {
                    // Local (downloaded songs, this phone's music and your servers) sits with the other tabs, like the TV.
                    listOf(MusicTab.HOME, MusicTab.EXPLORE, MusicTab.LIBRARY, MusicTab.LOCAL).forEach { tab ->
                        val picked = if (tab == MusicTab.LOCAL) ui.musicTab == tab || ui.personal != null else ui.personal == null && ui.musicTab == tab
                        MediaChip(stringResource(tab.titleRes), picked) {
                            online = true; ui.personal = null; ui.panel = ""; ui.musicTab = tab
                        }
                    }
                }
                if (video) MediaChip(local, !online) { online = false; ui.panel = "" }
            }
        }
        if (if (video) !online else ui.personal != null) {
            // Music › Local's Navidrome, WebDAV and saved queues: the phone's own music page. Back returns to Local.
            if (!video) androidx.activity.compose.BackHandler { ui.personal = null }
            personal()
            return
        }
        val owner = remember(profile, video) { PanelOwner() }
        var started by remember(owner) { mutableStateOf<Boolean?>(null) }
        val keepPlaying by rememberUpdatedState(whileBrowsing)
        DisposableEffect(owner) {
            onDispose {
                owner.viewModelStore.clear()
                if (video) io.launch {
                    switching.withLock { YouTubeAccountScopes.leaveVideos(app, profile, owner) }
                } else if (!keepPlaying) pause()
            }
        }
        LaunchedEffect(owner) {
            try {
                switching.withLock {
                    if (video) {
                        pause()
                        withContext(Dispatchers.IO) { YouTubeAccountScopes.open(app, profile, owner) }
                    } else if (!startMusic(app, profile)) return@LaunchedEffect
                    started = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                started = false
            }
        }
        when (started) {
            null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            false -> Text(stringResource(R.string.mopt_start_failed))
            true -> {
                val accounts = viewModel<YouTubeAccountViewModel>(viewModelStoreOwner = owner) { YouTubeAccountViewModel(app) }
                LaunchedEffect(accounts) { accounts.refresh() }
                if (video) Videos(owner, accounts, download, save, resume, ui)
                else CompositionLocalProvider(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner provides owner) {
                    Music(owner, accounts, ui)
                }
            }
        }
    }
}

@Composable
internal fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically, content)
}

@Composable
internal fun Choice(label: String, selected: Boolean = false, action: () -> Unit) {
    // The app's own chip, so buttons here match the rest of the app (not Android's stock purple chips).
    MediaChip(label, selected, action)
}

@Composable
internal fun Entry(name: String, detail: String? = null, artwork: String? = null,
                   more: (() -> Unit)? = null, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = choose).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (!artwork.isNullOrBlank()) AsyncImage(artwork, null, Modifier.size(94.dp, 58.dp).padding(end = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        if (more != null) TextButton(onClick = more) { Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_lib_more)) }
    }
}

@Composable
internal fun Accounts(accounts: YouTubeAccountViewModel, name: String) {
    val context = LocalContext.current
    val state by accounts.state.collectAsState()
    LazyColumn {
        item {
            Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_x_account, name), style = MaterialTheme.typography.titleLarge)
            if (!state.checked) LinearProgressIndicator()
            state.error?.let { Text(it) }
        }
        items(state.accounts) { account ->
            Entry(account.name, if (account.selected) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_selected) else account.detail) {
                if (!account.selected) accounts.selectAccount(account.id)
            }
        }
        item {
            val code = state.code
            // Open the sign-in page once for each new code, in a browser (never the YouTube app).
            var openedFor by rememberSaveable { mutableStateOf<String?>(null) }
            LaunchedEffect(code) {
                if (code != null && code != openedFor) {
                    openedFor = code
                    state.activateLink?.let { YouTubeSignInReturn.openActivatePage(context, it) }
                }
            }
            if (code != null) {
                val clipboard = LocalClipboardManager.current
                Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_enter_x_at_y, code.toString(), state.url.toString()), style = MaterialTheme.typography.titleMedium)
                Strip {
                    Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_open_activation)) {
                        state.activateLink?.let { YouTubeSignInReturn.openActivatePage(context, it) }
                    }
                    Choice(stringResource(R.string.nutube_copy_code)) { clipboard.setText(AnnotatedString(code)) }
                    Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_cancel)) { accounts.cancelSignIn() }
                }
            } else if (state.checked) Strip {
                Choice(if (state.signedIn) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_add_account) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_youtube_sign_in)) { accounts.startSignIn() }
                if (state.signedIn) Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_sign_out)) { accounts.signOut() }
                Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_refresh)) { if (state.signedIn) accounts.refreshAccountInfo() else accounts.refresh() }
            }
            if (code == null && state.signedIn && state.canShare) {
                val who = stringResource(if (state.shared) R.string.sharing_all_profiles else R.string.sharing_this_profile)
                Entry(stringResource(R.string.account_applies_to), who) { accounts.setShared(!state.shared) }
            }
        }
    }
}
