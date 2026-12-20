/*
 * Adapted from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.youtube

import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.mobilemedia.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage

/** The YouTube page: feeds, search and sign-in, laid out for touch. Playing hands off to Nuvio's own player. */
@Composable
internal fun FeedRows(
    state: YtUiState,
    previewsOn: Boolean,
    resolvePreview: suspend (YtItem) -> YtPlayable?,
    onItem: (YtItem, List<YtItem>) -> Unit,
    onMoreRow: (Int) -> Unit,
) {
    var soundOn by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val screenActive = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val previewPlayer = rememberFeedPreviewPlayer(previewsOn && screenActive)
    val activeKey by rememberActivePreviewKey(
        enabled = previewsOn && screenActive,
        isScrolling = { gridState.isScrollInProgress },
        candidates = { gridState.previewCandidates() },
    )
    // One column on a phone, more on a tablet; each row's title spans the full width.
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 340.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.rows.forEachIndexed { rowIndex, row ->
            if (row.title.isNotBlank()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "h:$rowIndex") {
                    Text(
                        row.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 10.dp),
                    )
                }
            }
            // A row of Shorts is a sideways shelf of tall cards, like the YouTube app (full-width 9:16 cards filled the screen).
            if (row.items.size > 1 && row.items.all { it.isShorts }) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "s:$rowIndex") {
                    ShortsShelf(row.items, row.canLoadMore, { onMoreRow(rowIndex) }) { onItem(it, row.items) }
                }
                return@forEachIndexed
            }
            itemsIndexed(row.items, key = { index, item -> "$VIDEO_KEY_PREFIX$rowIndex:$index:${item.videoId ?: item.title}" }) { index, item ->
                // Ask for the row's next page when you get near its end.
                if (row.canLoadMore && index >= row.items.size - 4) {
                    LaunchedEffect(row.items.size) { onMoreRow(rowIndex) }
                }
                BigVideoCard(
                    item = item,
                    active = activeKey == "$VIDEO_KEY_PREFIX$rowIndex:$index:${item.videoId ?: item.title}",
                    resolvePreview = resolvePreview,
                    previewPlayer = previewPlayer,
                    soundOn = soundOn,
                    onSoundChange = { soundOn = it },
                ) { onItem(item, row.items) }
            }
        }
    }
}

/** The tablet look: each row scrolls sideways, with small cards. */
@Composable
internal fun FeedRowsClassic(state: YtUiState, onItem: (YtItem, List<YtItem>) -> Unit, onMoreRow: (Int) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        itemsIndexed(state.rows) { rowIndex, row ->
            Column {
                Text(row.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
                val listState = rememberLazyListState()
                // Ask for the row's next page when you get near its end.
                LaunchedEffect(listState, row.canLoadMore, row.items.size) {
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                        .collect { last -> if (row.canLoadMore && last >= row.items.size - 4) onMoreRow(rowIndex) }
                }
                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(row.items) { item ->
                        VideoCard(item, Modifier.width(260.dp)) { onItem(item, row.items) }
                    }
                }
            }
        }
    }
}

