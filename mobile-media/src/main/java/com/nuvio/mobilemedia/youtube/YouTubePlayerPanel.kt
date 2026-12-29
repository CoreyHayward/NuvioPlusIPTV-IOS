/*
 * Adapted from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.youtube

import com.nuvio.mobilemedia.R

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.compose.ui.res.stringResource

private enum class PanelMode { MAIN, PLAYLISTS, COMMENTS, REPLIES, QUALITY, SPEED }

/** The speeds to pick from, the same as on the TV. */
private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private fun speedText(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed.toString().trimEnd('0')}×"

/**
 * What you can do about the video that's playing: like, subscribe, save, read comments. A side sheet on wide
 * screens and a bottom sheet on phones. Tapping outside it, or Back, closes it.
 */
@Composable
internal fun YouTubePlayerPanel(videoId: String, vm: YouTubePlayerViewModel, player: androidx.media3.exoplayer.ExoPlayer, commentsFirst: Boolean = false, playlistsFirst: Boolean = false, live: Boolean = false, onDismiss: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var mode by remember(videoId) { mutableStateOf(when { commentsFirst -> PanelMode.COMMENTS; playlistsFirst -> PanelMode.PLAYLISTS; else -> PanelMode.MAIN }) }
    LaunchedEffect(mode) {
        when (mode) {
            PanelMode.PLAYLISTS -> vm.loadPlaylists()
            PanelMode.COMMENTS -> if (state.comments.isEmpty()) vm.loadComments(state.info?.commentsKey == null)
            else -> Unit
        }
    }
    BackHandler {
        when (mode) {
            PanelMode.MAIN -> onDismiss()
            PanelMode.REPLIES -> { vm.clearReplies(); mode = PanelMode.COMMENTS }
            else -> mode = PanelMode.MAIN
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = onDismiss)
        )
        Surface(
            modifier = Modifier
                .align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter)
                .then(if (wide) Modifier.fillMaxHeight().widthIn(max = 440.dp) else Modifier.fillMaxWidth().height(maxHeight * 0.75f))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {},
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            shape = if (wide) RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp) else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(Modifier.fillMaxSize().then(if (wide) Modifier.statusBarsPadding() else Modifier).navigationBarsPadding()) {
                    Header(videoId, state.info, mode) {
                        when (mode) {
                            PanelMode.MAIN -> onDismiss()
                            PanelMode.REPLIES -> { vm.clearReplies(); mode = PanelMode.COMMENTS }
                            else -> mode = PanelMode.MAIN
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (mode) {
                            PanelMode.MAIN -> Main(state, vm, player, live, onPlaylists = { mode = PanelMode.PLAYLISTS }, onComments = { mode = PanelMode.COMMENTS }, onQuality = { mode = PanelMode.QUALITY }, onSpeed = { mode = PanelMode.SPEED })
                            PanelMode.QUALITY -> Quality(player)
                            PanelMode.SPEED -> Speed(player)
                            PanelMode.PLAYLISTS -> Playlists(state, vm)
                            PanelMode.COMMENTS -> Comments(state, vm, onReplies = { key -> vm.loadReplies(key); mode = PanelMode.REPLIES })
                            PanelMode.REPLIES -> Replies(state, vm)
                        }
                    }
                    state.message?.let {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = vm::clearMessage) { Text(stringResource(R.string.touch_action_ok)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(videoId: String, info: YtVideoInfo?, mode: PanelMode, onBack: () -> Unit) {
    val context = LocalContext.current
    val shareLabel = stringResource(R.string.touch_music_ui_share)
    Row(
        Modifier.fillMaxWidth().padding(16.dp, 16.dp, 16.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (mode != PanelMode.MAIN) TextButton(onClick = onBack) { Text(stringResource(R.string.touch_action_back)) }
        info?.authorImage?.let {
            AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(
                when (mode) {
                    PanelMode.MAIN -> info?.title ?: stringResource(R.string.touch_youtube_ui_loading)
                    PanelMode.PLAYLISTS -> stringResource(R.string.touch_youtube_ui_save_to_playlist)
                    PanelMode.COMMENTS -> stringResource(R.string.touch_detail_comments_title)
                    PanelMode.REPLIES -> stringResource(R.string.touch_youtube_ui_replies)
                    PanelMode.QUALITY -> stringResource(R.string.touch_player_toolbar_button_quality)
                    PanelMode.SPEED -> stringResource(R.string.mopt_speed)
                },
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
            )
            if (mode == PanelMode.MAIN && info != null) {
                Text(
                    listOfNotNull(info.author, info.subscribers).joinToString("  ·  "),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (mode == PanelMode.MAIN) {
            IconButton(
                onClick = {
                    com.nuvio.mobilemedia.sharePlainText(
                        context = context,
                        chooserTitle = shareLabel,
                        text = "https://www.youtube.com/watch?v=$videoId",
                    )
                },
            ) {
                Icon(Icons.Filled.Share, contentDescription = shareLabel)
            }
        }
    }
}

@Composable
private fun Main(state: YtPlayerState, vm: YouTubePlayerViewModel, player: androidx.media3.exoplayer.ExoPlayer, live: Boolean, onPlaylists: () -> Unit, onComments: () -> Unit, onQuality: () -> Unit, onSpeed: () -> Unit) {
    val info = state.info
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action(
                label = if (info?.likeCount != null) androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_like_x, info.likeCount.toString()) else stringResource(R.string.touch_music_ui_like),
                highlighted = info?.liked == true,
                modifier = Modifier.weight(1f),
                onClick = vm::toggleLike,
            )
            Action(label = stringResource(R.string.touch_youtube_ui_dislike), highlighted = info?.disliked == true, modifier = Modifier.weight(1f), onClick = vm::toggleDislike)
        }
        Action(
            label = if (info?.subscribed == true) stringResource(R.string.touch_youtube_ui_subscribed) else stringResource(R.string.touch_youtube_ui_subscribe),
            detail = info?.author,
            highlighted = info?.subscribed == true,
            onClick = vm::toggleSubscribe,
        )
        run {
            val pinned = player.pinnedHeight()
            val playing = player.videoFormat?.height?.takeIf { it > 0 }
            Action(
                label = stringResource(R.string.touch_player_toolbar_button_quality),
                detail = if (pinned > 0) YouTubeSettings.qualityLabel(pinned) else stringResource(R.string.touch_youtube_settings_auto) + (playing?.let { " (${it}p)" } ?: ""),
                onClick = onQuality,
            )
        }
        // A live stream can't play faster than it's made.
        if (!live) Action(label = stringResource(R.string.mopt_speed), detail = speedText(player.playbackParameters.speed), onClick = onSpeed)
        Action(label = stringResource(R.string.touch_youtube_ui_save_to_playlist), onClick = onPlaylists)
        if (info?.commentsKey != null || info?.newestCommentsKey != null) Action(label = stringResource(R.string.touch_detail_comments_title), onClick = onComments)
        Action(label = stringResource(R.string.touch_youtube_ui_hide_this_channel), detail = stringResource(R.string.touch_youtube_ui_keeps_it_off_the_youtube_page), onClick = vm::hideChannel)
        if (!state.signedIn) {
            Text(
                stringResource(R.string.touch_youtube_ui_sign_in_on_the_youtube_page_to_like_subscribe_or_save),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun Action(label: String, modifier: Modifier = Modifier, detail: String? = null, highlighted: Boolean = false, onClick: () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** How fast the video plays. The watch page remembers it for the next videos. */
@Composable
private fun Speed(player: androidx.media3.exoplayer.ExoPlayer) {
    var speed by remember(player) { mutableStateOf(player.playbackParameters.speed) }
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(SPEEDS) { choice ->
            Action(label = speedText(choice), highlighted = speed == choice, onClick = { player.setPlaybackSpeed(choice); speed = choice })
        }
    }
}

@Composable
private fun Quality(player: androidx.media3.exoplayer.ExoPlayer) {
    val context = LocalContext.current.applicationContext
    var version by remember(player) { mutableStateOf(0) }
    androidx.compose.runtime.DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { version++ }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val heights = remember(version) { player.availableHeights() }
    val pinned = player.pinnedHeight()
    var codec by remember { mutableStateOf(YouTubeSettings.codecPreference(context)) }
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(stringResource(R.string.touch_stream_info_codec), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YouTubeSettings.codecChoices.forEach { choice ->
                    FilterChip(
                        selected = codec == choice,
                        onClick = {
                            codec = choice
                            YouTubeSettings.setCodecPreference(context, choice)
                            player.applyCodecPreference(context)
                            // Pick the same size again so it's in the new codec.
                            if (player.pinnedHeight() > 0) player.selectQuality(context, player.pinnedHeight())
                            version++
                        },
                        label = { Text(YouTubeSettings.codecLabel(choice)) },
                    )
                }
            }
            Text(stringResource(R.string.touch_youtube_ui_size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        }
        item {
            Action(label = stringResource(R.string.touch_youtube_settings_auto), highlighted = pinned == 0, onClick = { player.selectQuality(context, 0); version++ })
        }
        items(heights) { h ->
            Action(label = YouTubeSettings.qualityLabel(h), highlighted = pinned == h, onClick = { player.selectQuality(context, h); version++ })
        }
    }
}

@Composable
private fun Playlists(state: YtPlayerState, vm: YouTubePlayerViewModel) {
    val rows = state.playlists
    when {
        !state.signedIn -> Centered(stringResource(R.string.touch_youtube_ui_sign_in_on_the_youtube_page_to_save_videos))
        rows == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        rows.isEmpty() -> Centered(stringResource(R.string.touch_youtube_ui_you_don_t_have_any_playlists_yet))
        else -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            items(rows) { row ->
                Row(
                    Modifier.fillMaxWidth().clickable { vm.togglePlaylist(row) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = row.contains, onCheckedChange = { vm.togglePlaylist(row) })
                    Text(row.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Comments(state: YtPlayerState, vm: YouTubePlayerViewModel, onReplies: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.touch_live_tv_ui_sort_by), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilterChip(selected = state.commentsSort == 0, onClick = { vm.loadComments(newest = false) }, label = { Text(stringResource(R.string.touch_settings_stream_badge_position_top)) })
            FilterChip(selected = state.commentsSort == 1, onClick = { vm.loadComments(newest = true) }, label = { Text(stringResource(R.string.touch_youtube_ui_newest)) })
        }
        when {
            state.commentsLoading && state.comments.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.comments.isEmpty() -> Centered(stringResource(R.string.touch_youtube_ui_no_comments_to_show))
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(state.comments) { c -> CommentRow(c, onLike = { vm.toggleCommentLike(c) }, onReplies = onReplies) }
                if (state.canLoadMoreComments) {
                    item {
                        LaunchedEffect(state.comments.size) { vm.loadMoreComments() }
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Replies(state: YtPlayerState, vm: YouTubePlayerViewModel) {
    when {
        state.repliesLoading && state.replies.isEmpty() ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        state.replies.isEmpty() -> Centered(stringResource(R.string.touch_youtube_ui_no_replies_to_show))
        else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(state.replies) { c -> CommentRow(c, onLike = { vm.toggleCommentLike(c) }, onReplies = null) }
            if (state.canLoadMoreReplies) {
                item {
                    LaunchedEffect(state.replies.size) { vm.loadMoreReplies() }
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(c: YtComment, onLike: () -> Unit, onReplies: ((String) -> Unit)?) {
    Column {
        Text(c.author, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(c.text, style = MaterialTheme.typography.bodyMedium)
        val meta = listOfNotNull(c.published, c.likes?.let { "$it likes" }).joinToString("  ·  ")
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = onLike,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Icon(
                    Icons.Filled.ThumbUp,
                    contentDescription = if (c.liked) stringResource(R.string.touch_youtube_ui_unlike_comment) else stringResource(R.string.touch_youtube_ui_like_comment),
                    modifier = Modifier.size(14.dp),
                    tint = if (c.liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (c.liked) stringResource(R.string.touch_youtube_ui_liked) else stringResource(R.string.touch_music_ui_like),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (c.liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val key = c.replyKey
        if (key != null && onReplies != null) {
            val repliesText = androidx.compose.ui.res.stringResource(com.nuvio.mobilemedia.R.string.mcode_x_replies)
            val label = c.replyCount?.let { if (it.any(Char::isLetter)) it else repliesText.format(it) } ?: stringResource(R.string.touch_youtube_ui_replies)
            TextButton(onClick = { onReplies(key) }) { Text(label) }
        }
    }
}

@Composable
private fun Centered(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
