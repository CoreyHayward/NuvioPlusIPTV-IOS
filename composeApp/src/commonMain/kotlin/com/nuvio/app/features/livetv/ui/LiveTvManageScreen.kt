package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.layout.Box
import nuvio.composeapp.generated.resources.livetv_parental_current_pin
import com.nuvio.app.features.livetv.parental.ParentalControls
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.model.ChannelGroup
import com.nuvio.app.features.livetv.model.ChannelSort
import com.nuvio.app.features.livetv.model.LiveChannel
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.collections_editor_selected_count
import nuvio.composeapp.generated.resources.livetv_action_rename_group
import nuvio.composeapp.generated.resources.livetv_manage
import nuvio.composeapp.generated.resources.livetv_manage_channels
import nuvio.composeapp.generated.resources.livetv_manage_drag_several
import nuvio.composeapp.generated.resources.livetv_manage_groups
import nuvio.composeapp.generated.resources.livetv_manage_hide_all_groups
import nuvio.composeapp.generated.resources.livetv_manage_hide_all_in_group
import nuvio.composeapp.generated.resources.livetv_manage_hint
import nuvio.composeapp.generated.resources.livetv_manage_hint_several
import nuvio.composeapp.generated.resources.livetv_manage_reset_order
import nuvio.composeapp.generated.resources.livetv_manage_show_all
import nuvio.composeapp.generated.resources.livetv_manage_show_all_in_group
import nuvio.composeapp.generated.resources.livetv_manage_your_group
import nuvio.composeapp.generated.resources.livetv_rename_group_hint
import nuvio.composeapp.generated.resources.livetv_ui_channels_n
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import nuvio.composeapp.generated.resources.home_rows_pick_favorites
import nuvio.composeapp.generated.resources.home_rows_pick_recent

/**
 * Manage: groups (drag to reorder, rename, show or hide) and channels (pick a group; drag to
 * reorder, the eye shows or hides each one). Saved under the TV app's keys (group_order,
 * group_names, hidden_groups, channel_order, hidden_channels, favorites, custom_groups), so
 * the arrangement is the same on a TV restored from the same backup.
 */
