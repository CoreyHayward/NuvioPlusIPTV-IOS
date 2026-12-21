/*
 * Adapted from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.music

import com.nuvio.mobilemedia.R

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.HomeShelf
import kotlin.math.roundToInt
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

@Composable
internal fun MusicDetailScreen(
    state: MusicDetailState,
    onBack: () -> Unit,
    onPlay: (Int) -> Unit,
    onRetry: () -> Unit,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    onLoadMore: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playback by MusicPlayer.state.collectAsState()
    val downloads by MusicDownloads.state.collectAsState()
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.songs.size) {
        if (nearEnd) onLoadMore()
    }
    val playFocus = remember { FocusRequester() }
    val firstTrackFocus = remember { FocusRequester() }
    val compact = LocalConfiguration.current.screenWidthDp < 600
    val folders by MusicDownloads.songFiles.collections.collectAsState()
    val progress = remember(state, downloads, folders) {
        collectionProgress(state.songs, !state.continuation.isNullOrBlank(), downloads,
            musicFolder(state.browseId, state.title), folders)
    }
    LaunchedEffect(state.browseId, state.loading) {
        if (!state.loading && state.songs.isNotEmpty()) {
            runCatching { playFocus.requestFocus() }
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = if (compact) 8.dp else 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)
    ) {
        item(key = "detail-header") {
            MusicDetailHeader(
                state = state,
                playFocus = playFocus,
                firstTrackFocus = firstTrackFocus,
                compact = compact,
                progress = progress,
                onBack = onBack,
                onPlay = { onPlay(0) },
                onDownload = onDownload
            )
        }
        when {
            state.loading -> item(key = "detail-loading") {
                MusicLoading(Modifier.fillMaxWidth().height(240.dp))
            }
            state.error != null -> item(key = "detail-error") {
                MusicErrorState(
                    message = state.error,
                    onRetry = onRetry,
                    modifier = Modifier.fillMaxWidth().height(260.dp)
                )
            }
            state.songs.isEmpty() -> item(key = "detail-empty") {
                MusicEmptyState(
                    title = stringResource(R.string.touch_music_ui_nothing_to_play),
                    message = stringResource(R.string.touch_music_ui_this_page_didn_t_list_any_tracks),
                    modifier = Modifier.fillMaxWidth().height(300.dp)
                )
            }
            else -> {
                itemsIndexed(
                    items = state.songs,
                    key = { index, song -> "${song.videoId}#$index" }
                ) { index, song ->
                    MusicTrackRow(
                        song = song,
                        index = index,
                        isCurrent = playback.song?.videoId == song.videoId,
                        isPlaying = playback.isPlaying && playback.song?.videoId == song.videoId,
                        onClick = { onPlay(index) },
                        compact = compact,
                        modifier = Modifier
                            .padding(horizontal = if (compact) 2.dp else 26.dp)
                            .then(
                                if (index == 0) Modifier.focusRequester(firstTrackFocus)
                                else Modifier
                            )
                    )
                }
                if (state.loadingMore) {
                    item(key = "detail-more") {
                        Box(
                            Modifier.fillMaxWidth().padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.CircularProgressIndicator(
                                color = MusicPalette.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
                if (state.sections.isNotEmpty()) {
                    item(key = "detail-sections") {
                        Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
                    }
                    itemsIndexed(
                        items = state.sections,
                        key = { index, shelf -> "s:${shelf.title}#$index" }
                    ) { _, shelf ->
                        MusicShelfRow(
                            shelf = shelf,
                            onItemClick = { _, index -> onShelfItemClick(shelf, index) },
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicDetailHeader(
    state: MusicDetailState,
    playFocus: FocusRequester,
    firstTrackFocus: FocusRequester,
    compact: Boolean,
    progress: CollectionProgress,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    var backFocused by remember { mutableStateOf(false) }
    val actions: @Composable () -> Unit = {
        MusicDetailActions(state, compact, progress, playFocus, firstTrackFocus, onPlay, onDownload)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 8.dp else 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(if (compact) 44.dp else 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (backFocused) Color.White else MusicPalette.surfaceRaised)
                    .border(
                        2.dp,
                        if (backFocused) Color.White else MusicPalette.border,
                        RoundedCornerShape(50)
                    )
                    .onFocusChanged { backFocused = it.isFocused }
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.touch_action_back),
                    tint = if (backFocused) MusicPalette.background else MusicPalette.text,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.size(14.dp))
            Text(
                text = when (state.type) {
                    BrowseType.ALBUM -> stringResource(R.string.touch_music_ui_album)
                    BrowseType.ARTIST -> stringResource(R.string.touch_music_ui_artist)
                    BrowseType.PLAYLIST -> stringResource(R.string.touch_music_ui_playlist)
                    BrowseType.OTHER -> "Music"
                }.uppercase(),
                color = MusicPalette.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 30.dp)
        ) {
            MusicArtwork(
                url = state.thumbnailUrl,
                modifier = Modifier.size(if (compact) 96.dp else 236.dp),
                cornerRadius = when {
                    state.type == BrowseType.ARTIST && compact -> 48.dp
                    state.type == BrowseType.ARTIST -> 118.dp
                    else -> 16.dp
                },
                iconSize = if (compact) 36.dp else 54.dp,
                artworkPx = 1080
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    color = MusicPalette.text,
                    fontFamily = MusicDisplay,
                    fontSize = if (compact) 20.sp else 40.sp,
                    lineHeight = if (compact) 23.sp else 45.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = if (compact) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                val detailSubtitle = state.subtitle.withoutMusicServiceBrand()
                if (detailSubtitle.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = detailSubtitle,
                        color = MusicPalette.textSecondary,
                        fontSize = if (compact) 13.sp else 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.songs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = pluralStringResource(R.plurals.music_share_track_count, state.songs.size, state.songs.size),
                        color = MusicPalette.textMuted,
                        fontSize = if (compact) 11.sp else 13.sp
                    )
                }
                if (!compact) {
                    Spacer(Modifier.height(22.dp))
                    actions()
                }
            }
        }
        if (compact) {
            Spacer(Modifier.height(12.dp))
            actions()
        }
        state.downloadError?.let {
            Text(it, color = MusicPalette.textSecondary, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(if (compact) 6.dp else 16.dp))
    }
}

@Composable
private fun MusicDetailActions(
    state: MusicDetailState,
    compact: Boolean,
    progress: CollectionProgress,
    playFocus: FocusRequester,
    firstTrackFocus: FocusRequester,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val allDownloaded = progress.total > 0 && !progress.canQueue && progress.completed == progress.total
    var playFocused by remember { mutableStateOf(false) }
    var downloadFocused by remember { mutableStateOf(false) }
    val animatedDownloadProgress by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0f, 1f),
        animationSpec = tween(360),
        label = stringResource(R.string.touch_music_ui_musicdetaildownloadprogress)
    )

    // Keep both actions visible. Long translations or large system text may need a second line.
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(
                    if (playFocused) MusicPalette.text else MusicPalette.accent
                )
                .border(
                    2.dp,
                    if (playFocused) MusicPalette.text else Color.Transparent,
                    RoundedCornerShape(50)
                )
                .focusRequester(playFocus)
                .onFocusChanged { playFocused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        event.key == Key.DirectionDown
                    ) {
                        runCatching { firstTrackFocus.requestFocus() }.isSuccess
                    } else false
                }
                .clickable(enabled = state.songs.isNotEmpty(), onClick = onPlay)
                .heightIn(min = 48.dp)
                .padding(horizontal = if (compact) 16.dp else 24.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = if (playFocused) MusicPalette.background else Color.White,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.touch_action_play),
                color = if (playFocused) MusicPalette.background else Color.White,
                fontSize = if (compact) 14.sp else 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (progress.total > 0 || progress.canQueue) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        when {
                            allDownloaded -> MusicPalette.accentSoft
                            downloadFocused -> MusicPalette.text
                            else -> MusicPalette.surfaceRaised
                        }
                    )
                    .border(
                        2.dp,
                        when {
                            downloadFocused -> MusicPalette.text
                            allDownloaded -> MusicPalette.accent.copy(alpha = 0.55f)
                            else -> MusicPalette.border
                        },
                        RoundedCornerShape(50)
                    )
                    .onFocusChanged { downloadFocused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            event.key == Key.DirectionDown
                        ) {
                            runCatching { firstTrackFocus.requestFocus() }.isSuccess
                        } else false
                    }
                    .clickable(enabled = progress.canQueue && !state.preparingDownload, onClick = onDownload)
            ) {
                if (progress.active || allDownloaded) {
                    Box(Modifier.matchParentSize().clip(RoundedCornerShape(50))) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedDownloadProgress)
                                .background(
                                    when {
                                        allDownloaded ->
                                            MusicPalette.accent.copy(alpha = 0.30f)
                                        downloadFocused ->
                                            MusicPalette.accent.copy(alpha = 0.55f)
                                        else ->
                                            MusicPalette.accent.copy(alpha = 0.35f)
                                    }
                                )
                        )
                    }
                }
                Row(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = if (compact) 16.dp else 22.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (allDownloaded) Icons.Default.DownloadDone
                        else Icons.Default.Download,
                        contentDescription = null,
                        tint = when {
                            downloadFocused -> MusicPalette.background
                            allDownloaded -> MusicPalette.accent
                            else -> MusicPalette.text
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = when {
                            state.preparingDownload -> stringResource(R.string.touch_music_ui_preparing)
                            allDownloaded -> stringResource(R.string.music_dl_downloaded)
                            progress.canQueue && progress.completed == progress.total && state.continuation.isNullOrBlank() ->
                                stringResource(R.string.music_lib_download_all)
                            progress.canQueue && (progress.completed > 0 || progress.active) ->
                                stringResource(R.string.music_dl_rest)
                            progress.canQueue -> stringResource(R.string.music_dl_all)
                            progress.paused -> stringResource(R.string.music_dl_paused)
                            else -> stringResource(R.string.music_dl_downloading_pct, (progress.fraction * 100).roundToInt())
                        },
                        color = when {
                            downloadFocused -> MusicPalette.background
                            allDownloaded -> MusicPalette.accent
                            else -> MusicPalette.text
                        },
                        fontSize = if (compact) 14.sp else 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        LibrarySaveButton(state, firstTrackFocus)
    }
}

/** Save (album) or Follow (artist): puts the page in Music › Library. */
@Composable
private fun LibrarySaveButton(state: MusicDetailState, firstTrackFocus: FocusRequester) {
    if (state.browseId.isBlank() || state.browseId.startsWith("account:")) return
    if (state.type != BrowseType.ALBUM && state.type != BrowseType.ARTIST) return
    val artist = state.type == BrowseType.ARTIST
    val albums by MusicLibrary.albums.collectAsState()
    val artists by MusicLibrary.artists.collectAsState()
    val on = if (artist) artists.any { it.browseId == state.browseId } else albums.any { it.browseId == state.browseId }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .clip(shape)
            .background(
                when {
                    focused -> MusicPalette.text
                    on -> MusicPalette.accentSoft
                    else -> MusicPalette.surfaceRaised
                }
            )
            .border(2.dp, if (focused) MusicPalette.text else if (on) MusicPalette.accent.copy(alpha = 0.55f) else MusicPalette.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                    runCatching { firstTrackFocus.requestFocus() }.isSuccess
                } else false
            }
            .clickable {
                val item = SavedLibraryItem(
                    browseId = state.browseId,
                    title = state.title,
                    subtitle = state.subtitle,
                    thumbnailUrl = state.thumbnailUrl ?: state.songs.firstOrNull()?.thumbnailUrl
                )
                if (artist) MusicLibrary.toggleArtist(item) else MusicLibrary.toggleAlbum(item)
            }
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val tint = when {
            focused -> MusicPalette.background
            on -> MusicPalette.accent
            else -> MusicPalette.text
        }
        Icon(
            if (on) Icons.Default.Check else Icons.Default.Add,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = stringResource(
                when {
                    artist && on -> R.string.music_lib_following
                    artist -> R.string.music_lib_follow
                    on -> R.string.music_lib_saved_on
                    else -> R.string.music_lib_save
                }
            ),
            color = tint,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
