/*
 * Adapted from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.music

import com.nuvio.mobilemedia.R
import com.nuvio.mobilemedia.MediaIcons

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.ShelfLayout
import com.music.bitchord.data.model.Song

@Composable
internal fun MusicHomeScreen(
    state: MusicHomeState,
    recentSongs: List<Song> = emptyList(),
    localPlaylists: List<StoredPlaylist> = emptyList(),
    curation: MusicCuration = MusicCuration(),
    curationLoading: Boolean = false,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    onPlayCurated: (List<Song>, Int) -> Unit = { _, _ -> },
    onOpenLocalPlaylist: (StoredPlaylist) -> Unit = {},
    onOpenRelease: (MusicRelease) -> Unit = {},
    onOpenArtist: (MusicRelatedArtist) -> Unit = {},
    onEditRows: () -> Unit = {},
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasPersonal = recentSongs.isNotEmpty() || localPlaylists.isNotEmpty() || !curation.isEmpty || curationLoading
    when {
        state.loading && state.shelves.isEmpty() && !hasPersonal -> MusicLoading(modifier.fillMaxSize())
        state.error != null && state.shelves.isEmpty() && !hasPersonal ->
            MusicErrorState(state.error, onRetry, modifier)
        state.shelves.isEmpty() && !hasPersonal -> MusicEmptyState(
            title = stringResource(R.string.touch_music_ui_no_music_yet),
            message = stringResource(R.string.touch_music_ui_the_music_service_didn_t_send_anything_back_check_the_connec),
            modifier = modifier
        )
        else -> MusicHomeFeed(
            state = state,
            recentSongs = recentSongs,
            localPlaylists = localPlaylists,
            curation = curation,
            curationLoading = curationLoading,
            onShelfItemClick = onShelfItemClick,
            onPlayCurated = onPlayCurated,
            onOpenLocalPlaylist = onOpenLocalPlaylist,
            onOpenRelease = onOpenRelease,
            onOpenArtist = onOpenArtist,
            onEditRows = onEditRows,
            onLoadMore = onLoadMore,
            modifier = modifier
        )
    }
}

/** One "Made for you" card: a mix, On repeat or Rediscover. */
private data class MadeCard(val key: String, val tag: String, val title: String, val sub: String, val tracks: List<Song>)