@Composable
fun LiveTvManageScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    startWithChannels: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    var tab by rememberSaveable { mutableStateOf(if (startWithChannels) "channels" else "groups") }
    var menu by remember { mutableStateOf(false) }
    // The group open on the Channels tab (null = the first one).
    var channelGroupId by rememberSaveable { mutableStateOf<String?>(null) }
    // Long-press: the groups or channels picked to move together. Another tab or group starts over.
    var ticked by remember(tab, channelGroupId) { mutableStateOf(emptySet<String>()) }
    PlatformBackHandler(enabled = ticked.isNotEmpty()) { ticked = emptySet() }
    val channels by LiveTvRepository.displayChannels.collectAsStateWithLifecycle()
    val user by LiveTvPreferences.userState.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val playlists by LiveTvPreferences.playlists.collectAsStateWithLifecycle()
    // Managing shows locked groups and can rename them, so it needs the PIN while anything is locked.
    val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
    var passed by remember { mutableStateOf(false) }
    val needsPin = remember(channels, user, settings, unlocked) {
        ParentalControls.enabled(settings) &&
            channels.any { ParentalControls.isLocked(it.groupId, it.group, settings, user.lockedGroups) }
    }
    if (needsPin && !passed) {
        ParentalPinDialog(
            title = stringResource(Res.string.livetv_parental_current_pin),
            onDismiss = { if (!passed) onBack() },
            onPin = { pin -> ParentalControls.checkPin(pin, settings).also { if (it) passed = true } },
        )
        Box(modifier.fillMaxSize().background(tokens.colors.background))
        return
    }
    // Everything, hidden and locked included: that's what's being managed.
    val favoritesTitle = stringResource(Res.string.home_rows_pick_favorites)
    val recentTitle = stringResource(Res.string.home_rows_pick_recent)
    val all = remember(channels, user, settings, playlists, favoritesTitle, recentTitle) {
        LiveTvViewState.build(
            channels,
            user.copy(hiddenChannels = emptySet(), hiddenGroups = emptySet()),
            settings.copy(parentalPin = "", showFavoritesGroup = true, showRecentGroup = false),
            playlists.any { it.liveEnabled },
            favoritesTitle = favoritesTitle,
            recentTitle = recentTitle,
        )
    }
    Column(modifier = modifier.fillMaxSize().background(tokens.colors.background).statusBarsPadding().liveTvSideInsets()) {
        NuvioScreenHeader(
            title = stringResource(Res.string.livetv_manage),
            topPadding = MaterialTheme.nuvio.spacing.screenTop,
            onBack = onBack,
            modifier = Modifier.padding(horizontal = NuvioTokens.Space.s8),
            actions = {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.Edit, contentDescription = null, tint = tokens.colors.textPrimary) }
                Menu(expanded = menu, onDismissRequest = { menu = false }) {
                    MenuItem(text = stringResource(Res.string.livetv_manage_reset_order), onClick = {
                        menu = false
                        if (tab == "groups") LiveTvPreferences.resetGroupEdits() else LiveTvPreferences.resetChannelOrder()
                    })
                    MenuItem(text = stringResource(Res.string.livetv_manage_show_all), onClick = {
                        menu = false
                        if (tab == "groups") LiveTvPreferences.clearHiddenGroups() else LiveTvPreferences.clearHiddenChannels()
                    })
                    // Bulk choices, so keeping only a few groups (or channels) doesn't take a tap each.
                    if (tab == "groups") {
                        MenuItem(text = stringResource(Res.string.livetv_manage_hide_all_groups), onClick = {
                            menu = false
                            LiveTvPreferences.updateHiddenGroups(emptySet(), all.sections.map { it.group }.filter { !it.special }.mapTo(HashSet()) { it.id })
                        })
                    } else {
                        val open = manageChannelsSection(all, channelGroupId)
                        val keys = open?.channels.orEmpty().mapTo(HashSet()) { it.key }
                        if (keys.isNotEmpty()) {
                            MenuItem(text = stringResource(Res.string.livetv_manage_hide_all_in_group), onClick = {
                                menu = false
                                LiveTvPreferences.updateHiddenChannels(emptySet(), keys)
                            })
                            MenuItem(text = stringResource(Res.string.livetv_manage_show_all_in_group), onClick = {
                                menu = false
                                LiveTvPreferences.updateHiddenChannels(keys, emptySet())
                            })
                        }
                    }
                }
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s6),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        ) {
            Chip(stringResource(Res.string.livetv_manage_groups), selected = tab == "groups", onClick = { tab = "groups" })
            Chip(stringResource(Res.string.livetv_manage_channels), selected = tab == "channels", onClick = { tab = "channels" })
        }
        val hint = if (ticked.isEmpty()) stringResource(Res.string.livetv_manage_hint) + " " + stringResource(Res.string.livetv_manage_hint_several)
        else stringResource(Res.string.collections_editor_selected_count, ticked.size) + " · " + stringResource(Res.string.livetv_manage_drag_several)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted, modifier = Modifier.padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s4))
        if (tab == "groups") ManageGroups(all.sections.map { it.group }.filter { !it.special }, user.hiddenGroups, ticked) { ticked = it }
        else ManageChannels(all, user.hiddenChannels, channelGroupId, ticked, { ticked = it }) { channelGroupId = it }
    }
}

/**
 * Dragging one of several picked rows: the others fold into it while it moves ([lift]), and open out again
 * around it where it lands ([drop]), in the order they had.
 */
internal object ManageBlockDrag {
    fun lift(order: List<String>, picked: Set<String>, held: String): List<String> = order.filter { it == held || it !in picked }

    fun drop(order: List<String>, block: List<String>, held: String): List<String> =
        order.filter { it == held || it !in block }.flatMap { if (it == held) block else listOf(it) }
}

/** The group open on the Channels tab: the one picked, else the first one (Recently watched left out). */
private fun manageChannelsSection(all: LiveTvListState, groupId: String?) =
    all.sections.firstOrNull { it.group.id == groupId } ?: all.sections.firstOrNull { it.group.id != ChannelGroup.RECENT }

// ------------------------------------------------------------------ groups

