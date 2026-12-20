/*
 * Row order and visibility idea from Nuvio One M (zoga2o3-ops/Nuvio-One-M, 4039fe24, MusicHomeRows).
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia.music

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nuvio.mobilemedia.MediaIcons
import com.nuvio.mobilemedia.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The rows Music Home can show, in their default order. [SERVICE] is the music service's own feed (moods, charts…). */
internal enum class MusicHomeRow(val id: String, @StringRes val nameRes: Int, @StringRes val subRes: Int) {
    JUMP_BACK("jump", R.string.touch_music_ui_jump_back_in, R.string.mhome_row_jump_sub),
    QUICK_PICKS("quick", R.string.touch_music_home_quick_picks, R.string.mhome_row_quick_sub),
    MADE_FOR_YOU("made", R.string.mhome_made_for_you, R.string.mhome_row_made_sub),
    RECENTS("recents", R.string.touch_music_ui_recently_played, R.string.mhome_row_recents_sub),
    PLAYLISTS("playlists", R.string.touch_music_home_your_playlists, R.string.mhome_row_playlists_sub),
    BECAUSE("because", R.string.mhome_row_because, R.string.mhome_row_because_sub),
    NEW_RELEASES("releases", R.string.mhome_new_releases, R.string.mhome_row_releases_sub),
    MUSIC_VIDEOS("videos", R.string.touch_music_ui_music_video, R.string.mhome_row_videos_sub),
    SERVICE("service", R.string.mhome_row_service, R.string.mhome_row_service_sub);

    companion object {
        fun of(id: String): MusicHomeRow? = entries.firstOrNull { it.id == id }
    }
}

internal data class MusicHomeLayout(
    val order: List<MusicHomeRow> = MusicHomeRow.entries,
    val hidden: Set<MusicHomeRow> = emptySet(),
) {
    val visible: List<MusicHomeRow> get() = order.filterNot { it in hidden }
    fun shows(row: MusicHomeRow) = row !in hidden
}

/** Kept per profile on this phone (file nuvio_music_home_rows_p<id>, removed with the profile). */
internal object MusicHomeRows {
    private const val ORDER = "order"
    private const val HIDDEN = "hidden"
    private var context: Context? = null
    private var profile = -1
    private val _layout = MutableStateFlow(MusicHomeLayout())
    val layout: StateFlow<MusicHomeLayout> = _layout.asStateFlow()

    private fun prefs() = context?.getSharedPreferences("nuvio_music_home_rows_p$profile", Context.MODE_PRIVATE)

    @Synchronized
    fun load(app: Context, profileId: Int) {
        if (context != null && profile == profileId) return
        context = app.applicationContext
        profile = profileId
        val store = prefs() ?: return
        val saved = store.getString(ORDER, "").orEmpty().split(',').mapNotNull(MusicHomeRow::of)
        val hidden = store.getString(HIDDEN, "").orEmpty().split(',').mapNotNull(MusicHomeRow::of).toSet()
        _layout.value = MusicHomeLayout((saved + MusicHomeRow.entries).distinct(), hidden)
    }

    fun setOrder(order: List<MusicHomeRow>) = save(_layout.value.copy(order = order))

    fun setShown(row: MusicHomeRow, shown: Boolean) {
        val now = _layout.value
        save(now.copy(hidden = if (shown) now.hidden - row else now.hidden + row))
    }

    fun reset() = save(MusicHomeLayout())

    private fun save(next: MusicHomeLayout) {
        _layout.value = next
        prefs()?.edit()
            ?.putString(ORDER, next.order.joinToString(",") { it.id })
            ?.putString(HIDDEN, next.hidden.joinToString(",") { it.id })
            ?.apply()
    }
}

/** Loads the open profile's Home rows once Music has started. */
@Composable
internal fun rememberMusicHomeLayout(): MusicHomeLayout {
    val app = LocalContext.current.applicationContext
    val profile = MusicRuntime.current?.profile ?: -1
    LaunchedEffect(profile) { if (profile >= 0) MusicHomeRows.load(app, profile) }
    val layout by MusicHomeRows.layout.collectAsState()
    return layout
}

/**
 * Edit Music Home: drag a row by its handle to move it, switch it off to hide it, Done to close.
 * Opened from ⚙ › Home rows, or by holding a row's title on Music Home.
 */
@Composable
internal fun MusicHomeRowsSheet(onDismiss: () -> Unit) {
    val current = rememberMusicHomeLayout()
    // The order while dragging; saved when the finger lifts.
    var order by remember(current.order) { mutableStateOf(current.order) }
    var dragging by remember { mutableStateOf<MusicHomeRow?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    LocalSheet(onDismiss) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.mhome_edit_title), Modifier.weight(1f), fontSize = 20.sp,
                fontWeight = FontWeight.Bold, color = MusicPalette.text)
            Box(
                Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(MusicPalette.accent)
                    .clickable(onClick = onDismiss).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.nutube_subs_done), color = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(stringResource(R.string.mhome_edit_hint), Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
            fontSize = 13.sp, lineHeight = 18.sp, color = MusicPalette.textSecondary)
        Column(Modifier.verticalScroll(rememberScrollState(), enabled = dragging == null)) {
            order.forEach { row ->
                val shown = current.shows(row)
                val isDragged = dragging == row
                Row(
                    Modifier.fillMaxWidth()
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragged) dragOffset else 0f }
                        .background(if (isDragged) MusicPalette.surfaceRaised else MusicPalette.surface)
                        .onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .graphicsLayer { alpha = if (shown) 1f else .75f },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        MediaIcons.DragHandle, stringResource(R.string.mhome_drag),
                        tint = MusicPalette.textMuted,
                        modifier = Modifier.size(24.dp).pointerInput(row) {
                            detectDragGestures(
                                onDragStart = { dragging = row; dragOffset = 0f },
                                onDragEnd = { dragging = null; dragOffset = 0f; MusicHomeRows.setOrder(order) },
                                onDragCancel = { dragging = null; dragOffset = 0f; order = current.order },
                            ) { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val from = order.indexOf(row)
                                val step = rowHeight.toFloat()
                                if (dragOffset > step / 2 && from < order.lastIndex) {
                                    order = order.toMutableList().apply { add(from + 1, removeAt(from)) }
                                    dragOffset -= step
                                } else if (dragOffset < -step / 2 && from > 0) {
                                    order = order.toMutableList().apply { add(from - 1, removeAt(from)) }
                                    dragOffset += step
                                }
                            }
                        },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(row.nameRes), fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, color = MusicPalette.text)
                        Text(stringResource(row.subRes), fontSize = 12.sp, color = MusicPalette.textSecondary)
                    }
                    Switch(
                        checked = shown,
                        onCheckedChange = { MusicHomeRows.setShown(row, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = MusicPalette.accent),
                    )
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = MusicPalette.border.copy(alpha = .4f))
        Text(
            stringResource(R.string.mhome_reset),
            Modifier.fillMaxWidth().clickable { MusicHomeRows.reset() }.padding(horizontal = 20.dp, vertical = 10.dp),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MusicPalette.accent,
        )
    }
}