/** The tablet look for the long feeds: a grid of small cards. */
@Composable
internal fun FeedGridClassic(state: YtUiState, onItem: (YtItem) -> Unit, onMore: () -> Unit) {
    val gridState = rememberLazyGridState()
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(com.nuvio.mobilemedia.videoColumns(
            androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
            YouTubeSettings.posterColumns(androidx.compose.ui.platform.LocalContext.current))),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(state.grid) { item -> VideoCard(item, Modifier.fillMaxWidth()) { onItem(item) } }
        if (state.canLoadMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LaunchedEffect(state.grid.size) { onMore() }
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

/** Your subscribed channels. Wide screens show the highlighted channel's videos beside the list; phones open a channel on tap. */
@Composable
internal fun ChannelsList(state: YtUiState, vm: YouTubeViewModel, split: Boolean, onItem: (YtItem, List<YtItem>) -> Unit) {
    val preview by vm.preview.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(0) }
    LaunchedEffect(state.grid.firstOrNull()?.title, split) {
        if (split) state.grid.getOrNull(selected)?.let(vm::previewChannel)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(listState, state.canLoadMore, state.grid.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.grid.size - 5) vm.loadMore() }
    }
    val channelList: @Composable (Modifier) -> Unit = { m ->
        LazyColumn(m, state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(state.grid) { i, channel ->
                val on = split && selected == i
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (on) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                        .clickable { selected = i; if (split) vm.previewChannel(channel) else vm.open(channel) }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = channel.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp).clip(CircleShape),
                    )
                    Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    if (split) TextButton(onClick = { vm.open(channel) }) { Text(stringResource(R.string.touch_youtube_ui_open)) }
                }
            }
        }
    }
    if (!split) {
        channelList(Modifier.fillMaxSize())
        return
    }
    Row(Modifier.fillMaxSize()) {
        channelList(Modifier.width(300.dp).fillMaxHeight())
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val gridState = rememberLazyGridState()
            LaunchedEffect(gridState, preview.canLoadMore, preview.title) {
                snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                    .collect { last -> if (last >= preview.items.size - 6) vm.previewMore() }
            }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 220.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(preview.items) { item -> VideoCard(item, Modifier.fillMaxWidth()) { onItem(item, preview.items) } }
            }
            if (preview.loading && preview.items.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
internal fun FeedGrid(
    state: YtUiState,
    previewsOn: Boolean,
    resolvePreview: suspend (YtItem) -> YtPlayable?,
    onItem: (YtItem) -> Unit,
    onMore: () -> Unit,
) {
    var soundOn by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val screenActive = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val previewPlayer = rememberFeedPreviewPlayer(previewsOn && screenActive)
    val activeKey by rememberActivePreviewKey(
        enabled = previewsOn && screenActive,
        isScrolling = { gridState.isScrollInProgress },
        candidates = { gridState.previewCandidates() },
    )
    // A page of Shorts (the Shorts search chip) gets tall cards two or more across, like the YouTube app.
    val allShorts = state.grid.isNotEmpty() && state.grid.all { it.isShorts }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = if (allShorts) 150.dp else 340.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (allShorts) 12.dp else 0.dp),
    ) {
        itemsIndexed(state.grid, key = { index, item -> "$VIDEO_KEY_PREFIX$index:${item.videoId ?: item.title}" }) { index, item ->
            if (allShorts) {
                VideoCard(item, Modifier.fillMaxWidth()) { onItem(item) }
                return@itemsIndexed
            }
            BigVideoCard(
                item = item,
                active = activeKey == "$VIDEO_KEY_PREFIX$index:${item.videoId ?: item.title}",
                resolvePreview = resolvePreview,
                previewPlayer = previewPlayer,
                soundOn = soundOn,
                onSoundChange = { soundOn = it },
            ) { onItem(item) }
        }
        if (state.canLoadMore) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "more") {
                LaunchedEffect(state.grid.size) { onMore() }
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

/** A sideways row of tall Shorts cards; asks for more as you near its end. */
@Composable
private fun ShortsShelf(items: List<YtItem>, canLoadMore: Boolean, onMore: () -> Unit, onItem: (YtItem) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(listState, canLoadMore, items.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (canLoadMore && last >= items.size - 4) onMore() }
    }
    LazyRow(
        state = listState,
        modifier = Modifier.padding(bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.videoId ?: it.title }) { item ->
            VideoCard(item, Modifier.width(150.dp)) { onItem(item) }
        }
    }
}

@Composable
private fun VideoCard(item: YtItem, modifier: Modifier, onClick: () -> Unit) {
    val menu = LocalVideoMenu.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = { menu(item) })) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (item.isShorts) 9f / 16f else 16f / 9f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(
                model = item.thumbnail,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            VideoMenuButton(item, Modifier.align(Alignment.TopStart))
            item.badge?.let {
                Text(
                    it,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
            val appContext = LocalContext.current.applicationContext
            val watched = remember(item.videoId) { maxOf(item.percentWatched, YouTubeProgress.localPercent(appContext, item.videoId)) }
            if (watched > 0) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) {
                    Box(Modifier.fillMaxWidth(watched.coerceIn(0, 100) / 100f).height(3.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        item.author?.let {
            Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