@Composable
private fun ManageGroups(groups: List<ChannelGroup>, hidden: Set<String>, ticked: Set<String>, onTick: (Set<String>) -> Unit) {
    val tokens = MaterialTheme.nuvio
    val haptics = LocalHapticFeedback.current
    // The list being dragged: a copy that follows the finger, saved when the drag ends.
    var order by remember(groups) { mutableStateOf(groups) }
    // The picked groups travelling with the one under the finger.
    var block by remember(groups) { mutableStateOf<List<String>>(emptyList()) }
    val byId = remember(groups) { groups.associateBy { it.id } }
    fun pickedWith(id: String) = if (id in ticked) order.map { it.id }.filter { it in ticked } else emptyList()
    fun lift(id: String) {
        val picked = pickedWith(id)
        if (picked.size < 2) return
        block = picked
        order = ManageBlockDrag.lift(order.map { it.id }, ticked, id).mapNotNull(byId::get)
    }
    fun land(id: String) {
        val moved = block.ifEmpty { pickedWith(id).takeIf { it.size > 1 }.orEmpty() }
        if (moved.isNotEmpty()) {
            order = ManageBlockDrag.drop(order.map { it.id }, moved, id).mapNotNull(byId::get)
            block = emptyList()
            onTick(emptySet())
        }
        LiveTvPreferences.setGroupOrder(order.map { it.id })
    }
    fun toggle(id: String) = onTick(if (id in ticked) ticked - id else ticked + id)
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(lazyListState = listState) { from, to ->
        val cur = order.toMutableList()
        val i = cur.indexOfFirst { it.id == from.key }
        val j = cur.indexOfFirst { it.id == to.key }
        if (i >= 0 && j >= 0) { cur.add(j, cur.removeAt(i)); order = cur; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    var renaming by remember { mutableStateOf<ChannelGroup?>(null) }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = NuvioTokens.Space.s16, end = NuvioTokens.Space.s16, bottom = nuvioSafeBottomPadding(NuvioTokens.Space.s16)),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
    ) {
        items(order, key = { it.id }) { g ->
            ReorderableItem(reorder, key = g.id) { dragging ->
                // The handle keeps the first callback it was given: this always runs the newest one.
                val landed by rememberUpdatedState(newValue = { land(g.id) })
                // Fold once the drag has its starting place, so the row stays under the finger.
                LaunchedEffect(dragging) { if (dragging) lift(g.id) }
                val isHidden = g.id in hidden
                ManageRow(
                    title = g.title,
                    subtitle = listOfNotNull(if (g.id.startsWith(ChannelGroup.CUSTOM_PREFIX)) stringResource(Res.string.livetv_manage_your_group) else null, pluralStringResource(Res.plurals.livetv_ui_channels_n, g.count, g.count)).joinToString(" · "),
                    hidden = isHidden,
                    onToggle = { LiveTvPreferences.setGroupHidden(g.id, !isHidden) },
                    onClick = { if (ticked.isEmpty()) { renaming = g } else { toggle(g.id) } },
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); toggle(g.id) },
                    ticked = g.id in ticked,
                    carrying = if (block.isNotEmpty() && g.id in block) block.size else 0,
                    handle = Modifier.draggableHandle(
                        onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                        onDragStopped = { landed() },
                    ),
                )
            }
        }
    }
    renaming?.let { g ->
        var name by remember(g.id) { mutableStateOf(g.title) }
        DialogSurface(onDismissRequest = { renaming = null }, title = stringResource(Res.string.livetv_action_rename_group)) {
            NuvioInputField(value = name, onValueChange = { name = it }, placeholder = stringResource(Res.string.livetv_rename_group_hint))
            DialogButtons {
                DialogButton(text = stringResource(Res.string.action_cancel), onClick = { renaming = null })
                DialogButton(text = stringResource(Res.string.action_save), style = DialogButtonStyle.Primary, onClick = {
                    LiveTvPreferences.setGroupName(g.id, name.trim().takeIf { it.isNotBlank() && it != g.title }, currentName = g.title)
                    renaming = null
                })
            }
        }
    }
}

// ------------------------------------------------------------------ channels

