/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.mobilemedia.music.*
import com.nuvio.mobilemedia.youtube.*
import kotlinx.coroutines.*

@Composable
internal fun Toggle(label: String, value: Boolean, update: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { update(!value) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = update)
    }
}

@Composable
internal fun VideoOptions(feed: YouTubeViewModel) = with(YouTubeSettings) {
    val ctx = LocalContext.current
    var generation by remember { mutableIntStateOf(0) }
    var region by remember { mutableStateOf(contentRegion(ctx)) }
    var word by remember { mutableStateOf("") }
    fun change(action: () -> Unit) { action(); generation++ }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("Playback", style = MaterialTheme.typography.titleMedium)
        generation
        Toggle("Autoplay next", autoplayNext(ctx)) { change { setAutoplayNext(ctx, it) } }
        Toggle("Start with captions", autoSubtitles(ctx)) { change { setAutoSubtitles(ctx, it) } }
        Text("Quality")
        Strip { qualityChoices.forEach { Choice(qualityLabel(it), preferredHeight(ctx) == it) { change { onUserSelectedQuality(ctx, it) } } } }
        Text("Video codec")
        Strip { codecChoices.forEach { Choice(codecLabel(it), codecPreference(ctx) == it) { change { onUserSelectedCodec(ctx, it) } } } }
        Text("Compatibility")
        Strip { listOf("auto", "on", "off").forEach { Choice(compatibilityLabel(ctx, it), compatibilityMode(ctx) == it) {
            change { setCompatibilityMode(ctx, it) }
        } } }
        Text("Volume")
        Strip { volumeOffsetChoices.filter { it <= 0 }.forEach {
            Choice(volumeOffsetLabel(it), volumeOffsetDb(ctx) == it) { change { setVolumeOffsetDb(ctx, it) } }
        } }
        Text("Live chat", style = MaterialTheme.typography.titleMedium)
        Strip { listOf("small", "medium", "large").forEach { Choice(it, chatSize(ctx) == it) { change { setChatSize(ctx, it) } } } }
        Text("Full screen position")
        Strip { listOf("top_start", "top_end", "center_start", "center_end", "bottom_start", "bottom_end").forEach {
            Choice(it.replace('_', ' '), chatPosition(ctx) == it) { change { setChatPosition(ctx, it) } }
        } }
        Text("Background opacity")
        Strip { listOf(0, 25, 50, 75, 100).forEach {
            Choice("$it%", chatBackgroundOpacity(ctx) == it) { change { setChatBackgroundOpacity(ctx, it) } }
        } }
        val colors = listOf("White" to 0xFFFFFFFF.toInt(), "Blue" to 0xFF9BB8FF.toInt(),
            "Gold" to 0xFFFFD966.toInt(), "Mint" to 0xFF88FFC1.toInt())
        for (names in listOf(true, false)) {
            Text(if (names) "Names" else "Messages")
            Strip { colors.forEach { (label, color) ->
                Choice(label, color == if (names) chatNameColor(ctx) else chatTextColor(ctx)) {
                    change { if (names) setChatNameColor(ctx, color) else setChatTextColor(ctx, color) }
                }
            } }
        }
        Text("Community features", style = MaterialTheme.typography.titleMedium)
        Text("Enabling these sends video identifiers to the selected community service.")
        Toggle("DeArrow titles", deArrowTitles(ctx)) { change { setDeArrowTitles(ctx, it) } }
        Toggle("DeArrow thumbnails", deArrowThumbnails(ctx)) { change { setDeArrowThumbnails(ctx, it) } }
        Toggle("SponsorBlock", sponsorBlockEnabled(ctx)) { change { setSponsorBlockEnabled(ctx, it) } }
        if (sponsorBlockEnabled(ctx)) {
            Toggle("Ask before skipping", sponsorAsk(ctx)) { change { setSponsorAsk(ctx, it) } }
            Toggle("Show skip notices", sponsorNotice(ctx)) { change { setSponsorNotice(ctx, it) } }
            sponsorCategories.forEach { (id, label) ->
                Toggle(label, id in sponsorCategoriesOn(ctx)) { change { setSponsorCategory(ctx, id, it) } }
            }
        }
        Text("Browse", style = MaterialTheme.typography.titleMedium)
        Toggle("Continue watching on Home", continueWatchingOnHome(ctx)) { change { setContinueWatchingOnHome(ctx, it) } }
        Toggle("Muted video preview in More", videoPreviews(ctx)) { change { setVideoPreviews(ctx, it) } }
        Toggle("Show clock on tablet", showClock(ctx)) { change { setShowClock(ctx, it) } }
        Text("Maximum columns on tablet")
        Strip { (3..5).forEach { Choice(it.toString(), posterColumns(ctx) == it) { change { setPosterColumns(ctx, it) } } } }
        Toggle("Remember last tab", rememberLastTab(ctx)) { change { setRememberLastTab(ctx, it) } }
        Toggle("Hide Shorts", hideShorts(ctx)) { change { setHideShorts(ctx, it) } }
        Toggle("Hide watched", hideWatched(ctx)) { change { setHideWatched(ctx, it) } }
        Toggle("Hide upcoming", hideUpcoming(ctx)) { change { setHideUpcoming(ctx, it) } }
        SearchBox(region, "Region code or blank for device", { region = it.filter(Char::isLetter).uppercase().take(2) }, "Set") {
            if (region.isEmpty() || region in java.util.Locale.getISOCountries()) change { setContentRegion(ctx, region) }
        }
        SearchBox(word, "Hide keyword", { word = it }, "Add") { change { addHiddenKeyword(ctx, word); word = "" } }
        hiddenKeywords(ctx).forEach { term -> Choice("Remove $term") { change { removeHiddenKeyword(ctx, term) } } }
        hiddenChannels(ctx).forEach { (id, name) -> Choice("Unhide $name") { change { unhideChannel(ctx, id) } } }
        Choice("Clear search history") { feed.clearSearchHistory() }
        Text("Visible tabs", style = MaterialTheme.typography.titleMedium)
        val order = tabOrder(ctx)
        order.forEachIndexed { i, tab ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Toggle(tab.title, tab in visibleTabs(ctx)) { change { setTabVisible(ctx, tab, it) } }
                }
                if (i > 0) TextButton({ change {
                    setTabOrder(ctx, order.toMutableList().apply { add(i - 1, removeAt(i)) })
                } }) { Text("Move up") }
            }
        }
    }
    DisposableEffect(feed) { onDispose { feed.selectTab(lastTab(ctx)) } }
}
