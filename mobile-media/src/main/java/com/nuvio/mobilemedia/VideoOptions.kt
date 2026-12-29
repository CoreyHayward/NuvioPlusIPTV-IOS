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
import androidx.compose.ui.res.stringResource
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

/**
 * Every NuTube setting. The page's ⚙ and Settings › NuTube both draw this list, so the two match.
 * [scroll]: false inside Settings, whose list already scrolls. [refreshOnClose]: reload the page's tab when its ⚙ closes.
 */
@Composable
internal fun VideoOptions(feed: YouTubeViewModel, scroll: Boolean = true, refreshOnClose: Boolean = true, inSettings: Boolean = false) = with(YouTubeSettings) {
    val ctx = LocalContext.current
    var generation by remember { mutableIntStateOf(0) }
    var region by remember { mutableStateOf(contentRegion(ctx)) }
    var word by remember { mutableStateOf("") }
    fun change(action: () -> Unit) { action(); generation++ }
    @Composable fun s(id: Int) = stringResource(id)
    // Who the setting above is for and whether other devices get it.
    @Composable fun who(title: Int, vararg keys: String) { if (inSettings) MobileMedia.appliesTo?.invoke(s(title), keys.map { "media:nutube/$it" }) }
    Column(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
        Text(s(R.string.mopt_playback), style = MaterialTheme.typography.titleMedium)
        generation
        Toggle(s(R.string.mopt_autoplay_next), autoplayNext(ctx)) { change { setAutoplayNext(ctx, it) } }
        who(R.string.mopt_autoplay_next, "autoplay_next")
        Toggle(s(R.string.mopt_start_captions), autoSubtitles(ctx)) { change { setAutoSubtitles(ctx, it) } }
        who(R.string.mopt_start_captions, "auto_subtitles")
        Text(s(R.string.mopt_quality))
        Strip { qualityChoices.forEach {
            Choice(if (it <= 0) s(R.string.mopt_auto) else qualityLabel(it), preferredHeight(ctx) == it) { change { onUserSelectedQuality(ctx, it) } }
        } }
        who(R.string.mopt_quality, "preferred_height")
        Text(s(R.string.mopt_codec))
        Strip { codecChoices.forEach {
            val label = when (it) { "avc" -> s(R.string.mopt_codec_avc); "vp9", "av1" -> codecLabel(it); else -> s(R.string.mopt_auto) }
            Choice(label, codecPreference(ctx) == it) { change { onUserSelectedCodec(ctx, it) } }
        } }
        who(R.string.mopt_codec, "codec_preference")
        Text(s(R.string.mopt_compatibility))
        Strip { listOf("auto", "on", "off").forEach {
            val label = when (it) {
                "on" -> s(R.string.mopt_on)
                "off" -> s(R.string.mopt_off)
                else -> if (compatibilityActive(ctx)) stringResource(R.string.mopt_auto_height, compatibilityMaxHeight(ctx)) else s(R.string.mopt_auto)
            }
            Choice(label, compatibilityMode(ctx) == it) { change { setCompatibilityMode(ctx, it) } }
        } }
        who(R.string.mopt_compatibility, "compatibility_mode")
        Text(s(R.string.mopt_volume))
        Strip { volumeOffsetChoices.filter { it <= 0 }.forEach {
            Choice(volumeOffsetLabel(it), volumeOffsetDb(ctx) == it) { change { setVolumeOffsetDb(ctx, it) } }
        } }
        who(R.string.mopt_volume, "volume_offset_db")
        Text(s(R.string.mopt_live_chat), style = MaterialTheme.typography.titleMedium)
        Strip { listOf("small" to R.string.mopt_small, "medium" to R.string.mopt_medium, "large" to R.string.mopt_large).forEach { (id, label) ->
            Choice(s(label), chatSize(ctx) == id) { change { setChatSize(ctx, id) } }
        } }
        who(R.string.mopt_live_chat, "chat_size")
        Text(s(R.string.mopt_chat_position))
        Strip { listOf("top_start" to R.string.mopt_top_left, "top_end" to R.string.mopt_top_right,
            "center_start" to R.string.mopt_middle_left, "center_end" to R.string.mopt_middle_right,
            "bottom_start" to R.string.mopt_bottom_left, "bottom_end" to R.string.mopt_bottom_right).forEach { (id, label) ->
            Choice(s(label), chatPosition(ctx) == id) { change { setChatPosition(ctx, id) } }
        } }
        who(R.string.mopt_chat_position, "chat_position")
        Text(s(R.string.mopt_chat_opacity))
        Strip { listOf(0, 25, 50, 75, 100).forEach {
            Choice("$it%", chatBackgroundOpacity(ctx) == it) { change { setChatBackgroundOpacity(ctx, it) } }
        } }
        who(R.string.mopt_chat_opacity, "chat_background_opacity")
        val colors = listOf(R.string.mopt_white to 0xFFFFFFFF.toInt(), R.string.mopt_blue to 0xFF9BB8FF.toInt(),
            R.string.mopt_gold to 0xFFFFD966.toInt(), R.string.mopt_mint to 0xFF88FFC1.toInt())
        for (names in listOf(true, false)) {
            Text(s(if (names) R.string.mopt_chat_names else R.string.mopt_chat_messages))
            Strip { colors.forEach { (label, color) ->
                Choice(s(label), color == if (names) chatNameColor(ctx) else chatTextColor(ctx)) {
                    change { if (names) setChatNameColor(ctx, color) else setChatTextColor(ctx, color) }
                }
            } }
            if (names) who(R.string.mopt_chat_names, "chat_name_color") else who(R.string.mopt_chat_messages, "chat_text_color")
        }
        Text(s(R.string.mopt_community), style = MaterialTheme.typography.titleMedium)
        Text(s(R.string.mopt_community_note))
        Toggle(s(R.string.mopt_dearrow_titles), deArrowTitles(ctx)) { change { setDeArrowTitles(ctx, it) } }
        who(R.string.mopt_dearrow_titles, "dearrow_titles")
        Toggle(s(R.string.mopt_dearrow_thumbnails), deArrowThumbnails(ctx)) { change { setDeArrowThumbnails(ctx, it) } }
        who(R.string.mopt_dearrow_thumbnails, "dearrow_thumbnails")
        Toggle(s(R.string.mopt_sponsorblock), sponsorBlockEnabled(ctx)) { change { setSponsorBlockEnabled(ctx, it) } }
        who(R.string.mopt_sponsorblock, "sponsorblock_enabled")
        if (sponsorBlockEnabled(ctx)) {
            Toggle(s(R.string.mopt_sponsor_ask), sponsorAsk(ctx)) { change { setSponsorAsk(ctx, it) } }
            who(R.string.mopt_sponsor_ask, "sponsorblock_ask")
            Toggle(s(R.string.mopt_sponsor_notice), sponsorNotice(ctx)) { change { setSponsorNotice(ctx, it) } }
            who(R.string.mopt_sponsor_notice, "sponsorblock_notice")
            sponsorCategories.forEach { (id, label) ->
                Toggle(sponsorCategoryNames[id]?.let { s(it) } ?: label, id in sponsorCategoriesOn(ctx)) { change { setSponsorCategory(ctx, id, it) } }
            }
            who(R.string.mopt_sponsorblock, "sponsorblock_categories")
        }
        Text(s(R.string.mopt_browse), style = MaterialTheme.typography.titleMedium)
        Toggle(s(R.string.mopt_continue_home), continueWatchingOnHome(ctx)) { change { setContinueWatchingOnHome(ctx, it) } }
        who(R.string.mopt_continue_home, "continue_watching_home")
        Toggle(s(R.string.mopt_video_previews), videoPreviews(ctx)) { change { setVideoPreviews(ctx, it) } }
        who(R.string.mopt_video_previews, "video_previews")
        Toggle(s(R.string.mopt_show_clock), showClock(ctx)) { change { setShowClock(ctx, it) } }
        who(R.string.mopt_show_clock, "show_clock")
        Text(s(R.string.mopt_columns))
        Strip { (3..5).forEach { Choice(it.toString(), posterColumns(ctx) == it) { change { setPosterColumns(ctx, it) } } } }
        who(R.string.mopt_columns, "poster_columns")
        Toggle(s(R.string.mopt_remember_tab), rememberLastTab(ctx)) { change { setRememberLastTab(ctx, it) } }
        who(R.string.mopt_remember_tab, "remember_last_tab")
        Toggle(s(R.string.mopt_hide_shorts), hideShorts(ctx)) { change { setHideShorts(ctx, it) } }
        who(R.string.mopt_hide_shorts, "hide_shorts")
        Toggle(s(R.string.mopt_hide_watched), hideWatched(ctx)) { change { setHideWatched(ctx, it) } }
        who(R.string.mopt_hide_watched, "hide_watched")
        Toggle(s(R.string.mopt_hide_upcoming), hideUpcoming(ctx)) { change { setHideUpcoming(ctx, it) } }
        who(R.string.mopt_hide_upcoming, "hide_upcoming")
        SearchBox(region, s(R.string.mopt_region), { region = it.filter(Char::isLetter).uppercase().take(2) }, s(R.string.mopt_set)) {
            if (region.isEmpty() || region in java.util.Locale.getISOCountries()) change { setContentRegion(ctx, region) }
        }
        who(R.string.mopt_region, "content_region")
        SearchBox(word, s(R.string.mopt_hide_keyword), { word = it }, s(R.string.mopt_add)) { change { addHiddenKeyword(ctx, word); word = "" } }
        hiddenKeywords(ctx).forEach { term -> Choice(stringResource(R.string.mopt_remove_item, term)) { change { removeHiddenKeyword(ctx, term) } } }
        hiddenChannels(ctx).forEach { (id, name) -> Choice(stringResource(R.string.mopt_unhide_item, name)) { change { unhideChannel(ctx, id) } } }
        who(R.string.mopt_hide_keyword, "hidden_keywords", "hidden_channels")
        Choice(s(R.string.mopt_clear_search)) { feed.clearSearchHistory() }
        Text(s(R.string.mopt_visible_tabs), style = MaterialTheme.typography.titleMedium)
        val order = tabOrder(ctx)
        order.forEachIndexed { i, tab ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Toggle(s(tab.titleRes), tab in visibleTabs(ctx)) { change { setTabVisible(ctx, tab, it) } }
                }
                if (i > 0) TextButton({ change {
                    setTabOrder(ctx, order.toMutableList().apply { add(i - 1, removeAt(i)) })
                } }) { Text(s(R.string.mopt_move_up)) }
            }
        }
        who(R.string.mopt_visible_tabs, "hidden_tabs", "tab_order")
    }
    if (refreshOnClose) DisposableEffect(feed) { onDispose { feed.selectTab(lastTab(ctx)) } }
}

/** SponsorBlock's parts by id, in the app's language. */
private val sponsorCategoryNames = mapOf(
    "sponsor" to R.string.mopt_sb_sponsor,
    "selfpromo" to R.string.mopt_sb_selfpromo,
    "interaction" to R.string.mopt_sb_interaction,
    "intro" to R.string.mopt_sb_intro,
    "outro" to R.string.mopt_sb_outro,
    "preview" to R.string.mopt_sb_preview,
    "music_offtopic" to R.string.mopt_sb_music_offtopic,
    "filler" to R.string.mopt_sb_filler,
)
