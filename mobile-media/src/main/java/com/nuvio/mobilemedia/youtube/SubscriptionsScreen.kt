/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.Choice
import com.nuvio.mobilemedia.MediaIcons
import com.nuvio.mobilemedia.R
import com.nuvio.mobilemedia.Strip

/** The filter chips over the Subscriptions feed, like the YouTube app's. */
private enum class SubsFilter { ALL, VIDEOS, SHORTS, LIVE, UNWATCHED }

/** The chips over one picked channel's videos. */
private enum class ChannelFilter { VIDEOS, SHORTS, LIVE }

private enum class SubsSort { RELEVANT, NEW_ACTIVITY, AZ }

/** How much of a video counts as watched, for the Unwatched chip (same as Settings' Hide watched). */
private const val WATCHED_PERCENT = 90

private fun YtItem.channelKey(): String = previewKey()

/**
 * Subscriptions laid out like the YouTube app: your channels in a row along the top (with a dot for new videos and
 * All at the end), filter chips, then the newest videos with your channels' Shorts as a sideways shelf. Tapping a
 * channel shows just its videos under the row; All opens the full channel list.
 */
@Composable
internal fun SubscriptionsFeed(
    state: YtUiState,
    vm: YouTubeViewModel,
    previewsOn: Boolean,
    resolvePreview: suspend (YtItem) -> YtPlayable?,
    onItem: (YtItem, List<YtItem>) -> Unit,
) {
    val subs = state.subs ?: YtSubsPage()
    // The row: YouTube's top channels first, then every other channel A–Z.
    val strip = remember(subs.topChannels, subs.channels) {
        val top = subs.topChannels.map { it.channelKey() }.toSet()
        subs.topChannels + subs.channels.filter { it.channelKey() !in top }
    }
    var pickedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val picked = pickedKey?.let { key -> strip.firstOrNull { it.channelKey() == key } }

    BackHandler(showAll || picked != null) {
        if (showAll) showAll = false else pickedKey = null
    }
    if (showAll) {
        AllChannels(subs, vm, onBack = { showAll = false }) { channel ->
            pickedKey = channel.channelKey()
            showAll = false
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (strip.isNotEmpty()) {
            ChannelStrip(strip, picked, onPick = { channel ->
                // Tapping the picked channel again goes back to everything, like YouTube.
                pickedKey = if (pickedKey == channel.channelKey()) null else channel.channelKey()
            }, onAll = { showAll = true })
        }
        if (picked != null) {
            PickedChannel(picked, vm, onItem)
        } else {
            LatestFeed(state, subs, vm, previewsOn, resolvePreview, onItem)
        }
    }
}

@Composable
private fun ChannelStrip(channels: List<YtItem>, picked: YtItem?, onPick: (YtItem) -> Unit, onAll: () -> Unit) {
    val listState = rememberLazyListState()
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.Top) {
        LazyRow(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(channels, key = { it.channelKey() }) { channel ->
                val on = picked?.channelKey() == channel.channelKey()
                Column(
                    Modifier.width(64.dp)
                        .alpha(if (picked == null || on) 1f else 0.45f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onPick(channel) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ChannelAvatar(
                        channel, 56,
                        if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape).padding(4.dp) else Modifier,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        channel.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    NewDot(channel.hasNew && !on)
                }
            }
        }
        TextButton(onClick = onAll, modifier = Modifier.padding(top = 18.dp)) {
            Text(stringResource(R.string.nutube_subs_all), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun NewDot(show: Boolean) {
    Box(
        Modifier.size(6.dp).clip(CircleShape)
            .background(if (show) MaterialTheme.colorScheme.primary else Color.Transparent)
    )
}

@Composable
private fun ChannelAvatar(channel: YtItem, size: Int, modifier: Modifier = Modifier) {
    Box(modifier) {
        AsyncImage(
            model = channel.thumbnail,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

/** Everything from your channels: filter chips, then the newest videos with the Shorts shelf after the first one. */
@Composable
private fun LatestFeed(
    state: YtUiState,
    subs: YtSubsPage,
    vm: YouTubeViewModel,
    previewsOn: Boolean,
    resolvePreview: suspend (YtItem) -> YtPlayable?,
    onItem: (YtItem, List<YtItem>) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    var filterName by rememberSaveable { mutableStateOf(SubsFilter.ALL.name) }
    val filter = SubsFilter.valueOf(filterName)
    Box(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
        Strip {
            SubsFilter.entries.forEach { f ->
                Choice(stringResource(f.label()), f == filter) { filterName = f.name }
            }
        }
    }
    val shown = remember(state.grid, subs.shorts, filter) {
        when (filter) {
            SubsFilter.ALL -> state.grid
            SubsFilter.VIDEOS -> state.grid.filter { !it.isShorts && !it.isLive }
            SubsFilter.SHORTS -> (subs.shorts + state.grid.filter { it.isShorts && !it.isLive })
                .distinctBy { it.videoId ?: it.title }
            SubsFilter.LIVE -> state.grid.filter { it.isLive }
            SubsFilter.UNWATCHED -> state.grid.filter {
                maxOf(it.percentWatched, YouTubeProgress.localPercent(app, it.videoId)) < WATCHED_PERCENT
            }
        }
    }
    val shelf = if (filter == SubsFilter.ALL) subs.shorts else emptyList()
    val allShorts = filter == SubsFilter.SHORTS

    var soundOn by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val screenActive = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState().value
        .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val previewPlayer = rememberFeedPreviewPlayer(previewsOn && screenActive && !allShorts)
    val activeKey by rememberActivePreviewKey(
        enabled = previewsOn && screenActive && !allShorts,
        isScrolling = { gridState.isScrollInProgress },
        candidates = { gridState.previewCandidates() },
    )
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = if (allShorts) 150.dp else 340.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (allShorts) 12.dp else 0.dp),
    ) {
        if (shown.isEmpty() && !state.loading && !state.canLoadMore) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                Text(
                    stringResource(R.string.touch_youtube_empty_nothing),
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        itemsIndexed(shown, key = { index, item -> "$VIDEO_KEY_PREFIX$index:${item.videoId ?: item.title}" }) { index, item ->
            if (allShorts) {
                VideoCard(item, Modifier.fillMaxWidth()) { onItem(item, shown) }
                return@itemsIndexed
            }
            Column {
                BigVideoCard(
                    item = item,
                    active = activeKey == "$VIDEO_KEY_PREFIX$index:${item.videoId ?: item.title}",
                    resolvePreview = resolvePreview,
                    previewPlayer = previewPlayer,
                    soundOn = soundOn,
                    onSoundChange = { soundOn = it },
                ) { onItem(item, shown) }
                // Your channels' Shorts sit after the first video, like the YouTube app.
                if (index == 0 && shelf.isNotEmpty()) ShortsSection(stringResource(R.string.nutube_tab_shorts), shelf) { onItem(it, shelf) }
            }
        }
        if (state.canLoadMore) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "more") {
                if (state.moreFailed) TryAgain { vm.loadMore() }
                else {
                    LaunchedEffect(state.grid.size) { vm.loadMore() }
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
        }
    }
}

private fun SubsFilter.label(): Int = when (this) {
    SubsFilter.ALL -> R.string.nutube_search_all
    SubsFilter.VIDEOS -> R.string.nutube_search_videos
    SubsFilter.SHORTS -> R.string.nutube_tab_shorts
    SubsFilter.LIVE -> R.string.nutube_tab_live
    SubsFilter.UNWATCHED -> R.string.nutube_subs_unwatched
}

@Composable
private fun ShortsSection(title: String, items: List<YtItem>, onItem: (YtItem) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 10.dp),
        )
        ShortsShelf(items, canLoadMore = false, onMore = {}, onItem = onItem)
    }
}

/** One channel picked in the row: its name, View channel, Subscribed, then its videos with Videos/Shorts/Live chips. */
@Composable
private fun PickedChannel(channel: YtItem, vm: YouTubeViewModel, onItem: (YtItem, List<YtItem>) -> Unit) {
    val preview by vm.preview.collectAsStateWithLifecycle()
    LaunchedEffect(channel.channelKey()) {
        if (vm.preview.value.key != channel.previewKey()) vm.previewChannel(channel)
    }
    var filterName by rememberSaveable(channel.channelKey()) { mutableStateOf(ChannelFilter.VIDEOS.name) }
    val filter = ChannelFilter.valueOf(filterName)
    val items = if (preview.key == channel.previewKey()) preview.items else emptyList()
    val moreFailed = preview.moreFailed && preview.key == channel.previewKey()
    val videos = items.filter { !it.isShorts && !it.isLive }
    val shorts = items.filter { it.isShorts && !it.isLive }
    val live = items.filter { it.isLive }

    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelAvatar(channel, 44)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(channel.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.nutube_subs_view_channel),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { vm.open(channel) }.padding(vertical = 4.dp),
            )
        }
        channel.channelId?.let { id -> SubscribeButton(id, vm) }
    }
    Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp)) {
        Strip {
            ChannelFilter.entries.forEach { f ->
                val label = when (f) {
                    ChannelFilter.VIDEOS -> R.string.nutube_search_videos
                    ChannelFilter.SHORTS -> R.string.nutube_tab_shorts
                    ChannelFilter.LIVE -> R.string.nutube_tab_live
                }
                Choice(stringResource(label), f == filter) { filterName = f.name }
            }
        }
    }
    if (preview.loading && items.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (filter == ChannelFilter.SHORTS) {
        val gridState = rememberLazyGridState()
        LaunchedEffect(gridState, preview.canLoadMore, moreFailed, items.size) {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .collect { last -> if (!moreFailed && last >= shorts.size - 6) vm.previewMore() }
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 150.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (shorts.isEmpty() && !preview.loading) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyLine() }
            }
            itemsIndexed(shorts, key = { i, it -> "$i:${it.videoId ?: it.title}" }) { _, item ->
                VideoCard(item, Modifier.fillMaxWidth()) { onItem(item, shorts) }
            }
            if (moreFailed) item(span = { GridItemSpan(maxLineSpan) }) { TryAgain { vm.previewMore() } }
        }
        return
    }
    val list = if (filter == ChannelFilter.LIVE) live else videos
    val listState = rememberLazyListState()
    LaunchedEffect(listState, preview.canLoadMore, moreFailed, items.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (!moreFailed && last >= list.size - 4) vm.previewMore() }
    }
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (list.isEmpty() && !preview.loading) item { EmptyLine() }
        itemsIndexed(list, key = { i, it -> "$i:${it.videoId ?: it.title}" }) { index, item ->
            CompactVideoRow(item) { onItem(item, list) }
            // The channel's Shorts as a shelf after its first few videos.
            if (filter == ChannelFilter.VIDEOS && shorts.isNotEmpty() && index == minOf(3, list.size - 1)) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    ShortsSection(stringResource(R.string.nutube_subs_shorts_from, channel.title), shorts) { onItem(it, shorts) }
                }
            }
        }
        if (moreFailed) item { TryAgain { vm.previewMore() } }
        if (preview.loading && list.isNotEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun EmptyLine() {
    Text(
        stringResource(R.string.touch_youtube_empty_nothing),
        modifier = Modifier.padding(16.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Subscribed / Subscribe for one channel. Starts as Subscribed (everything here is a channel you follow). */
@Composable
private fun SubscribeButton(channelId: String, vm: YouTubeViewModel, left: MutableList<String>? = null) {
    var subscribed by remember(channelId) { mutableStateOf(left?.contains(channelId) != true) }
    var busy by remember(channelId) { mutableStateOf(false) }
    val toggle = {
        if (!busy) {
            busy = true
            val want = !subscribed
            vm.setSubscribed(channelId, want) { ok ->
                busy = false
                if (ok) {
                    subscribed = want
                    if (want) left?.remove(channelId) else left?.add(channelId)
                }
            }
        }
    }
    if (subscribed) {
        FilledTonalButton(onClick = toggle, enabled = !busy) {
            Text(stringResource(R.string.touch_youtube_ui_subscribed), maxLines = 1)
        }
    } else {
        Button(onClick = toggle, enabled = !busy) {
            Text(stringResource(R.string.touch_youtube_ui_subscribe), maxLines = 1)
        }
    }
}

/** A video as a list line: thumbnail on the left, title and details beside it (a picked channel's list). */
@Composable
private fun CompactVideoRow(item: YtItem, onClick: () -> Unit) {
    val menu = LocalVideoMenu.current
    val app = LocalContext.current.applicationContext
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { menu(item) })
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Box(Modifier.width(160.dp).height(90.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(item.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            item.badge?.let {
                Text(
                    it,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
            val watched = remember(item.videoId) { maxOf(item.percentWatched, YouTubeProgress.localPercent(app, item.videoId)) }
            if (watched > 0) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) {
                    Box(Modifier.fillMaxWidth(watched.coerceIn(0, 100) / 100f).height(3.dp).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            val details = remember(item.author, item.meta, item.postTime) {
                youtubeCardInfo(item.author, item.meta, item.postTime).details
            }
            details.takeIf { it.isNotBlank() }?.let {
                Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** The full channel list behind All: sort (Most relevant / New activity / A–Z) and Manage to unsubscribe. */
@Composable
private fun AllChannels(subs: YtSubsPage, vm: YouTubeViewModel, onBack: () -> Unit, onPick: (YtItem) -> Unit) {
    var sortName by rememberSaveable { mutableStateOf(SubsSort.RELEVANT.name) }
    val sort = SubsSort.valueOf(sortName)
    var managing by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val left = remember { mutableStateListOf<String>() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(MediaIcons.Back, stringResource(R.string.nutube_subs_back), tint = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                stringResource(R.string.nutube_subs_all_subscriptions),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Choice(stringResource(sort.label()) + "  ▾", true) { sortMenu = true }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SubsSort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(stringResource(s.label()), fontWeight = if (s == sort) FontWeight.Bold else FontWeight.Normal) },
                            onClick = { sortName = s.name; sortMenu = false },
                        )
                    }
                }
            }
            TextButton(onClick = { managing = !managing }) {
                Text(
                    stringResource(if (managing) R.string.nutube_subs_done else R.string.touch_live_tv_ui_manage),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        val sections: List<Pair<String?, List<YtItem>>> = when (sort) {
            SubsSort.RELEVANT ->
                if (subs.topChannels.isEmpty()) listOf(null to subs.channels)
                else listOf(
                    stringResource(R.string.nutube_subs_top_channels) to subs.topChannels,
                    stringResource(R.string.nutube_subs_az) to subs.channels,
                )
            SubsSort.NEW_ACTIVITY -> listOf(null to subs.channels.sortedByDescending { it.hasNew })
            SubsSort.AZ -> listOf(null to subs.channels)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            sections.forEachIndexed { s, (heading, channels) ->
                heading?.let {
                    item(key = "h$s") {
                        Text(
                            it.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
                        )
                    }
                }
                itemsIndexed(channels, key = { i, c -> "$s:$i:${c.channelKey()}" }) { _, channel ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = !managing) { onPick(channel) }
                            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChannelAvatar(channel, 44)
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            if (channel.hasNew) {
                                Text(
                                    stringResource(R.string.nutube_subs_new_videos),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        val id = channel.channelId
                        if (managing && id != null) {
                            SubscribeButton(id, vm, left)
                        } else {
                            NewDot(channel.hasNew)
                        }
                    }
                }
            }
        }
    }
}

private fun SubsSort.label(): Int = when (this) {
    SubsSort.RELEVANT -> R.string.nutube_subs_most_relevant
    SubsSort.NEW_ACTIVITY -> R.string.nutube_subs_new_activity
    SubsSort.AZ -> R.string.nutube_subs_az
}
