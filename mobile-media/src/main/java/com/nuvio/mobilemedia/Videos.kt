/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem

internal typealias SaveClip = (String, String, String, String) -> Unit
internal typealias Download = (String, String, String) -> Unit

internal fun videoCard(id: String, title: String, author: String?, poster: String? = null) =
    YtItem(YtKind.VIDEO, id, title, author, thumbnail = poster, badge = null,
        isLive = false, channelId = null, percentWatched = 0, source = YouTubeMediaItem.fromIds(id, null))

@Composable
internal fun Videos(owner: PanelOwner, accounts: YouTubeAccountViewModel, download: Download, save: SaveClip, resume: String?, ui: MediaUi) {
    val app = LocalContext.current.applicationContext
    val feed = viewModel<YouTubeViewModel>(viewModelStoreOwner = owner) { YouTubeViewModel(app) }
    val details = viewModel<YouTubePlayerViewModel>(viewModelStoreOwner = owner) { YouTubePlayerViewModel(app) }
    val state by feed.state.collectAsState()
    val account by accounts.state.collectAsState()
    val channels = remember(feed, account.accounts) { FeedChannels(feed::feedChannel) }
    val subscriptions = remember(state.subs) {
        state.subs?.channels.orEmpty().mapNotNull { channel ->
            val id = channel.channelId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val image = channel.thumbnail?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            id to FeedChannel(id, channel.title, image)
        }.toMap()
    }
    val error by feed.error.collectAsState()
    val resolving by feed.resolving.collectAsState()
    val menu by feed.menu.collectAsState()
    val suggestions by feed.suggestions.collectAsState()
    val focus = LocalFocusManager.current
    // Account and Settings open from the page heading.
    var panel by ui::panel
    var playing by remember { mutableStateOf<YtPlayable?>(null) }
    var docked by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var previousAccount by remember { mutableStateOf<List<YtAccount>?>(null) }
    LaunchedEffect(account.checked, account.accounts) {
        if (account.checked) {
            if (previousAccount != null && previousAccount != account.accounts) {
                feed.closeMenu()
                feed.selectTab(state.tab)
            }
            previousAccount = account.accounts
        }
    }
    fun play(video: YtPlayable) {
        MobileMedia.beforeMusic()
        MobileMedia.pause()
        save("history", video.videoId, video.title, "")
        playing = video
        docked = false
    }
    fun choose(it: YtItem, items: List<YtItem>) {
        feed.activate(it, items, ::play)
    }
    fun search(text: String) {
        query = text.trim()
        searching = false
        focus.clearFocus()
        if (query.isNotEmpty()) feed.search(query)
    }
    LaunchedEffect(feed, resume) {
        if (resume != null) {
            val card = videoCard(resume, "NuTube", null)
            choose(card, listOf(card))
        }
    }
    val feedScroll = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // The tab picked in the page's tab row.
    LaunchedEffect(ui.videoTab) {
        val tab = ui.videoTab ?: return@LaunchedEffect
        searching = false
        query = ""
        if (tab != state.tab || feed.canGoBack) feed.selectTab(tab)
    }
    val video = playing
    val context = LocalContext.current
    fun closeVideo() {
        playing = null
        docked = false
        WatchScreen.reset(context)
    }
    // Leaving NuTube puts the app's own screen turn back.
    DisposableEffect(Unit) { onDispose { WatchScreen.reset(context) } }
    // The page heading and tabs step aside while a video plays (not while it's shrunk to the bar).
    SideEffect { ui.watching = video != null && !docked }

    // The browsing part: feeds, search, panels. Stays on screen while a video is shrunk to the bar.
    @Composable fun FeedPage() {
        BackHandler(panel.isNotEmpty() || feed.canGoBack || searching || ui.searchOpen) {
            when {
                panel.isNotEmpty() -> panel = ""
                searching -> searching = false
                ui.searchOpen && !feed.canGoBack -> { ui.searchOpen = false; query = "" }
                else -> feed.back()
            }
        }
        if (YouTubeSettings.showClock(app) && LocalConfiguration.current.screenWidthDp >= 600) {
            AndroidClock()
        }
        when (panel) {
            "Account" -> Accounts(accounts, "NuTube")
            "Settings" -> VideoOptions(feed)
            else -> {
                // The search box shows once the heading's Search is pressed (or while a search is shown).
                if (ui.searchOpen || query.isNotEmpty()) {
                    SearchBox(query, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_search_nutube), { query = it; searching = true; feed.suggest(it) }) { search(query) }
                }
                if (searching) Strip { suggestions.forEach { Choice(it) { search(it) } } }
                if (resolving != null || state.loading || state.loadingMore) LinearProgressIndicator(Modifier.fillMaxWidth())
                val compact = LocalConfiguration.current.screenWidthDp < 600
                val previews = YouTubeSettings.videoPreviews(app) && menu == null && !searching && resolving == null
                if (feed.canGoBack) Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.nutube_subs_back)) { feed.back() }
                state.subTitle?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                // YouTube's filter chips over search results; picking one swaps the results in place.
                state.search?.let { search ->
                    Strip {
                        com.nuvio.mobilemedia.youtube.YtSearchFilter.entries.forEach { filter ->
                            Choice(androidx.compose.ui.res.stringResource(filter.labelRes), search.filter == filter) {
                                feed.setSearchFilter(filter)
                            }
                        }
                    }
                }
                (error ?: state.error)?.let { Text(it) }
                if (state.error != null && !state.loading) Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.nutube_try_again)) { feed.retry() }
                if (!account.signedIn && state.tab.needsSignIn) Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_youtube_sign_in)) { panel = "Account" }
                if (state.tab == YtTab.HOME && state.subTitle == null) Strip {
                    YouTubeSettings.pinnedPlaylists(app).forEach { (id, title) ->
                        Choice(title) { feed.openPlaylistById(id, title) }
                    }
                }
                CompositionLocalProvider(
                    LocalVideoMenu provides feed::openMenu,
                    LocalFeedChannels provides channels,
                    LocalFeedSubscriptions provides subscriptions,
                ) {
                    feedScroll.SaveableStateProvider("feed") { key(state.tab, state.subTitle, state.search?.filter) {
                        when {
                            state.isEmpty && !state.loading && state.error == null ->
                                Text(androidx.compose.ui.res.stringResource(R.string.touch_youtube_empty_nothing))
                            // Subscriptions like the YouTube app: your channels along the top, then their videos.
                            state.tab == YtTab.SUBSCRIPTIONS && state.subTitle == null && state.search == null && state.subs != null ->
                                SubscriptionsFeed(state, feed, previews, feed::feedPreview, ::choose)
                            state.grid.isNotEmpty() && compact -> FeedGrid(
                                state, previews, feed::feedPreview, { choose(it, state.grid) }, feed::loadMore)
                            state.grid.isNotEmpty() -> FeedGridClassic(
                                state, { choose(it, state.grid) }, feed::loadMore)
                            compact -> FeedRows(state, previews, feed::feedPreview, ::choose, feed::loadMoreRow)
                            else -> FeedRowsClassic(state, ::choose, feed::loadMoreRow)
                        }
                    } }
                }
            }
        }
        menu?.let { m ->
            val item = m.item
            var name by remember(item) { mutableStateOf("") }
            var deleting by remember(item) { mutableStateOf(false) }
            AlertDialog(onDismissRequest = feed::closeMenu, title = { Text(item.title, maxLines = 2) },
                confirmButton = { TextButton(onClick = feed::closeMenu) { Text(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.nutube_subs_done)) } },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (m.busy || m.loadingPlaylists || m.loadingChannel) LinearProgressIndicator()
                        m.message?.let { Text(it) }
                        item.videoId?.takeIf { item.kind == YtKind.VIDEO }?.let { id ->
                            if (!item.isLive && YouTubeSettings.videoPreviews(app)) MutedPreview(item, feed)
                            ClipActions(id, item.title, item.author.orEmpty(), item.isLive, save, download)
                        }
                        item.channelId?.let { id ->
                            Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.nutube_subs_view_channel)) { feed.closeMenu(); feed.openChannel(id, item.author ?: item.title) }
                            if (m.subscribed != null) Choice(if (m.subscribed) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_unsubscribe) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_youtube_ui_subscribe)) { feed.menuToggleSubscribe() }
                            Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_hide_channel)) { feed.menuBlockChannel() }
                        }
                        if (item.kind == YtKind.PLAYLIST) {
                            Choice(if (m.pinned) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_unpin) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_pin_playlist)) { feed.menuTogglePinned() }
                            if (m.signedIn) Choice(if (deleting) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_confirm_delete) else androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_music_ui_delete_playlist)) {
                                if (deleting) feed.menuDeletePlaylist() else deleting = true
                            }
                        }
                        if (item.kind == YtKind.VIDEO) Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_not_interested)) { feed.menuNotInterested() }
                        if (m.signedIn) {
                            m.playlists?.forEach { row -> Choice(row.title, row.contains) { feed.menuTogglePlaylist(row) } }
                            if (m.playlists != null) SearchBox(name, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_music_ui_new_playlist), { name = it }, androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_create)) {
                                if (name.isNotBlank()) { feed.menuCreatePlaylist(name.trim()); name = "" }
                            }
                        }
                    }
                })
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (video == null || docked) Column(Modifier.weight(1f)) { FeedPage() }
        if (video != null) Watch(video, feed, details, ::play, download, save, docked = docked,
            dock = { if (video.isShorts && !video.isLive) closeVideo() else docked = true },
            expand = { docked = false }, close = ::closeVideo)
    }
}

