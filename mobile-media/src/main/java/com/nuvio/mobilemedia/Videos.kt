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
internal fun Videos(owner: PanelOwner, accounts: YouTubeAccountViewModel, download: Download, save: SaveClip, resume: String?) {
    val app = LocalContext.current.applicationContext
    val feed = viewModel<YouTubeViewModel>(viewModelStoreOwner = owner) { YouTubeViewModel(app) }
    val details = viewModel<YouTubePlayerViewModel>(viewModelStoreOwner = owner) { YouTubePlayerViewModel(app) }
    val state by feed.state.collectAsState()
    val account by accounts.state.collectAsState()
    val error by feed.error.collectAsState()
    val resolving by feed.resolving.collectAsState()
    val menu by feed.menu.collectAsState()
    val suggestions by feed.suggestions.collectAsState()
    val focus = LocalFocusManager.current
    var panel by rememberSaveable { mutableStateOf("") }
    var playing by remember { mutableStateOf<YtPlayable?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val list = rememberLazyGridState()
    val scope = rememberCoroutineScope()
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
    }
    fun choose(it: YtItem, items: List<YtItem>) {
        feed.activate(it, items, ::play)
        if (it.kind != YtKind.VIDEO) scope.launch { list.scrollToItem(0) }
    }
    fun search(text: String) {
        query = text.trim()
        searching = false
        focus.clearFocus()
        if (query.isNotEmpty()) feed.search(query)
        scope.launch { list.scrollToItem(0) }
    }
    LaunchedEffect(feed, resume) {
        if (resume != null) {
            val card = videoCard(resume, "NuTube", null)
            choose(card, listOf(card))
        }
    }
    val video = playing
    if (video != null) {
        Watch(video, feed, details, ::play, download, save) { playing = null }
        return
    }
    BackHandler(panel.isNotEmpty() || feed.canGoBack || searching) {
        when {
            panel.isNotEmpty() -> panel = ""
            searching -> searching = false
            else -> feed.back()
        }
    }
    if (YouTubeSettings.showClock(app) && LocalConfiguration.current.screenWidthDp >= 600) {
        AndroidClock()
    }
    Strip {
        Choice("Account", panel == "Account") { panel = if (panel != "Account") "Account" else "" }
        Choice("Settings", panel == "Settings") { panel = if (panel == "Settings") "" else "Settings" }
        YouTubeSettings.visibleTabs(app).forEach { tab ->
            Choice(tab.title, panel.isEmpty() && state.tab == tab) {
                panel = ""
                searching = false
                query = ""
                feed.selectTab(tab)
                scope.launch { list.scrollToItem(0) }
            }
        }
    }
    when (panel) {
        "Account" -> Accounts(accounts, "NuTube")
        "Settings" -> VideoOptions(feed)
        else -> {
            SearchBox(query, "Search NuTube", { query = it; searching = true; feed.suggest(it) }) { search(query) }
            if (searching) Strip { suggestions.forEach { Choice(it) { search(it) } } }
            if (resolving != null || state.loading || state.loadingMore) LinearProgressIndicator(Modifier.fillMaxWidth())
            val count = videoColumns(LocalConfiguration.current.screenWidthDp, YouTubeSettings.posterColumns(app))
            val across: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan =
                { GridItemSpan(maxLineSpan) }
            LazyVerticalGrid(columns = GridCells.Fixed(count), state = list,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(span = across) { Column {
                    if (feed.canGoBack) Choice("Back") { feed.back() }
                    state.subTitle?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                    (error ?: state.error)?.let { Text(it) }
                    if (!account.signedIn && state.tab.needsSignIn) Choice("Sign in") { panel = "Account" }
                    if (state.tab == YtTab.HOME) {
                        Strip {
                            YouTubeSettings.pinnedPlaylists(app).forEach { (id, title) ->
                                Choice(title) { feed.openPlaylistById(id, title) }
                            }
                        }
                    }
                } }
                fun LazyGridScope.cards(group: List<YtItem>) {
                    items(group) { item ->
                        val progress = remember(item.videoId, item.percentWatched) {
                            maxOf(item.percentWatched, YouTubeProgress.localPercent(app, item.videoId))
                        }
                        val detail = listOfNotNull(item.author, item.meta, item.badge,
                            progress.takeIf { it > 0 }?.let { "$it% watched" }).joinToString(" · ")
                        if (count == 1) {
                            Entry(item.title, detail, item.thumbnail, { feed.openMenu(item) }) { choose(item, group) }
                        } else Column(Modifier.fillMaxWidth().clickable { choose(item, group) }) {
                            AsyncImage(item.thumbnail, null, Modifier.fillMaxWidth().aspectRatio(16f / 9))
                            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton({ feed.openMenu(item) }) { Text("More") }
                        }
                    }
                }
                cards(state.grid)
                state.rows.forEachIndexed { index, row ->
                    item(span = across) { Text(row.title, style = MaterialTheme.typography.titleMedium) }
                    cards(row.items)
                    if (row.canLoadMore) item(span = across) { Choice("More from ${row.title}") { feed.loadMoreRow(index) } }
                }
                if (state.canLoadMore) item(span = across) { Choice("Load more") { feed.loadMore() } }
            }
        }
    }
    menu?.let { m ->
        val item = m.item
        var name by remember(item) { mutableStateOf("") }
        var deleting by remember(item) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = feed::closeMenu, title = { Text(item.title, maxLines = 2) },
            confirmButton = { TextButton(onClick = feed::closeMenu) { Text("Done") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (m.busy || m.loadingPlaylists || m.loadingChannel) LinearProgressIndicator()
                    m.message?.let { Text(it) }
                    item.videoId?.takeIf { item.kind == YtKind.VIDEO }?.let { id ->
                        if (!item.isLive && YouTubeSettings.videoPreviews(app)) MutedPreview(item, feed)
                        ClipActions(id, item.title, item.author.orEmpty(), item.isLive, save, download)
                    }
                    item.channelId?.let { id ->
                        Choice("View channel") { feed.closeMenu(); feed.openChannel(id, item.author ?: item.title) }
                        if (m.subscribed != null) Choice(if (m.subscribed) "Unsubscribe" else "Subscribe") { feed.menuToggleSubscribe() }
                        Choice("Hide channel") { feed.menuBlockChannel() }
                    }
                    if (item.kind == YtKind.PLAYLIST) {
                        Choice(if (m.pinned) "Unpin" else "Pin playlist") { feed.menuTogglePinned() }
                        if (m.signedIn) Choice(if (deleting) "Confirm delete" else "Delete playlist") {
                            if (deleting) feed.menuDeletePlaylist() else deleting = true
                        }
                    }
                    if (m.signedIn) {
                        Choice("Not interested") { feed.menuNotInterested() }
                        m.playlists?.forEach { row -> Choice(row.title, row.contains) { feed.menuTogglePlaylist(row) } }
                        if (m.playlists != null) SearchBox(name, "New playlist", { name = it }, "Create") {
                            if (name.isNotBlank()) { feed.menuCreatePlaylist(name.trim()); name = "" }
                        }
                    }
                }
            })
    }
}

@Composable
internal fun ClipActions(id: String, title: String, channel: String, live: Boolean, save: SaveClip, download: Download) {
    Strip {
        if (!live) Choice("Download") { download(id, title, channel) }
        Choice("Save") { save("saved", id, title, channel) }
        Choice("Watch later") { save("later", id, title, channel) }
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
    if (rows.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Continue watching · NuTube", style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(rows, key = { it.videoId }) { item ->
                Column(Modifier.width(168.dp).clickable { selected = item.videoId }) {
                    AsyncImage(item.posterOrStill, null, Modifier.size(168.dp, 94.dp))
                    LinearProgressIndicator(progress = { item.percent.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    selected?.let { select(it) { selected = null } }
}
