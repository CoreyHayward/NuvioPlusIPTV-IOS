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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

import com.music.bitchord.data.model.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Music(owner: PanelOwner, accounts: YouTubeAccountViewModel, ui: MediaUi) {
    val app = LocalContext.current.applicationContext
    val vm = viewModel<MusicViewModel>(viewModelStoreOwner = owner) { MusicViewModel(app) }
    val account by accounts.state.collectAsState()
    val state by vm.state.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val playlists by MusicLibrary.playlists.collectAsState()
    val likes by MusicLibrary.liked.collectAsState()
    val recent by MusicLibrary.recents.collectAsState()
    // Account, Settings and Party open from the page heading; Queue and Lyrics from the player bar.
    var panel by ui::panel
    var selected by remember { mutableStateOf<Song?>(null) }
    var playlist by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var last by remember { mutableStateOf<List<YtAccount>?>(null) }
    val detail = state.detail
    val explore = state.explore
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(account.checked, account.accounts) {
        if (account.checked) {
            if (last != null && last != account.accounts) { vm.closeDetail(); vm.reloadForAccount() }
            last = account.accounts
        }
    }
    LaunchedEffect(state.tab, panel, detail.browseId, explore.selected, playlist) { list.scrollToItem(0) }
    fun back() {
        when {
            panel.isNotEmpty() -> panel = ""
            detail.open -> vm.closeDetail()
            playlist != null -> playlist = null
            else -> vm.closeMood()
        }
    }
    BackHandler(panel.isNotEmpty() || detail.open || playlist != null || explore.selected != null) { back() }
    // The tab picked in the page's tab row (Search comes from the heading's Search button).
    LaunchedEffect(ui.musicTab) {
        if (state.tab == ui.musicTab && !detail.open && playlist == null && explore.selected == null) return@LaunchedEffect
        vm.closeDetail()
        vm.closeMood()
        panel = ""
        playlist = null
        vm.selectTab(ui.musicTab)
    }
    playback.error?.let { Text(it, maxLines = 2) }
    fun LazyListScope.songs(title: String, tracks: List<Song>, remove: String? = null) {
        if (tracks.isEmpty()) return
        item {
            Strip {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Choice("Play all") { vm.play(tracks, 0) }
                Choice("Shuffle") { vm.play(tracks.shuffled(), 0) }
                Choice("Download all") { MusicDownloads.downloadAll(tracks) }
            }
        }
        itemsIndexed(tracks) { index, track ->
            Entry(track.title, track.artist, track.thumbnailUrl, { selected = track }) { vm.play(tracks, index) }
            if (remove != null) Choice("Remove from playlist") { MusicLibrary.removeFromPlaylist(remove, track.videoId) }
        }
    }
    fun LazyListScope.shelves(rows: List<HomeShelf>) {
        rows.forEach { row ->
            item {
                Text(row.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                // A row of covers, like the app's other rows. Long-press a song for its menu.
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(row.items) { index, item ->
                        val song = item.videoId?.let { Song(it, item.title, item.subtitle, item.thumbnailUrl, isVideo = item.isVideo) }
                        Column(Modifier.width(132.dp).combinedClickable(
                            onLongClick = if (song != null) ({ selected = song }) else null,
                        ) {
                            if (song != null) vm.playShelfItem(row, index)
                            else item.browseId?.let { vm.openDetail(it, item.title, item.subtitle, item.thumbnailUrl, BrowseType.OTHER) }
                        }) {
                            AsyncImage(item.thumbnailUrl, null, Modifier.size(132.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            Text(item.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp))
                            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f)) {
    when (panel) {
        "Account" -> Accounts(accounts, "Music")
        "Settings" -> MusicOptions()
        "Party" -> Party()
        "Downloads" -> MusicTransfers()
        "Lyrics" -> Lyrics(owner, playback)
        "Queue" -> Queue(owner, playback, { selected = it }, { panel = "Lyrics" })
        else -> LazyColumn(state = list) {
            when {
                detail.open -> {
                    item {
                        Choice("Back") { vm.closeDetail() }
                        Text(detail.title, style = MaterialTheme.typography.titleLarge)
                        Text(detail.subtitle)
                        if (detail.loading || detail.loadingMore) LinearProgressIndicator()
                        detail.error?.let { Text(it) }
                        if (detail.description.isNotBlank()) Text(detail.description, maxLines = 5)
                        if (detail.songs.isNotEmpty()) Choice("Save as playlist") { MusicLibrary.importPlaylist(detail.title, detail.songs) }
                    }
                    songs("Tracks", detail.songs)
                    if (detail.continuation != null) item { Choice("More tracks") { vm.loadMoreDetail() } }
                    shelves(detail.sections)
                    songs("Suggested", detail.suggested)
                }
                state.tab == MusicTab.SEARCH -> {
                    val search = state.search
                    item {
                        SearchBox(search.query, "Search music", vm::onSearchQueryChanged) { vm.submitSearch() }
                        Strip { SearchFilter.entries.forEach { Choice(it.label, it == search.filter) { vm.setSearchFilter(it) } } }
                        if (search.loading || search.loadingMore) LinearProgressIndicator()
                        search.error?.let { Text(it) }
                        if (!search.submitted) Strip { search.suggestions.forEach { Choice(it) { vm.submitSearch(it) } } }
                    }
                    val rows = if (search.submitted) search.rows + search.addonRows else search.typeahead
                    val tracks = rows.mapNotNull { (it as? SearchResult.Track)?.song ?: (it as? SearchResult.TopTrack)?.song }
                    items(rows) { result ->
                        if (result is SearchResult.Browse) {
                            val item = result.item
                            Entry(item.title, item.subtitle, item.thumbnailUrl) {
                                vm.openDetail(item.browseId, item.title, item.subtitle, item.thumbnailUrl, item.type)
                            }
                        } else {
                            val song = (result as? SearchResult.Track)?.song ?: (result as SearchResult.TopTrack).song
                            Entry(song.title, song.artist, song.thumbnailUrl, { selected = song }) { vm.play(tracks, tracks.indexOf(song)) }
                        }
                    }
                    if (search.continuation != null) item { Choice("More results") { vm.loadMoreSearch() } }
                }
                state.tab == MusicTab.EXPLORE -> {
                    item {
                        if (explore.loading || explore.selectedLoading || explore.extrasLoading) LinearProgressIndicator()
                        (explore.selectedError ?: explore.error)?.let { Text(it) }
                    }
                    if (explore.selected != null) {
                        item { Choice("Back to explore") { vm.closeMood() } }
                        shelves(explore.selectedShelves)
                    } else {
                        explore.sections.forEach { section ->
                            item { Text(section.title, style = MaterialTheme.typography.titleMedium) }
                            items(section.items) { mood -> Entry(mood.title, artwork = mood.thumbnailUrl) { vm.openMood(mood) } }
                        }
                        shelves(explore.charts + explore.releases)
                    }
                }
                state.tab == MusicTab.DISCOVER -> {
                    val picks = state.home.curation
                    item {
                        if (state.home.curationLoading || state.home.loading) LinearProgressIndicator()
                        if (picks.isEmpty) Text("Play and like tracks to build your mixes.")
                    }
                    songs("Quick picks", picks.quickPicks)
                    picks.discoverWeekly?.let { songs(it.name, it.tracks) }
                    picks.dailyMixes.forEach { songs(it.name, it.tracks) }
                    songs("On repeat", picks.onRepeat)
                    songs("Rediscover", picks.forgotten)
                    picks.because.forEach { songs(it.title, it.tracks) }
                    items(picks.releaseRadar) { item -> Entry(item.title, item.artist, item.thumbnailUrl) {
                        vm.openDetail(item.browseId, item.title, item.artist, item.thumbnailUrl, BrowseType.ALBUM)
                    } }
                    items(picks.fansAlsoLike) { item -> Entry(item.name, artwork = item.thumbnailUrl) {
                        vm.openDetail(item.browseId, item.name, "", item.thumbnailUrl, BrowseType.ARTIST)
                    } }
                }
                state.tab == MusicTab.LIBRARY -> {
                    val current = playlists.firstOrNull { it.id == playlist }
                    if (current != null) {
                        item {
                            Choice("All playlists") { playlist = null }
                            SearchBox(name, "Playlist name", { name = it }, "Rename") {
                                if (name.isNotBlank()) MusicLibrary.renamePlaylist(current.id, name.trim())
                            }
                            Confirm("Delete playlist") { MusicLibrary.deletePlaylist(current.id); playlist = null }
                        }
                        songs(current.name, current.songs.map { it.toSong() }, current.id)
                    } else {
                        val library = state.accountLibrary
                        item {
                            // Downloaded songs used to be a chip in the top row.
                            Choice(androidx.compose.ui.res.stringResource(R.string.media_downloads)) { panel = "Downloads" }
                            SearchBox(name, "New playlist", { name = it }, "Create") {
                                if (name.isNotBlank()) { MusicLibrary.createPlaylist(name); name = "" }
                            }
                        }
                        items(playlists) { item -> Entry(item.name, "${item.songs.size} tracks") { playlist = item.id; name = item.name } }
                        item {
                            if (library.loading) LinearProgressIndicator()
                            library.error?.let { Text(it) }
                            if (account.signedIn) Choice("Refresh linked library") { vm.refreshAccountLibrary() }
                        }
                        items(library.playlists) { item -> Entry(item.title, "Account playlist", item.thumbnailUrl) {
                            vm.openDetail("account:playlist:${item.id}", item.title, "", item.thumbnailUrl, BrowseType.PLAYLIST)
                        } }
                        songs("Liked on account", library.liked)
                        songs("Liked", likes.map { it.toSong() })
                        songs("Recently played", recent.map { it.toSong() })
                    }
                }
                else -> {
                    item {
                        if (state.home.loading || state.home.loadingMore) LinearProgressIndicator()
                        state.home.error?.let { Text(it) }
                        Choice("Refresh") { vm.loadHome() }
                    }
                    shelves(state.home.shelves)
                    if (state.home.continuation != null) item { Choice("More music") { vm.loadMoreHome() } }
                }
            }
        }
    }
    }
    // The player bar: what's playing, play/pause and next. Tap it for the queue (and the lyrics from there).
    playback.song?.let { song ->
        if (panel != "Queue" && panel != "Lyrics") Surface(
            onClick = { panel = "Queue" },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(song.thumbnailUrl, null, Modifier.size(44.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ MusicPlayer.toggle() }) {
                    Icon(if (playback.isPlaying) MediaIcons.Pause else MediaIcons.Play,
                        androidx.compose.ui.res.stringResource(if (playback.isPlaying) R.string.media_pause else R.string.media_play))
                }
                IconButton({ MusicPlayer.next() }) {
                    Icon(MediaIcons.Next, androidx.compose.ui.res.stringResource(R.string.media_next))
                }
                IconButton({ selected = song }) {
                    Icon(MediaIcons.More, androidx.compose.ui.res.stringResource(R.string.media_more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    }
    selected?.let { song ->
        var newName by remember(song) { mutableStateOf("") }
        val liked = likes.any { it.videoId == song.videoId }
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(song.title, maxLines = 2) },
            confirmButton = { TextButton({ selected = null }) { Text("Done") } },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Choice(if (liked) "Unlike" else "Like", liked) {
                    val value = MusicLibrary.toggleLike(song)
                    if (account.signedIn) {
                        val accountRepo = MusicAccountRepository
                        scope.launch(Dispatchers.IO) { accountRepo.syncLike(song, value) }
                    }
                }
                Choice("Download") { MusicDownloads.download(song); selected = null }
                Choice("Add to queue") { MusicPlayer.enqueue(song); selected = null }
                Choice("Start radio") { MusicPlayer.startRadio(song); selected = null }
                Choice("Artist") { panel = ""; vm.openArtist(song); selected = null }
                Choice("Album") { panel = ""; vm.openAlbum(song); selected = null }
                Choice("Queue & music video") { panel = "Queue"; vm.play(listOf(song), 0); selected = null }
                SearchBox(newName, "New playlist", { newName = it }, "Add") {
                    if (newName.isNotBlank()) {
                        MusicLibrary.addToPlaylist(MusicLibrary.createPlaylist(newName).id, song)
                        selected = null
                    }
                }
                playlists.forEach { Choice("Add to ${it.name}") { MusicLibrary.addToPlaylist(it.id, song); selected = null } }
            } })
    }
}

@Composable
internal fun Confirm(label: String, run: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Choice(label) { confirm = true }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("$label?") },
        confirmButton = { TextButton({ confirm = false; run() }) { Text("Confirm") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}