@Composable
internal fun ClipActions(id: String, title: String, channel: String, live: Boolean, save: SaveClip, download: Download) {
    Strip {
        if (!live) Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_dl_download)) { download(id, title, channel) }
        Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.music_lib_save)) { save("saved", id, title, channel) }
        Choice(androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.touch_media_watch_later)) { save("later", id, title, channel) }
    }
}

@Composable
internal fun SearchBox(value: String, label: String, update: (String) -> Unit,
                       button: String = "Search", run: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value, update, Modifier.weight(1f), label = { Text(label) }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { run() }))
        TextButton(onClick = run) { Text(button) }
    }
}

/** A profile-specific, local-only read. Opening Home does not attach MediaServiceCore. */
@Composable
fun ContinueVideos(profile: Int, select: @Composable (String, () -> Unit) -> Unit) = key(profile) {
    val app = LocalContext.current.applicationContext
    var selected by remember { mutableStateOf<String?>(null) }
    val revision by YouTubeSettings.homeRowChanges.collectAsState()
    val rows by produceState(emptyList<YouTubeHistoryItem>(), profile, revision, selected) {
        value = withContext(Dispatchers.IO) {
            if (YouTubeSettings.homeEnabled(app, profile)) YouTubeProgress.unfinished(app, profile)
            else emptyList()
        }
    }
    // Home's NuTube row: thumbnails with time left and a progress line, like the main Continue Watching row.
    if (rows.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.nutube_cw_title), style = MaterialTheme.typography.titleLarge,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text("NuTube", Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.primary).padding(horizontal = 8.dp, vertical = 2.dp),
                color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(rows, key = { it.videoId }) { item ->
                val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                Column(Modifier.width(200.dp).clip(shape).clickable { selected = item.videoId },
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.size(200.dp, 112.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        AsyncImage(item.posterOrStill, null, Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        val left = ((item.durationMs - item.positionMs) / 60_000L).toInt()
                        if (item.durationMs > 0 && left > 0) Text(
                            stringResource(R.string.nutube_cw_left, left),
                            Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 9.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .8f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelSmall,
                        )
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp)
                            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = .25f))) {
                            Box(Modifier.fillMaxWidth(item.percent.coerceIn(0, 100) / 100f).fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary))
                        }
                    }
                    Text(item.title, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item.channel?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    selected?.let { select(it) { selected = null } }
}
