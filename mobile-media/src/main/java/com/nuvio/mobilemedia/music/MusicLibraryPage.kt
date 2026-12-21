/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.music

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.model.Song
import com.nuvio.mobilemedia.R

/** What Music › Library is narrowed to (the chips under the tab row). */
internal enum class LibraryKind { PLAYLISTS, SONGS, ALBUMS, ARTISTS }

/** The second chip row once a kind is picked. */
private enum class LibrarySub { YOUTUBE, PHONE, DOWNLOADED, SAVED, FROM_SONGS }

internal enum class LibrarySort(val labelRes: Int) {
    RECENT(R.string.music_lib_sort_recent),
    ADDED(R.string.music_lib_sort_added),
    AZ(R.string.music_lib_sort_az),
    PLAYED(R.string.music_lib_sort_played)
}

private enum class SongSort(val labelRes: Int) {
    NEWEST(R.string.music_lib_newest),
    AZ(R.string.music_lib_sort_az),
    ARTIST(R.string.music_lib_by_artist)
}

private enum class EntryType { PLAYLIST, ALBUM, ARTIST }

/** One line of the library list: a playlist, an album or an artist, from YouTube Music or this phone. */
private data class LibraryEntry(
    val key: String,
    val type: EntryType,
    val title: String,
    val detail: String,
    val art: String?,
    val youtube: Boolean,
    val phone: Boolean,
    /** Saved album or followed artist (as opposed to one gathered from your songs). */
    val kept: Boolean,
    val activity: Long,
    val added: Long,
    val plays: Int,
    val open: () -> Unit,
)

/** A song of the library with where it lives. */
private data class LibrarySong(val song: Song, val youtube: Boolean, val phone: Boolean, val downloaded: Boolean)

/** List or grid and the sort, kept on this phone. */
private class LibraryView(context: Context) {
    private val prefs = context.getSharedPreferences("nuvio_music_library_view", Context.MODE_PRIVATE)
    var grid by mutableStateOf(prefs.getBoolean("grid", false))
        private set
    var sort by mutableStateOf(
        runCatching { LibrarySort.valueOf(prefs.getString("sort", null) ?: "") }.getOrDefault(LibrarySort.RECENT)
    )
        private set

    fun toggleGrid() {
        grid = !grid
        prefs.edit().putBoolean("grid", grid).apply()
    }

    fun pick(next: LibrarySort) {
        sort = next
        prefs.edit().putString("sort", next.name).apply()
    }
}

