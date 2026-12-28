/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.model.Song
import com.nuvio.mobilemedia.R

/** A downloaded podcast: its episodes, newest download first. */
internal data class PodcastShow(val key: String, val name: String, val episodes: List<MusicDownloadItem>)

internal fun groupShows(items: List<MusicDownloadItem>): List<PodcastShow> = items.groupBy { MusicPodcasts.showKey(it.song) }
    .map { (key, songs) -> PodcastShow("pod:$key", MusicPodcasts.showOf(songs.first().song), songs) }
    .sortedBy { it.name.lowercase() }

private val onAccent: Color
    @Composable get() = if (MusicPalette.accent.luminance() > 0.35f) Color.Black else Color.White

/** The two big buttons under "Downloaded": Shuffle all (filled) and Play all. */
@Composable
internal fun RowScope.BigAction(icon: ImageVector?, label: String, filled: Boolean, onClick: () -> Unit) {
    val content = if (filled) onAccent else MusicPalette.text
    Row(
        Modifier.weight(1f).heightIn(min = 46.dp).clip(CircleShape)
            .background(if (filled) MusicPalette.accent else MusicPalette.surfaceRaised)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(19.dp))
            Box(Modifier.width(8.dp))
        }
        Text(label, color = content, fontSize = 15.sp, fontWeight = if (filled) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One show: its line, and when open its episodes with how far you got in each. */
@Composable
internal fun PodcastShowBox(
    show: PodcastShow,
    open: Boolean,
    onToggle: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    onMenu: (Song) -> Unit,
) {
    val pods by MusicPodcasts.state.collectAsState()
    val name = show.name.ifBlank { stringResource(R.string.pod_label) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(16.dp)).background(MusicPalette.surface)
            .padding(bottom = if (open) 6.dp else 0.dp),
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(show.episodes.firstNotNullOfOrNull { it.song.thumbnailUrl }, 44)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name, color = MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(R.plurals.pod_episodes, show.episodes.size, show.episodes.size), color = MusicPalette.textMuted, fontSize = 13.sp)
            }
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, name, tint = MusicPalette.textSecondary)
        }
        if (open) {
            val songs = show.episodes.map { it.song }
            songs.forEachIndexed { i, song -> EpisodeLine(pods, song, onPlay = { onPlay(songs, i) }, onMenu = { onMenu(song) }) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeLine(pods: MusicPodcasts.State, song: Song, onPlay: () -> Unit, onMenu: () -> Unit) {
    val played = pods.played(song.videoId)
    val spot = pods.started(song.videoId)
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onPlay, onLongClick = onMenu).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (played) MusicPalette.textSecondary else MusicPalette.text, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (spot != null) LinearProgressIndicator(
                progress = { spot.fraction }, color = MusicPalette.accent, trackColor = MusicPalette.surfaceRaised,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp).height(4.dp).clip(CircleShape),
            )
            val line = when {
                played -> stringResource(R.string.pod_played)
                spot != null && spot.durationMs > 0L -> stringResource(R.string.pod_min_left, spot.minutesLeft)
                else -> song.durationText.orEmpty()
            }
            if (line.isNotBlank()) Text(line, color = MusicPalette.textMuted, fontSize = 13.sp)
        }
        if (played) Icon(Icons.Default.CheckCircle, stringResource(R.string.pod_played), tint = MusicPalette.accent, modifier = Modifier.size(26.dp))
        else Box(
            Modifier.heightIn(min = 44.dp).clip(CircleShape).background(MusicPalette.surfaceRaised).clickable(onClick = onPlay).padding(horizontal = 15.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(if (spot != null) R.string.pod_resume else R.string.music_dl_play), color = MusicPalette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        IconButton(onClick = onMenu, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.pod_options), tint = MusicPalette.textSecondary)
        }
    }
}

/**
 * The podcast rows of a song's ⋮ menu: Play from start, Mark as played, and Mark as podcast (or as music), which
 * asks whether the whole show goes with it.
 */
@Composable
internal fun PodcastSheetRows(song: Song, play: (List<Song>, Int) -> Unit, close: () -> Unit) {
    val pods by MusicPodcasts.state.collectAsState()
    val downloads by MusicDownloads.state.collectAsState()
    val podcast = pods.isPodcast(song)
    var asking by remember(song) { mutableStateOf(false) }
    val known = remember(downloads.items, song) {
        val key = MusicPodcasts.showKey(song)
        downloads.items.filter { MusicPodcasts.showKey(it.song) == key }.map { it.videoId }
    }
    fun mark(all: Boolean) {
        MusicPodcasts.mark(song, !podcast, wholeShow = all, known = known)
        close()
    }
    if (podcast) {
        val played = pods.played(song.videoId)
        if (pods.started(song.videoId) != null) SheetRow(Icons.Default.Replay, stringResource(R.string.pod_play_from_start)) {
            close()
            MusicPodcasts.forget(song.videoId)
            play(listOf(song), 0)
        }
        SheetRow(if (played) Icons.Default.RadioButtonUnchecked else Icons.Default.CheckCircle,
            stringResource(if (played) R.string.pod_mark_unplayed else R.string.pod_mark_played)) {
            MusicPodcasts.setPlayed(song.videoId, !played)
            close()
        }
    }
    val show = MusicPodcasts.showOf(song)
    Box(if (asking) Modifier.background(MusicPalette.accent.copy(alpha = 0.18f)) else Modifier) {
        if (podcast) SheetRow(Icons.Default.MusicNote, stringResource(R.string.pod_mark_music)) { if (show.isEmpty()) mark(false) else asking = !asking }
        else SheetRow(Icons.Default.Mic, stringResource(R.string.pod_mark_podcast), stringResource(R.string.pod_mark_podcast_sub)) {
            if (show.isEmpty()) mark(false) else asking = !asking
        }
    }
    if (asking) Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp))
            .background(MusicPalette.surfaceRaised).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.pod_mark_all_title, show), color = MusicPalette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
            if (known.size > 1) stringResource(R.string.pod_mark_all_count, known.size) else stringResource(R.string.pod_mark_all_new),
            color = MusicPalette.textSecondary, fontSize = 13.sp,
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AskButton(stringResource(R.string.pod_only_this), filled = false) { mark(false) }
            AskButton(stringResource(R.string.pod_whole_show), filled = true) { mark(true) }
        }
    }
}

@Composable
private fun RowScope.AskButton(label: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).heightIn(min = 46.dp).clip(CircleShape)
            .background(if (filled) MusicPalette.accent else MusicPalette.text.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (filled) onAccent else MusicPalette.text, fontSize = 14.sp, fontWeight = if (filled) FontWeight.Bold else FontWeight.SemiBold)
    }
}
