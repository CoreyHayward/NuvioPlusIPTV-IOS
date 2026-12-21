/*
 * Swipe-able now-playing bar idea from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24, MusicNowPlayingPill).
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.bitchord.data.model.Song
import com.nuvio.mobilemedia.music.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Something the bar's Now Playing asks the Music page to do once it's open (queue, settings, an album…). */
internal sealed interface MusicPageAction {
    data object Queue : MusicPageAction
    data object Settings : MusicPageAction
    data class Album(val id: String?, val title: String, val artist: String, val cover: String?) : MusicPageAction
    data class Artist(val id: String?, val name: String, val cover: String?) : MusicPageAction
    data class Video(val song: Song, val startMs: Long) : MusicPageAction
    /** The app's Downloads page: Music › Local (downloaded songs). */
    data object Local : MusicPageAction
    /** Settings › Downloads › Google Drive. */
    data object Drive : MusicPageAction
}

/** How the app-wide bar and the Music page talk to each other. */
internal object MusicBarLink {
    /** Raised by a tap on the bar while the Music page is open: the page shows its Now Playing. */
    var openNowPlaying by mutableIntStateOf(0)
    var pending by mutableStateOf<MusicPageAction?>(null)
    /** The Music page is open (in the menu bar or over another page). */
    var pageOpen by mutableStateOf(false)
    /** Now Playing or a full-size music video is on screen: the bar steps aside. */
    var covered by mutableStateOf(false)
}

/**
 * The music bar above the app's menu bar, on every page while a song is loaded: cover, song, Previous / Play / Next
 * and a thin progress line. Swipe left or right to skip, swipe down to stop and hide it, tap for Now Playing.
 * Returns true while it's drawn, so the page can leave room for it.
 */
@Composable
fun MusicBar(modifier: Modifier = Modifier, openMusic: () -> Unit): Boolean {
    var nowPlaying by remember { mutableStateOf(false) }
    val runtime by MusicRuntime.live.collectAsState()
    val live = runtime ?: return false
    val state by live.musicPlayer.state.collectAsState()
    val song = state.song
    LaunchedEffect(song == null) { if (song == null) nowPlaying = false }
    if (song == null) return false
    MusicTheme {
        if (!MusicBarLink.covered && !nowPlaying) MiniPlayerCard(
            song = song,
            playing = state.isPlaying,
            progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f,
            modifier = modifier,
            onOpen = { if (MusicBarLink.pageOpen) MusicBarLink.openNowPlaying++ else nowPlaying = true },
        )
        if (nowPlaying) NowPlayingOverApp(
            onClose = { nowPlaying = false },
            onAction = { action ->
                nowPlaying = false
                MusicBarLink.pending = action
                openMusic()
            },
        )
    }
    return !MusicBarLink.covered && !nowPlaying
}

@Composable
private fun MiniPlayerCard(song: Song, playing: Boolean, progress: Float, modifier: Modifier, onOpen: () -> Unit) {
    val player = MusicPlayer
    val shape = RoundedCornerShape(14.dp)
    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var widthPx by remember { mutableIntStateOf(1) }
    var heightPx by remember { mutableIntStateOf(1) }
    Box(
        modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.coerceAtLeast(0f).roundToInt()) }
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1); heightPx = it.height.coerceAtLeast(1) }
            .graphicsLayer {
                alpha = 1f - (abs(offsetX.value) / widthPx).coerceIn(0f, .5f) - (offsetY.value / heightPx).coerceIn(0f, .6f)
            }
            .shadow(10.dp, shape)
            .clip(shape)
            .background(MusicPalette.surfaceRaised)
            .pointerInput(song.videoId) {
                detectDragGestures(
                    onDragEnd = {
                        scope.launch {
                            when {
                                offsetY.value > heightPx * .6f -> {
                                    offsetY.animateTo(heightPx * 1.5f, tween(160))
                                    player.stop()
                                }
                                abs(offsetX.value) > widthPx * .28f -> {
                                    val left = offsetX.value < 0
                                    offsetX.animateTo(if (left) -widthPx.toFloat() else widthPx.toFloat(), tween(160))
                                    if (left) player.next() else player.previous()
                                    offsetX.snapTo(0f)
                                }
                                else -> {
                                    launch { offsetX.animateTo(0f, spring()) }
                                    offsetY.animateTo(0f, spring())
                                }
                            }
                        }
                    },
                    onDragCancel = { scope.launch { offsetX.animateTo(0f); offsetY.animateTo(0f) } },
                ) { change, amount ->
                    change.consume()
                    scope.launch {
                        // One direction at a time: sideways skips, down stops.
                        if (abs(offsetX.value) >= offsetY.value && (abs(amount.x) > abs(amount.y) || offsetX.value != 0f)) {
                            offsetX.snapTo(offsetX.value + amount.x)
                        } else {
                            offsetY.snapTo((offsetY.value + amount.y).coerceAtLeast(0f))
                        }
                    }
                }
            }
            .clickable(onClick = onOpen),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 7.dp, top = 7.dp, bottom = 7.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MusicArtwork(song.thumbnailUrl, Modifier.size(44.dp), cornerRadius = 8.dp, iconSize = 16.dp, artworkPx = 140)
            Column(Modifier.weight(1f)) {
                Text(song.title, color = MusicPalette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (song.artist.isNotBlank()) Text(song.artist, color = MusicPalette.textSecondary, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { player.previous() }) {
                Icon(MediaIcons.Previous, stringResource(R.string.touch_action_previous), tint = MusicPalette.text, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { player.toggle() }) {
                Icon(if (playing) MediaIcons.Pause else MediaIcons.Play,
                    stringResource(if (playing) R.string.media_pause else R.string.media_play), tint = MusicPalette.text)
            }
            IconButton(onClick = { player.next() }) {
                Icon(MediaIcons.Next, stringResource(R.string.media_next), tint = MusicPalette.text, modifier = Modifier.size(20.dp))
            }
        }
        // Progress along the bottom edge.
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp).fillMaxWidth().height(2.dp)
            .background(MusicPalette.border.copy(alpha = .35f))) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MusicPalette.accent))
        }
    }
}

/** Now Playing opened from the bar while the Music page is closed. Anything that needs the page opens it. */
@Composable
private fun NowPlayingOverApp(onClose: () -> Unit, onAction: (MusicPageAction) -> Unit) {
    val owner = remember { PanelOwner() }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        CompositionLocalProvider(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner provides owner) {
            MusicNowPlayingScreen(
                onManageQueue = { onAction(MusicPageAction.Queue) },
                onClose = onClose,
                onOpenSettings = { onAction(MusicPageAction.Settings) },
                onOpenMusicVideo = { song, start -> onAction(MusicPageAction.Video(song, start)) },
                onOpenAlbum = { id, title, artist, cover -> onAction(MusicPageAction.Album(id, title, artist, cover)) },
                onOpenArtist = { id, artist, cover -> onAction(MusicPageAction.Artist(id, artist, cover)) },
            )
        }
    }
}