/**
 * Music › Library like YouTube Music's and Spotify's: one list of everything you keep, newest first,
 * with Liked songs, Downloaded and History pinned on top. YouTube and phone items sit in the same list
 * with a small badge saying where they live. Pull down to refresh the YouTube Music part.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun MusicLibraryScreen(
    liked: List<Song>,
    recents: List<Song>,
    playlists: List<StoredPlaylist>,
    accountName: String?,
    accountLiked: List<Song>,
    accountPlaylists: List<MusicAccountPlaylist>,
    accountLoading: Boolean,
    onRefreshAccount: () -> Unit,
    onSignIn: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    onOpenAccountPlaylist: (MusicAccountPlaylist) -> Unit,
    onOpenPlaylist: (StoredPlaylist) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenAlbum: (browseId: String, title: String, artist: String, cover: String?) -> Unit,
    onOpenArtist: (browseId: String, name: String, cover: String?) -> Unit,
    onOpenDownloaded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = remember { LibraryView(context.applicationContext) }
    val downloads by MusicDownloads.state.collectAsState()
    val savedAlbums by MusicLibrary.albums.collectAsState()
    val followed by MusicLibrary.artists.collectAsState()
    var kind by rememberSaveable { mutableStateOf<LibraryKind?>(null) }
    var sub by rememberSaveable { mutableStateOf<LibrarySub?>(null) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var sortSheet by remember { mutableStateOf(false) }
    val menu = LocalTrackMenu.current

    val stats = remember(recents, liked, accountLiked) { runCatching { MusicListeningStore.trackStats() }.getOrDefault(emptyMap()) }
    val downloaded = downloads.completed.map { it.song }
    val downloadedIds = remember(downloaded) { downloaded.mapTo(HashSet()) { it.videoId } }
    val likedSongs = remember(liked, accountLiked, downloadedIds) { mergeLiked(liked, accountLiked, downloadedIds) }
    val librarySongs = remember(likedSongs, downloaded, playlists) {
        val seen = HashSet<String>()
        val out = mutableListOf<LibrarySong>()
        likedSongs.forEach { if (seen.add(it.song.videoId)) out += it }
        downloaded.forEach { if (seen.add(it.videoId)) out += LibrarySong(it, youtube = false, phone = true, downloaded = true) }
        playlists.flatMap { it.songs }.forEach { stored ->
            if (seen.add(stored.videoId)) out += LibrarySong(stored.toSong(), youtube = false, phone = true, downloaded = stored.videoId in downloadedIds)
        }
        out
    }

    // ---- Sub-pages: Liked songs and History ----
    when (page) {
        "liked" -> {
            BackHandler { page = null }
            SongListPage(
                title = stringResource(R.string.music_lib_liked),
                icon = Icons.Default.Favorite,
                brush = Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)),
                songs = likedSongs,
                sourceChips = true,
                onBack = { page = null },
                onPlay = onPlay,
                modifier = modifier,
            )
            return
        }
        "history" -> {
            BackHandler { page = null }
            SongListPage(
                title = stringResource(R.string.music_lib_history),
                icon = Icons.Default.History,
                brush = Brush.linearGradient(listOf(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.primary)),
                songs = recents.map { song ->
                    LibrarySong(song, youtube = song.localUri == null, phone = song.localUri != null, downloaded = song.videoId in downloadedIds)
                },
                sourceChips = false,
                onBack = { page = null },
                onPlay = onPlay,
                modifier = modifier,
            )
            return
        }
    }

    // ---- The list ----
    val kindAlbum = stringResource(R.string.music_lib_kind_album)
    val kindPlaylist = stringResource(R.string.music_lib_kind_playlist)
    val kindArtist = stringResource(R.string.music_lib_kind_artist)
    val you = stringResource(R.string.music_lib_you)
    val followedLabel = stringResource(R.string.music_lib_followed)
    val songCount: (Int) -> String = { n -> context.resources.getQuantityString(R.plurals.music_dl_songs, n, n) }

    val entries = remember(playlists, accountPlaylists, savedAlbums, followed, librarySongs, stats) {
        buildList {
            playlists.forEach { p ->
                val plays = p.songs.sumOf { stats[it.videoId]?.plays ?: 0 }
                val last = p.songs.maxOfOrNull { stats[it.videoId]?.lastPlayedMs ?: 0L } ?: 0L
                add(
                    LibraryEntry(
                        key = "pl:" + p.id, type = EntryType.PLAYLIST, title = p.name,
                        detail = listOf(kindPlaylist, you, songCount(p.songs.size)).joinToString(" · "),
                        art = p.songs.firstOrNull()?.thumbnailUrl, youtube = false, phone = true, kept = true,
                        activity = maxOf(last, p.createdAt), added = p.createdAt, plays = plays,
                        open = { onOpenPlaylist(p) },
                    )
                )
            }
            accountPlaylists.forEachIndexed { index, p ->
                add(
                    LibraryEntry(
                        key = "yt:" + p.id, type = EntryType.PLAYLIST, title = p.title,
                        detail = listOfNotNull(kindPlaylist, p.count?.let(songCount)).joinToString(" · "),
                        art = p.thumbnailUrl, youtube = true, phone = false, kept = true,
                        // YouTube lists them most recent first; keep that order among themselves.
                        activity = -index.toLong(), added = -index.toLong(), plays = 0,
                        open = { onOpenAccountPlaylist(p) },
                    )
                )
            }
            val albumIds = HashSet<String>()
            savedAlbums.forEach { a ->
                albumIds += a.browseId
                val songs = librarySongs.filter { it.song.albumId == a.browseId }
                add(
                    LibraryEntry(
                        key = "al:" + a.browseId, type = EntryType.ALBUM, title = a.title,
                        detail = listOf(kindAlbum, a.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                        art = a.thumbnailUrl, youtube = true, phone = false, kept = true,
                        activity = maxOf(a.addedAt, songs.maxOfOrNull { stats[it.song.videoId]?.lastPlayedMs ?: 0L } ?: 0L),
                        added = a.addedAt, plays = songs.sumOf { stats[it.song.videoId]?.plays ?: 0 },
                        open = { onOpenAlbum(a.browseId, a.title, a.subtitle, a.thumbnailUrl) },
                    )
                )
            }
            // Albums with two or more of your songs show up by themselves.
            librarySongs.filter { !it.song.albumId.isNullOrBlank() && !it.song.albumName.isNullOrBlank() }
                .groupBy { it.song.albumId!! }
                .filter { (id, songs) -> id !in albumIds && songs.size >= 2 }
                .forEach { (id, songs) ->
                    val first = songs.first().song
                    add(
                        LibraryEntry(
                            key = "al:" + id, type = EntryType.ALBUM, title = first.albumName.orEmpty(),
                            detail = listOf(kindAlbum, first.artist).filter { it.isNotBlank() }.joinToString(" · "),
                            art = first.thumbnailUrl, youtube = songs.any { s -> s.youtube }, phone = songs.all { s -> s.phone && !s.youtube },
                            kept = false,
                            activity = songs.maxOf { stats[it.song.videoId]?.lastPlayedMs ?: 0L }, added = 0L,
                            plays = songs.sumOf { stats[it.song.videoId]?.plays ?: 0 },
                            open = { onOpenAlbum(id, first.albumName.orEmpty(), first.artist, first.thumbnailUrl) },
                        )
                    )
                }
            val artistIds = HashSet<String>()
            val byArtist = librarySongs.filter { !songArtistId(it.song).isNullOrBlank() }.groupBy { songArtistId(it.song)!! }
            followed.forEach { a ->
                artistIds += a.browseId
                val songs = byArtist[a.browseId].orEmpty()
                add(
                    LibraryEntry(
                        key = "ar:" + a.browseId, type = EntryType.ARTIST, title = a.title,
                        detail = followedLabel,
                        art = a.thumbnailUrl ?: songs.firstOrNull()?.song?.thumbnailUrl, youtube = false, phone = false, kept = true,
                        activity = maxOf(a.addedAt, songs.maxOfOrNull { stats[it.song.videoId]?.lastPlayedMs ?: 0L } ?: 0L),
                        added = a.addedAt, plays = songs.sumOf { stats[it.song.videoId]?.plays ?: 0 },
                        open = { onOpenArtist(a.browseId, a.title, a.thumbnailUrl) },
                    )
                )
            }
            byArtist.filter { (id, _) -> id !in artistIds }.forEach { (id, songs) ->
                val first = songs.first().song
                val name = first.artists.firstOrNull { it.browseId == id }?.name?.takeIf { it.isNotBlank() }
                    ?: MusicFilters.splitArtistNames(first.artist).firstOrNull() ?: first.artist
                add(
                    LibraryEntry(
                        key = "ar:" + id, type = EntryType.ARTIST, title = name,
                        detail = songCount(songs.size),
                        art = first.thumbnailUrl, youtube = false, phone = false, kept = false,
                        activity = songs.maxOf { stats[it.song.videoId]?.lastPlayedMs ?: 0L }, added = 0L,
                        plays = songs.sumOf { stats[it.song.videoId]?.plays ?: 0 },
                        open = { onOpenArtist(id, name, null) },
                    )
                )
            }
        }
    }

    val wanted = when (kind) {
        LibraryKind.PLAYLISTS -> EntryType.PLAYLIST
        LibraryKind.ALBUMS -> EntryType.ALBUM
        LibraryKind.ARTISTS -> EntryType.ARTIST
        else -> null
    }
    val shown = remember(entries, kind, sub, view.sort) {
        entries
            .filter { e -> wanted == null || e.type == wanted }
            .filter { e ->
                when (sub) {
                    LibrarySub.YOUTUBE -> e.youtube
                    LibrarySub.PHONE -> e.phone
                    LibrarySub.SAVED -> e.kept
                    LibrarySub.FROM_SONGS -> !e.kept
                    else -> true
                }
            }
            .let { list ->
                when (view.sort) {
                    LibrarySort.RECENT -> list.sortedByDescending { it.activity }
                    LibrarySort.ADDED -> list.sortedByDescending { it.added }
                    LibrarySort.AZ -> list.sortedBy { it.title.lowercase() }
                    LibrarySort.PLAYED -> list.sortedByDescending { it.plays }
                }
            }
    }
    val shownSongs = remember(librarySongs, sub, view.sort, stats) {
        librarySongs
            .filter { s ->
                when (sub) {
                    LibrarySub.YOUTUBE -> s.youtube
                    LibrarySub.PHONE -> s.phone
                    LibrarySub.DOWNLOADED -> s.downloaded
                    else -> true
                }
            }
            .let { list ->
                when (view.sort) {
                    LibrarySort.RECENT -> list.sortedByDescending { stats[it.song.videoId]?.lastPlayedMs ?: 0L }
                    LibrarySort.ADDED -> list
                    LibrarySort.AZ -> list.sortedBy { it.song.title.lowercase() }
                    LibrarySort.PLAYED -> list.sortedByDescending { stats[it.song.videoId]?.plays ?: 0 }
                }
            }
    }
    val showPins = (kind == null || kind == LibraryKind.PLAYLISTS) && sub == null
    val columns = if (LocalConfiguration.current.screenWidthDp < 600) 3 else 5

    val likedSources = when {
        likedSongs.any { it.youtube } && likedSongs.any { it.phone } -> stringResource(R.string.music_lib_src_both)
        likedSongs.any { it.youtube } -> stringResource(R.string.music_lib_youtube)
        else -> stringResource(R.string.music_lib_phone)
    }
    val pins = listOf(
        Pin(
            "liked", stringResource(R.string.music_lib_liked),
            stringResource(R.string.music_lib_pin_sub, songCount(likedSongs.size), likedSources),
            Icons.Default.Favorite,
            Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)),
        ) { page = "liked" },
        Pin(
            "downloaded", stringResource(R.string.music_dl_downloaded),
            stringResource(R.string.music_lib_downloaded_sub, songCount(downloaded.size)),
            Icons.Default.Download,
            Brush.linearGradient(listOf(MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary)),
            onOpenDownloaded,
        ),
        Pin(
            "history", stringResource(R.string.music_lib_history), stringResource(R.string.music_lib_history_sub),
            Icons.Default.History,
            Brush.linearGradient(listOf(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.primary)),
        ) { page = "history" },
    )

    // Initial sync and pagination can outlive the visible list. Only a swipe
    // owns the overlay. Let long syncs finish without covering local content.
    var pulled by remember(accountName) { mutableStateOf(false) }
    LaunchedEffect(pulled, accountLoading) {
        if (pulled && accountLoading) delay(25_000L)
        pulled = false
    }
    Box(modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = pulled && accountLoading,
            onRefresh = {
                if (accountName != null) {
                    pulled = true
                    if (!accountLoading) onRefreshAccount()
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                item(key = "chips") {
                    KindChips(kind, sub, onKind = { kind = it; sub = null }, onSub = { sub = if (sub == it) null else it }, onClear = { kind = null; sub = null })
                }
                item(key = "sort") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp)).clickable { sortSheet = true }.padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.SwapVert, null, tint = MusicPalette.textSecondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(view.sort.labelRes), color = MusicPalette.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.weight(1f))
                        if (kind != LibraryKind.SONGS) {
                            IconButton(onClick = view::toggleGrid) {
                                Icon(
                                    if (view.grid) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                                    stringResource(if (view.grid) R.string.music_lib_list else R.string.music_lib_grid),
                                    tint = MusicPalette.textSecondary,
                                )
                            }
                        }
                    }
                }
                if (accountName == null) item(key = "signin") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.music_lib_sign_in_hint), color = MusicPalette.textMuted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = onSignIn) { Text(stringResource(R.string.touch_youtube_sign_in)) }
                    }
                }
                if (kind == LibraryKind.SONGS) {
                    songRows(shownSongs, onPlay = { index -> onPlay(shownSongs.map { it.song }, index) }, onMenu = { menu(it) })
                    if (shownSongs.isEmpty()) item(key = "empty") { EmptyLine() }
                } else if (view.grid) {
                    val tiles: List<@Composable (Modifier) -> Unit> =
                        (if (showPins) pins.map { pin -> @Composable { m: Modifier -> PinTile(pin, m) } } else emptyList()) +
                            shown.map { e -> @Composable { m: Modifier -> EntryTile(e, m) } }
                    tiles.chunked(columns).forEachIndexed { row, cells ->
                        item(key = "grid:$row") {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                cells.forEach { cell -> cell(Modifier.weight(1f)) }
                                repeat(columns - cells.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (shown.isEmpty() && !showPins) item(key = "empty") { EmptyLine() }
                } else {
                    if (showPins) pins.forEach { pin -> item(key = "pin:" + pin.key) { PinRow(pin) } }
                    shown.forEach { e -> item(key = e.key) { EntryRow(e) } }
                    if (shown.isEmpty()) item(key = "empty") {
                        if (accountLoading) EmptyLine(stringResource(R.string.music_lib_loading)) else EmptyLine()
                    }
                }
            }
        }
        NewPlaylistButton(onCreatePlaylist, Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }

    if (sortSheet) {
        LocalSheet(onDismiss = { sortSheet = false }) {
            Text(
                stringResource(R.string.music_lib_sort_by).uppercase(),
                color = MusicPalette.textMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            LibrarySort.entries.forEach { option ->
                CheckRow(stringResource(option.labelRes), option == view.sort) { view.pick(option); sortSheet = false }
            }
        }
    }
}

private fun songArtistId(song: Song): String? =
    song.artistId?.takeIf { it.isNotBlank() } ?: song.artists.firstOrNull()?.browseId?.takeIf { it.isNotBlank() }

/** This phone's likes first (the newest you made here), then YouTube Music's, each song once. */
private fun mergeLiked(local: List<Song>, account: List<Song>, downloaded: Set<String>): List<LibrarySong> {
    val onAccount = account.mapTo(HashSet()) { it.videoId }
    val seen = HashSet<String>()
    val out = mutableListOf<LibrarySong>()
    local.forEach { s ->
        if (seen.add(s.videoId)) out += LibrarySong(s, youtube = s.videoId in onAccount, phone = s.videoId !in onAccount, downloaded = s.videoId in downloaded)
    }
    account.forEach { s ->
        if (seen.add(s.videoId)) out += LibrarySong(s, youtube = true, phone = false, downloaded = s.videoId in downloaded)
    }
    return out
}