@Composable
private fun ManageChannels(
    all: LiveTvListState,
    hidden: Set<String>,
    groupId: String?,
    ticked: Set<String>,
    onTick: (Set<String>) -> Unit,
    onGroup: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val haptics = LocalHapticFeedback.current
    val groups = all.sections.map { it.group }.filter { it.id != ChannelGroup.RECENT }
    val selected = manageChannelsSection(all, groupId)
    val source: List<LiveChannel> = selected?.channels.orEmpty()
    var order by remember(source) { mutableStateOf(source) }
    // The picked channels travelling with the one under the finger.
    var block by remember(source) { mutableStateOf<List<String>>(emptyList()) }
    val byKey = remember(source) { source.associateBy { it.key } }
    fun toggle(key: String) = onTick(if (key in ticked) ticked - key else ticked + key)
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(lazyListState = listState) { from, to ->
        val cur = order.toMutableList()
        val i = cur.indexOfFirst { it.key == from.key }
        val j = cur.indexOfFirst { it.key == to.key }
        if (i >= 0 && j >= 0) { cur.add(j, cur.removeAt(i)); order = cur; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    fun saveOrder() {
        val g = selected?.group ?: return
        val keys = order.map { it.key }
        // Arranging Favorites / your own group while Name or Number sort is on keeps your order there.
        if ((g.id == ChannelGroup.FAVORITES || g.id.startsWith(ChannelGroup.CUSTOM_PREFIX)) &&
            LiveTvPreferences.settings.value.channelSort != ChannelSort.PLAYLIST
        ) LiveTvPreferences.markOwnOrder(g.id)
        when {
            g.id == ChannelGroup.FAVORITES -> LiveTvPreferences.setFavoritesOrder(keys)
            g.id.startsWith(ChannelGroup.CUSTOM_PREFIX) -> LiveTvPreferences.setCustomGroupOrder(g.id, keys)
            else -> LiveTvPreferences.setChannelOrder(g.id, keys)
        }
    }
    fun pickedWith(key: String) = if (key in ticked) order.map { it.key }.filter { it in ticked } else emptyList()
    fun lift(key: String) {
        val picked = pickedWith(key)
        if (picked.size < 2) return
        block = picked
        order = ManageBlockDrag.lift(order.map { it.key }, ticked, key).mapNotNull(byKey::get)
    }
    fun land(key: String) {
        val moved = block.ifEmpty { pickedWith(key).takeIf { it.size > 1 }.orEmpty() }
        if (moved.isNotEmpty()) {
            order = ManageBlockDrag.drop(order.map { it.key }, moved, key).mapNotNull(byKey::get)
            block = emptyList()
            onTick(emptySet())
        }
        saveOrder()
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s4),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
        ) {
            groups.forEach { g -> Chip(g.title, selected = selected?.group?.id == g.id, onClick = { onGroup(g.id) }) }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = NuvioTokens.Space.s16, end = NuvioTokens.Space.s16, bottom = nuvioSafeBottomPadding(NuvioTokens.Space.s16)),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
        ) {
            items(order, key = { it.key }) { c ->
                ReorderableItem(reorder, key = c.key) { dragging ->
                    val landed by rememberUpdatedState(newValue = { land(c.key) })
                    LaunchedEffect(dragging) { if (dragging) lift(c.key) }
                    val isHidden = c.key in hidden
                    ManageRow(
                        title = c.name,
                        subtitle = c.group + "  ·  " + c.sourceName,
                        hidden = isHidden,
                        leading = { ChannelLogo(c, size = 36.dp, show = true) },
                        onToggle = { LiveTvPreferences.setChannelHidden(c.key, !isHidden) },
                        onClick = { if (ticked.isEmpty()) LiveTvPreferences.setChannelHidden(c.key, !isHidden) else toggle(c.key) },
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); toggle(c.key) },
                        ticked = c.key in ticked,
                        carrying = if (block.isNotEmpty() && c.key in block) block.size else 0,
                        handle = Modifier.draggableHandle(
                            onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                            onDragStopped = { landed() },
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ManageRow(
    title: String,
    subtitle: String,
    hidden: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    ticked: Boolean,
    /** While dragging several: how many this row stands for (0 = just itself). */
    carrying: Int,
    handle: Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth().clip(tokens.shapes.card).background(tokens.colors.surface)
            .then(if (ticked) Modifier.background(tokens.colors.accent.copy(alpha = 0.18f)) else Modifier)
            .padding(end = NuvioTokens.Space.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The handle stays outside the part that takes taps, so holding it still never picks the row.
        Row(
            modifier = Modifier.weight(1f).combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = NuvioTokens.Space.s12, end = NuvioTokens.Space.s10, top = NuvioTokens.Space.s6, bottom = NuvioTokens.Space.s6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s10),
        ) {
            if (ticked) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = tokens.colors.accent)
            leading?.invoke()
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = if (hidden) tokens.colors.textMuted else tokens.colors.textPrimary, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (carrying > 1) Text("×$carrying", style = MaterialTheme.typography.titleMedium, color = tokens.colors.accent)
        }
        IconButton(onClick = onToggle) {
            Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = null, tint = if (hidden) tokens.colors.textMuted else tokens.colors.accent)
        }
        Icon(Icons.Filled.DragHandle, contentDescription = null, tint = tokens.colors.textMuted, modifier = handle.padding(NuvioTokens.Space.s8))
    }
}
