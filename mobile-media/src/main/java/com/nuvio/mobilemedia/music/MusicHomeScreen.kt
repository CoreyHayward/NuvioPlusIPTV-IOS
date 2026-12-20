/*
 * Adapted from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.music

import com.nuvio.mobilemedia.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.ShelfLayout
import com.music.bitchord.data.model.Song
import androidx.compose.ui.res.stringResource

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
            onLoadMore = onLoadMore,
            modifier = modifier
        )
    }
}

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
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.shelves.size) {
        if (nearEnd) onLoadMore()
    }

    val compact = LocalConfiguration.current.screenWidthDp < 600
    val short = LocalConfiguration.current.screenHeightDp < 560
    val jumpBackTitle = stringResource(R.string.touch_music_ui_jump_back_in)
    val yourPlaylistsTitle = stringResource(R.string.touch_music_home_your_playlists)
    val playlistTrackLabels = localPlaylists.map {
        stringResource(R.string.touch_music_home_playlist_tracks, it.songs.size)
    }
    val curationBuildingText = stringResource(R.string.touch_music_discover_refreshing)
    val quickPicksTitle = stringResource(R.string.touch_music_home_quick_picks)
    val onRepeatTitle = stringResource(R.string.touch_music_home_on_repeat)
    val musicVideosTitle = stringResource(R.string.touch_music_ui_music_video)
    val forgottenTitle = stringResource(R.string.touch_music_home_forgotten_favorites)
    val dailyMixTitles = curation.dailyMixes.mapIndexed { index, _ ->
        stringResource(R.string.touch_music_home_daily_mix_number, index + 1)
    }
    val becauseTitles = curation.because.map { feed ->
        stringResource(R.string.touch_music_home_because_you_listened_to, feed.title)
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = if (compact || short) 12.dp else 22.dp,
            bottom = 18.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (compact || short) 14.dp else 18.dp)
    ) {
        if (recentSongs.isNotEmpty()) {
            item(key = "personal-recents") {
                MusicShelfRow(
                    shelf = HomeShelf(
                        title = jumpBackTitle,
                        items = recentSongs.map {
                            ShelfItem(
                                title = it.title,
                                subtitle = it.artist,
                                thumbnailUrl = it.thumbnailUrl,
                                videoId = it.videoId,
                                browseId = null,
                                isVideo = it.isVideo
                            )
                        },
                        layout = ShelfLayout.LIST
                    ),
                    compact = compact,
                    onItemClick = { _, index -> onPlayCurated(recentSongs, index) }
                )
            }
        }
        if (localPlaylists.isNotEmpty()) {
            item(key = "personal-playlists") {
                MusicPlaylistHomeRow(
                    localPlaylists = localPlaylists,
                    title = yourPlaylistsTitle,
                    trackLabels = playlistTrackLabels,
                    compact = compact,
                    onOpenPlaylist = onOpenLocalPlaylist,
                )
            }
        }
        if (curation.quickPicks.isNotEmpty()) {
            item(key = "curated-quick-picks") {
                MusicShelfRow(
                    shelf = curatedSongShelf(quickPicksTitle, curation.quickPicks),
                    compact = compact,
                    onItemClick = { _, index -> onPlayCurated(curation.quickPicks, index) }
                )
            }
        }
        curation.dailyMixes.forEachIndexed { index, mix ->
            item(key = "curated-daily-mix-${mix.id}") {
                MusicShelfRow(
                    shelf = curatedSongShelf(dailyMixTitles[index], mix.tracks, mix.artists.joinToString(" · ")),
                    compact = compact,
                    onItemClick = { _, trackIndex -> onPlayCurated(mix.tracks, trackIndex) }
                )
            }
        }
        if (curation.musicVideos.isNotEmpty()) {
            item(key = "curated-music-videos") {
                MusicShelfRow(
                    shelf = curatedSongShelf(musicVideosTitle, curation.musicVideos),
                    compact = compact,
                    onItemClick = { _, index -> onPlayCurated(curation.musicVideos, index) }
                )
            }
        }
        if (curation.onRepeat.isNotEmpty()) {
            item(key = "curated-on-repeat") {
                MusicShelfRow(
                    shelf = curatedSongShelf(onRepeatTitle, curation.onRepeat),
                    compact = compact,
                    onItemClick = { _, index -> onPlayCurated(curation.onRepeat, index) }
                )
            }
        }
        curation.because.forEachIndexed { index, feed ->
            item(key = "curated-because-$index") {
                MusicShelfRow(
                    shelf = curatedSongShelf(becauseTitles[index], feed.tracks),
                    compact = compact,
                    onItemClick = { _, trackIndex -> onPlayCurated(feed.tracks, trackIndex) }
                )
            }
        }
        if (curation.forgotten.isNotEmpty()) {
            item(key = "curated-forgotten") {
                MusicShelfRow(
                    shelf = curatedSongShelf(forgottenTitle, curation.forgotten),
                    compact = compact,
                    onItemClick = { _, index -> onPlayCurated(curation.forgotten, index) }
                )
            }
        }
        // A provider can return several shelves with the same localized title.
        state.shelves.forEachIndexed { index, shelf ->
            item(key = "service-home-$index") {
                MusicShelfRow(
                    shelf = shelf,
                    compact = compact,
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

@Composable
private fun MusicPlaylistHomeRow(
    localPlaylists: List<StoredPlaylist>,
    title: String,
    trackLabels: List<String>,
    compact: Boolean,
    onOpenPlaylist: (StoredPlaylist) -> Unit,
) {
    MusicShelfRow(
        shelf = HomeShelf(
            title = title,
            items = localPlaylists.mapIndexed { index, playlist ->
                ShelfItem(
                    title = playlist.name,
                    subtitle = trackLabels[index],
                    thumbnailUrl = playlist.songs.firstOrNull()?.thumbnailUrl,
                    videoId = null,
                    browseId = playlist.id
                )
            }
        ),
        compact = compact,
        onItemClick = { _, index -> localPlaylists.getOrNull(index)?.let(onOpenPlaylist) }
    )
}

private fun curatedSongShelf(title: String, songs: List<Song>, subtitle: String = "") = HomeShelf(
    title = title,
    subtitle = subtitle,
    items = songs.map {
        ShelfItem(
            title = it.title,
            subtitle = it.artist,
            thumbnailUrl = it.thumbnailUrl,
            videoId = it.videoId,
            browseId = null,
            isVideo = it.isVideo
        )
    }
)