private data class Pin(val key: String, val title: String, val sub: String, val icon: ImageVector, val brush: Brush, val open: () -> Unit)

@Composable
private fun KindChips(
    kind: LibraryKind?,
    sub: LibrarySub?,
    onKind: (LibraryKind) -> Unit,
    onSub: (LibrarySub) -> Unit,
    onClear: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (kind == null) {
            LibraryKind.entries.forEach { k -> FilterChip(stringResource(kindLabel(k)), false) { onKind(k) } }
        } else {
            Box(
                Modifier.height(30.dp).clip(CircleShape).border(1.dp, MusicPalette.border, CircleShape).clickable(onClick = onClear).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Close, stringResource(R.string.music_lib_clear), tint = MusicPalette.textSecondary, modifier = Modifier.size(15.dp))
            }
            FilterChip(stringResource(kindLabel(kind)), true, onClear)
            val subs = when (kind) {
                LibraryKind.PLAYLISTS -> listOf(LibrarySub.YOUTUBE to R.string.music_lib_youtube, LibrarySub.PHONE to R.string.music_lib_phone)
                LibraryKind.SONGS -> listOf(
                    LibrarySub.YOUTUBE to R.string.music_lib_youtube,
                    LibrarySub.PHONE to R.string.music_lib_phone,
                    LibrarySub.DOWNLOADED to R.string.music_dl_downloaded,
                )
                LibraryKind.ALBUMS -> listOf(LibrarySub.SAVED to R.string.music_lib_saved, LibrarySub.FROM_SONGS to R.string.music_lib_from_songs)
                LibraryKind.ARTISTS -> listOf(LibrarySub.SAVED to R.string.music_lib_followed, LibrarySub.FROM_SONGS to R.string.music_lib_from_songs)
            }
            subs.forEach { (value, label) -> FilterChip(stringResource(label), sub == value) { onSub(value) } }
        }
    }
}