@Composable
private fun MusicHomeFeed(
    state: MusicHomeState,
    recentSongs: List<Song>,
    localPlaylists: List<StoredPlaylist>,
    curation: MusicCuration,
    curationLoading: Boolean,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    onPlayCurated: (List<Song>, Int) -> Unit,
    onOpenLocalPlaylist: (StoredPlaylist) -> Unit,
    onOpenRelease: (MusicRelease) -> Unit,
    onOpenArtist: (MusicRelatedArtist) -> Unit,
    onEditRows: () -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = rememberMusicHomeLayout()
    val serviceShown = layout.shows(MusicHomeRow.SERVICE)
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    // The service feed loads more pages only while its rows are on Home.
    LaunchedEffect(nearEnd, state.shelves.size, serviceShown) {
        if (nearEnd && serviceShown) onLoadMore()
    }

    val compact = LocalConfiguration.current.screenWidthDp < 600
    val short = LocalConfiguration.current.screenHeightDp < 560
    val recentTitle = stringResource(R.string.touch_music_ui_recently_played)
    val yourPlaylistsTitle = stringResource(R.string.touch_music_home_your_playlists)
    val playlistTrackLabels = localPlaylists.map {
        stringResource(R.string.touch_music_home_playlist_tracks, it.songs.size)
    }
    val curationBuildingText = stringResource(R.string.touch_music_discover_refreshing)
    val musicVideosTitle = stringResource(R.string.touch_music_ui_music_video)
    val becauseTitles = curation.because.map { feed ->
        stringResource(R.string.touch_music_home_because_you_listened_to, feed.title)
    }
    val releasesTitle = stringResource(R.string.mhome_new_releases)
    val fansTitle = stringResource(R.string.touch_music_discover_fans_also_like)
    val tagMix = stringResource(R.string.mhome_tag_mix)
    val tagRepeat = stringResource(R.string.mhome_tag_repeat)
    val tagForYou = stringResource(R.string.mhome_tag_for_you)
    val tagNew = stringResource(R.string.mhome_tag_new)
    val dailyMixTitles = curation.dailyMixes.mapIndexed { index, _ ->
        stringResource(R.string.touch_music_home_daily_mix_number, index + 1)
    }
    val onRepeatTitle = stringResource(R.string.touch_music_home_on_repeat)
    val onRepeatSub = stringResource(R.string.mhome_on_repeat_sub)
    val rediscoverTitle = stringResource(R.string.mhome_rediscover)
    val rediscoverSub = stringResource(R.string.mhome_rediscover_sub)
    // Discover's mixes, as picture cards.
    val made = buildList {
        curation.discoverWeekly?.takeIf { it.tracks.isNotEmpty() }?.let {
            add(MadeCard("weekly", tagNew, it.name, it.artists.joinToString(", "), it.tracks))
        }
        curation.dailyMixes.forEachIndexed { index, mix ->
            if (mix.tracks.isNotEmpty()) add(MadeCard("mix-${mix.id}", tagMix, dailyMixTitles[index], mix.artists.joinToString(", "), mix.tracks))
        }
        if (curation.onRepeat.isNotEmpty()) add(MadeCard("repeat", tagRepeat, onRepeatTitle, onRepeatSub, curation.onRepeat))
        if (curation.forgotten.isNotEmpty()) add(MadeCard("forgotten", tagForYou, rediscoverTitle, rediscoverSub, curation.forgotten))
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = if (compact || short) 4.dp else 12.dp,
            bottom = 18.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (compact || short) 18.dp else 22.dp)
    ) {
        layout.visible.forEach { row ->
            when (row) {
                MusicHomeRow.JUMP_BACK -> recentSongs.firstOrNull()?.let { song ->
                    item(key = "hero") {
                        JumpBackHero(song, onEditRows,
                            onPlay = { onPlayCurated(recentSongs, 0) },
                            onShuffle = { onPlayCurated(recentSongs.shuffled(), 0) })
                    }
                }
                MusicHomeRow.QUICK_PICKS -> if (curation.quickPicks.isNotEmpty()) item(key = "quick-picks") {
                    QuickPicks(curation.quickPicks, onEditRows) { index -> onPlayCurated(curation.quickPicks, index) }
                }
                MusicHomeRow.MADE_FOR_YOU -> if (made.isNotEmpty()) item(key = "made-for-you") {
                    MadeForYou(made, onEditRows) { card -> onPlayCurated(card.tracks, 0) }
                }
                MusicHomeRow.RECENTS -> if (recentSongs.isNotEmpty()) item(key = "personal-recents") {
                    MusicShelfRow(
                        shelf = HomeShelf(title = recentTitle, items = recentSongs.map { it.toShelfItem() }, layout = ShelfLayout.LIST),
                        compact = compact,
                        onTitleHold = onEditRows,
                        onItemClick = { _, index -> onPlayCurated(recentSongs, index) }
                    )
                }
                MusicHomeRow.PLAYLISTS -> if (localPlaylists.isNotEmpty()) item(key = "personal-playlists") {
                    MusicShelfRow(
                        shelf = HomeShelf(
                            title = yourPlaylistsTitle,
                            items = localPlaylists.mapIndexed { index, playlist ->
                                ShelfItem(
                                    title = playlist.name,
                                    subtitle = playlistTrackLabels[index],
                                    thumbnailUrl = playlist.songs.firstOrNull()?.thumbnailUrl,
                                    videoId = null,
                                    browseId = playlist.id
                                )
                            }
                        ),
                        compact = compact,
                        onTitleHold = onEditRows,
                        onItemClick = { _, index -> localPlaylists.getOrNull(index)?.let(onOpenLocalPlaylist) }
                    )
                }
                MusicHomeRow.BECAUSE -> curation.because.forEachIndexed { index, feed ->
                    if (feed.tracks.isNotEmpty()) item(key = "curated-because-$index") {
                        MusicShelfRow(
                            shelf = curatedSongShelf(becauseTitles[index], feed.tracks),
                            compact = compact,
                            onTitleHold = onEditRows,
                            onItemClick = { _, trackIndex -> onPlayCurated(feed.tracks, trackIndex) }
                        )
                    }
                }
                MusicHomeRow.NEW_RELEASES -> {
                    if (curation.releaseRadar.isNotEmpty()) item(key = "releases") {
                        MusicShelfRow(
                            shelf = HomeShelf(
                                title = releasesTitle,
                                items = curation.releaseRadar.map {
                                    ShelfItem(
                                        title = it.title,
                                        subtitle = listOfNotNull(it.artist.takeIf(String::isNotBlank), it.year?.toString()).joinToString(" · "),
                                        thumbnailUrl = it.thumbnailUrl,
                                        videoId = null,
                                        browseId = it.browseId
                                    )
                                }
                            ),
                            compact = compact,
                            onTitleHold = onEditRows,
                            onItemClick = { _, index -> curation.releaseRadar.getOrNull(index)?.let(onOpenRelease) }
                        )
                    }
                    if (curation.fansAlsoLike.isNotEmpty()) item(key = "fans-also-like") {
                        MusicShelfRow(
                            shelf = HomeShelf(
                                title = fansTitle,
                                items = curation.fansAlsoLike.map {
                                    ShelfItem(title = it.name, subtitle = "", thumbnailUrl = it.thumbnailUrl, videoId = null, browseId = it.browseId)
                                }
                            ),
                            compact = compact,
                            onTitleHold = onEditRows,
                            onItemClick = { _, index -> curation.fansAlsoLike.getOrNull(index)?.let(onOpenArtist) }
                        )
                    }
                }
                MusicHomeRow.MUSIC_VIDEOS -> if (curation.musicVideos.isNotEmpty()) item(key = "curated-music-videos") {
                    MusicShelfRow(
                        shelf = curatedSongShelf(musicVideosTitle, curation.musicVideos),
                        compact = compact,
                        onTitleHold = onEditRows,
                        onItemClick = { _, index -> onPlayCurated(curation.musicVideos, index) }
                    )
                }
                MusicHomeRow.SERVICE -> {
                    // A provider can return several shelves with the same localized title.
                    state.shelves.forEachIndexed { index, shelf ->
                        item(key = "service-home-$index") {
                            MusicShelfRow(
                                shelf = shelf,
                                compact = compact,
                                onTitleHold = onEditRows,
                                onItemClick = { _, itemIndex -> onShelfItemClick(shelf, itemIndex) },
                            )
                        }
                    }
                    if (state.loadingMore) {
                        item(key = "loading-more") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    color = MusicPalette.accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        if (curationLoading) {
            item(key = "curation-building") {
                Text(
                    text = curationBuildingText,
                    color = MusicPalette.textMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 26.dp)
                )
            }
        }
    }
}

/** The big card at the top: the last thing played, with Play and Shuffle. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun JumpBackHero(song: Song, onEditRows: () -> Unit, onPlay: () -> Unit, onShuffle: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val album = song.albumName?.takeIf { it.isNotBlank() }
    Box(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(196.dp).clip(shape)
            .background(MusicPalette.surfaceRaised)
            .combinedClickable(onClick = onPlay, onLongClick = onEditRows)
    ) {
        AsyncImage(
            song.thumbnailUrl, null,
            Modifier.matchParentSize().blur(18.dp),
            contentScale = ContentScale.Crop,
        )
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .45f)))
        Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MusicArtwork(song.thumbnailUrl, Modifier.size(132.dp), cornerRadius = 12.dp, artworkPx = 360)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.touch_music_ui_jump_back_in).uppercase(), color = Color.White.copy(alpha = .8f),
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp, maxLines = 1)
                Text(album ?: song.title, color = Color.White, fontSize = 20.sp, lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(song.artist.takeIf(String::isNotBlank), song.title.takeIf { album != null }).joinToString(" · "),
                    color = Color.White.copy(alpha = .85f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.height(38.dp).clip(RoundedCornerShape(19.dp)).background(MusicPalette.accent)
                            .clickable(onClick = onPlay).padding(start = 12.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(MediaIcons.Play, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.media_play), color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f)).clickable(onClick = onShuffle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MediaIcons.Shuffle, stringResource(R.string.touch_music_ui_shuffle), tint = Color.White,
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowTitle(title: String, onEditRows: () -> Unit, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = onEditRows).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = MusicPalette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) Text(action, Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(6.dp),
            color = MusicPalette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Quick picks: songs two across, Play all on the right. Hold a song for its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickPicks(songs: List<Song>, onEditRows: () -> Unit, onPlay: (Int) -> Unit) {
    val menu = LocalTrackMenu.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RowTitle(stringResource(R.string.touch_music_home_quick_picks), onEditRows,
            stringResource(R.string.touch_music_ui_play_all)) { onPlay(0) }
        songs.take(8).chunked(2).forEachIndexed { rowIndex, pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEachIndexed { column, song ->
                    val index = rowIndex * 2 + column
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .combinedClickable(onClick = { onPlay(index) }, onLongClick = { menu(song) }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MusicArtwork(song.thumbnailUrl, Modifier.size(46.dp), cornerRadius = 8.dp, iconSize = 16.dp, artworkPx = 140)
                        Column(Modifier.weight(1f)) {
                            Text(song.title, color = MusicPalette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = MusicPalette.textSecondary, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Made for you: mixes, On repeat and Rediscover as picture cards. */
@Composable
private fun MadeForYou(cards: List<MadeCard>, onEditRows: () -> Unit, onOpen: (MadeCard) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RowTitle(stringResource(R.string.mhome_made_for_you), onEditRows)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cards, key = { it.key }) { card ->
                Column(Modifier.width(128.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpen(card) },
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.size(128.dp)) {
                        MusicArtwork(card.tracks.firstOrNull()?.thumbnailUrl, Modifier.fillMaxSize(), cornerRadius = 12.dp, artworkPx = 360)
                        Text(card.tag, Modifier.padding(8.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = .6f)).padding(horizontal = 8.dp, vertical = 3.dp),
                            color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Text(card.title, Modifier.padding(top = 4.dp), color = MusicPalette.text, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (card.sub.isNotBlank()) Text(card.sub, color = MusicPalette.textSecondary, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun Song.toShelfItem() = ShelfItem(
    title = title,
    subtitle = artist,
    thumbnailUrl = thumbnailUrl,
    videoId = videoId,
    browseId = null,
    isVideo = isVideo
)

private fun curatedSongShelf(title: String, songs: List<Song>, subtitle: String = "") = HomeShelf(
    title = title,
    subtitle = subtitle,
    items = songs.map { it.toShelfItem() }
)