private fun kindLabel(kind: LibraryKind): Int = when (kind) {
    LibraryKind.PLAYLISTS -> R.string.music_lib_playlists
    LibraryKind.SONGS -> R.string.music_lib_songs
    LibraryKind.ALBUMS -> R.string.music_lib_albums
    LibraryKind.ARTISTS -> R.string.music_lib_artists
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(if (selected) MusicPalette.text else Color.Transparent)
            .border(1.dp, if (selected) MusicPalette.text else MusicPalette.border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) MusicPalette.background else MusicPalette.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun PinBox(pin: Pin, modifier: Modifier, iconSize: Int) {
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(pin.brush), contentAlignment = Alignment.Center) {
        Icon(pin.icon, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(iconSize.dp))
    }
}

@Composable
private fun PinRow(pin: Pin) {
    LineShell(onClick = pin.open) {
        PinBox(pin, Modifier.size(56.dp), 24)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(pin.title, color = MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Check, null, tint = MusicPalette.accent, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(5.dp))
                Text(pin.sub, color = MusicPalette.textMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PinTile(pin: Pin, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = pin.open)) {
        PinBox(pin, Modifier.fillMaxWidth().aspectRatio(1f), 34)
        Spacer(Modifier.height(6.dp))
        Text(pin.title, color = MusicPalette.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(pin.sub, color = MusicPalette.textMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EntryRow(e: LibraryEntry) {
    LineShell(onClick = e.open) {
        MusicArtwork(
            url = e.art,
            modifier = Modifier.size(56.dp),
            cornerRadius = if (e.type == EntryType.ARTIST) 28.dp else 8.dp,
            iconSize = 22.dp,
            artworkPx = 240,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title, color = MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge(e.youtube, e.phone)
                Text(e.detail, color = MusicPalette.textMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun EntryTile(e: LibraryEntry, modifier: Modifier) {
    val artist = e.type == EntryType.ARTIST
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = e.open),
        horizontalAlignment = if (artist) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(if (artist) CircleShape else RoundedCornerShape(8.dp))) {
            MusicArtwork(url = e.art, modifier = Modifier.fillMaxSize(), cornerRadius = 0.dp, iconSize = 28.dp, artworkPx = 360)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            e.title, color = MusicPalette.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = if (artist) TextAlign.Center else TextAlign.Start,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            SourceBadge(e.youtube, e.phone)
            Text(
                if (artist) e.detail else e.detail.substringAfter(" · ", e.detail),
                color = MusicPalette.textMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The small "YT" tag or phone icon saying where an item lives. */
@Composable
private fun SourceBadge(youtube: Boolean, phone: Boolean) {
    if (youtube) {
        Text(
            "YT",
            color = MusicPalette.background,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(MusicPalette.textSecondary).padding(horizontal = 4.dp, vertical = 1.dp),
        )
        Spacer(Modifier.width(5.dp))
    } else if (phone) {
        Icon(Icons.Default.Smartphone, null, tint = MusicPalette.textSecondary, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(5.dp))
    }
}

@Composable
private fun LineShell(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun EmptyLine(text: String = stringResource(R.string.music_lib_empty)) {
    Text(text, color = MusicPalette.textMuted, fontSize = 13.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp))
}

@Composable
private fun NewPlaylistButton(onClick: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .height(48.dp)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(MusicPalette.accent)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.touch_music_ui_new_playlist), color = MaterialTheme.colorScheme.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CheckRow(title: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = if (on) MusicPalette.accent else MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (on) Icon(Icons.Default.Check, null, tint = MusicPalette.accent, modifier = Modifier.size(20.dp))
    }
}

/** Song rows with where each lives and a ⋯ for the song's options. */
@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.songRows(songs: List<LibrarySong>, onPlay: (Int) -> Unit, onMenu: (Song) -> Unit) {
    items(songs.size, key = { "s:" + songs[it].song.videoId + "#" + it }) { index ->
        val item = songs[index]
        val playing by MusicPlayer.state.collectAsState()
        val current = playing.song?.videoId == item.song.videoId
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = { onPlay(index) }, onLongClick = { onMenu(item.song) })
                .padding(start = 16.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MusicArtwork(url = item.song.thumbnailUrl, modifier = Modifier.size(48.dp), cornerRadius = 6.dp, iconSize = 20.dp, artworkPx = 200)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.song.title, color = if (current) MusicPalette.accent else MusicPalette.text,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.downloaded) {
                        Icon(Icons.Default.DownloadDone, null, tint = MusicPalette.accentTeal, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    if (item.phone && !item.youtube) {
                        Icon(Icons.Default.Smartphone, null, tint = MusicPalette.textSecondary, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(item.song.artist, color = MusicPalette.textMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = { onMenu(item.song) }) {
                Icon(Icons.Default.MoreVert, stringResource(R.string.music_lib_song_options), tint = MusicPalette.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** "9 h 12 m" from the songs' own lengths. */
private fun totalLength(songs: List<Song>): Pair<Int, Int>? {
    var seconds = 0L
    songs.forEach { song ->
        val parts = song.durationText?.split(':')?.mapNotNull { it.trim().toIntOrNull() } ?: return@forEach
        seconds += parts.fold(0L) { acc, n -> acc * 60 + n }
    }
    if (seconds <= 0L) return null
    return (seconds / 3600).toInt() to ((seconds % 3600) / 60).toInt()
}

/** Liked songs and History: one list with the header of board L2. */
@Composable
private fun SongListPage(
    title: String,
    icon: ImageVector,
    brush: Brush,
    songs: List<LibrarySong>,
    sourceChips: Boolean,
    onBack: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    modifier: Modifier,
) {
    val menu = LocalTrackMenu.current
    val downloads by MusicDownloads.state.collectAsState()
    var sub by rememberSaveable { mutableStateOf<LibrarySub?>(null) }
    var sort by rememberSaveable { mutableStateOf(SongSort.NEWEST) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortSheet by remember { mutableStateOf(false) }

    val shown = remember(songs, sub, sort, query) {
        songs
            .filter { s ->
                when (sub) {
                    LibrarySub.YOUTUBE -> s.youtube
                    LibrarySub.PHONE -> s.phone
                    LibrarySub.DOWNLOADED -> s.downloaded
                    else -> true
                }
            }
            .filter { s ->
                query.isBlank() || s.song.title.contains(query, ignoreCase = true) || s.song.artist.contains(query, ignoreCase = true) ||
                    s.song.albumName?.contains(query, ignoreCase = true) == true
            }
            .let { list ->
                when (sort) {
                    SongSort.NEWEST -> list
                    SongSort.AZ -> list.sortedBy { it.song.title.lowercase() }
                    SongSort.ARTIST -> list.sortedBy { it.song.artist.lowercase() }
                }
            }
    }
    val plain = shown.map { it.song }
    val downloadable = plain.filter { it.videoId.isNotBlank() && it.localUri == null }
    val missing = downloadable.filter { downloads.entry(it.videoId)?.status != MusicDownloadStatus.COMPLETE }
    val length = totalLength(songs.map { it.song })
    val count = pluralStringResource(R.plurals.music_dl_songs, songs.size, songs.size)
    val ytCount = songs.count { it.youtube }
    val phoneCount = songs.count { it.phone && !it.youtube }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "head") {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(MusicPalette.accent.copy(alpha = 0.30f), Color.Transparent)))
                    .padding(top = 4.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.touch_action_back), tint = MusicPalette.text)
                    }
                    if (searching) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = MusicPalette.text, fontSize = 15.sp),
                            cursorBrush = SolidColor(MusicPalette.accent),
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(MusicPalette.surfaceRaised)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            decorationBox = { field ->
                                if (query.isEmpty()) Text(stringResource(R.string.music_lib_search_in, title), color = MusicPalette.textMuted, fontSize = 15.sp)
                                field()
                            },
                        )
                        IconButton(onClick = { searching = false; query = "" }) {
                            Icon(Icons.Default.Close, stringResource(R.string.music_lib_clear), tint = MusicPalette.textSecondary)
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, stringResource(R.string.music_lib_search_in, title), tint = MusicPalette.textSecondary)
                        }
                        IconButton(onClick = { sortSheet = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.music_lib_more), tint = MusicPalette.textSecondary)
                        }
                    }
                }
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.size(128.dp).shadow(12.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(brush), contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(54.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, color = MusicPalette.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                count,
                                length?.let { (h, m) ->
                                    if (h > 0) stringResource(R.string.music_lib_length_h, h, m) else stringResource(R.string.music_lib_length_m, m)
                                },
                            ).joinToString(" · "),
                            color = MusicPalette.textSecondary, fontSize = 13.sp,
                        )
                        if (sourceChips && ytCount > 0 && phoneCount > 0) {
                            Text(
                                stringResource(R.string.music_lib_split, ytCount, phoneCount),
                                color = MusicPalette.textMuted, fontSize = 12.sp,
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.height(44.dp).clip(CircleShape).background(MusicPalette.accent).clickable(enabled = plain.isNotEmpty()) { onPlay(plain, 0) }
                            .padding(start = 16.dp, end = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.music_dl_play), color = MaterialTheme.colorScheme.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    RoundButton(Icons.Default.Shuffle, stringResource(R.string.music_dl_shuffle), enabled = plain.size > 1) { onPlay(plain.shuffled(), 0) }
                    RoundButton(
                        if (missing.isEmpty() && downloadable.isNotEmpty()) Icons.Default.DownloadDone else Icons.Default.Download,
                        stringResource(R.string.music_lib_download_all),
                        enabled = missing.isNotEmpty(),
                    ) {
                        val collection = if (sourceChips && query.isBlank() && sub == null) {
                            musicFolder("library:liked", title)
                        } else null
                        MusicDownloads.downloadAll(downloadable, collection = collection)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        stringResource(sort.labelRes), color = MusicPalette.textMuted, fontSize = 12.5.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { sortSheet = true }.padding(4.dp),
                    )
                }
                if (sourceChips) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(stringResource(R.string.music_lib_all), sub == null) { sub = null }
                        FilterChip(stringResource(R.string.music_lib_youtube), sub == LibrarySub.YOUTUBE) { sub = LibrarySub.YOUTUBE }
                        FilterChip(stringResource(R.string.music_lib_phone), sub == LibrarySub.PHONE) { sub = LibrarySub.PHONE }
                        FilterChip(stringResource(R.string.music_dl_downloaded), sub == LibrarySub.DOWNLOADED) { sub = LibrarySub.DOWNLOADED }
                    }
                }
            }
        }
        songRows(shown, onPlay = { index -> onPlay(plain, index) }, onMenu = { menu(it) })
        if (shown.isEmpty()) item(key = "empty") { EmptyLine(stringResource(R.string.music_lib_nothing)) }
    }

    if (sortSheet) {
        LocalSheet(onDismiss = { sortSheet = false }) {
            Text(
                stringResource(R.string.music_lib_sort_by).uppercase(),
                color = MusicPalette.textMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            SongSort.entries.forEach { option ->
                CheckRow(stringResource(option.labelRes), option == sort) { sort = option; sortSheet = false }
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(44.dp).clip(CircleShape).background(MusicPalette.surfaceRaised),
    ) {
        Icon(icon, label, tint = if (enabled) MusicPalette.text else MusicPalette.textMuted, modifier = Modifier.size(20.dp))
    }
}
