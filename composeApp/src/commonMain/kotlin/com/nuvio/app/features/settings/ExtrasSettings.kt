package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.PhoneMenu
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.downloads.downloadsSettingsContent
import com.nuvio.app.features.livetv.ui.LIVE_HEADING_KEYS
import com.nuvio.app.features.livetv.ui.LiveTvSettingsBody
import com.nuvio.app.features.livetv.ui.MediaPages
import com.nuvio.app.features.livetv.ui.musicSettingsContent
import com.nuvio.app.features.livetv.ui.nuTubeSettingsContent
import com.nuvio.app.features.player.thumbs.SeekThumbsPlatform
import com.nuvio.app.isIos
import com.nuvio.app.phoneMenuSettingsContent
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Live TV & extras: everything this app adds to Nuvio, in the same categories and under the
 * same headings as the TV app ([SettingsPage.LiveTv] is the list, the Extras… pages are its categories).
 * Remote buttons, webhooks and the check of the TV are the TV's own and aren't here.
 */
internal enum class ExtrasHeading(val page: SettingsPage, val title: StringResource) {
    Sources(SettingsPage.ExtrasChannels, Res.string.extras_playlists_guides),
    Channels(SettingsPage.ExtrasChannels, Res.string.extras_channel_list),
    Groups(SettingsPage.ExtrasChannels, Res.string.extras_groups),
    GuideLayout(SettingsPage.ExtrasGuide, Res.string.extras_guide_layout),
    GuideListings(SettingsPage.ExtrasGuide, Res.string.extras_guide_listings),
    Reminders(SettingsPage.ExtrasGuide, Res.string.livetv_section_reminders),
    ChangingChannels(SettingsPage.ExtrasWatching, Res.string.extras_changing_channels),
    PictureSound(SettingsPage.ExtrasWatching, Res.string.extras_picture_sound),
    SportsTeams(SettingsPage.ExtrasSports, Res.string.extras_your_teams),
    SportsWatching(SettingsPage.ExtrasSports, Res.string.extras_sports_watching),
    SportsAlerts(SettingsPage.ExtrasSports, Res.string.extras_sports_alerts),
    SportsChannels(SettingsPage.ExtrasSports, Res.string.extras_channel_list),
    SportsReplays(SettingsPage.ExtrasSports, Res.string.extras_replays),
    OnDemand(SettingsPage.ExtrasMovies, Res.string.livetv_section_on_demand),
    StreamSources(SettingsPage.ExtrasMovies, Res.string.extras_sources),
    SeekThumbnails(SettingsPage.ExtrasMovies, Res.string.livetv_thumbs_title),
    WatchStats(SettingsPage.ExtrasMovies, Res.string.watch_stats_title),
    Recordings(SettingsPage.ExtrasRecordings, Res.string.livetv_section_recordings),
    Downloads(SettingsPage.ExtrasRecordings, Res.string.compose_settings_root_downloads_title),
    Music(SettingsPage.ExtrasMedia, Res.string.mobile_music_enabled),
    NuTube(SettingsPage.ExtrasMedia, Res.string.mobile_videos_enabled),
    MenuFeatures(SettingsPage.ExtrasHome, Res.string.phone_menu_title),
    WhenLiveOpens(SettingsPage.ExtrasHome, Res.string.extras_when_live_opens),
    LiveInNuvio(SettingsPage.ExtrasHome, Res.string.extras_live_in_nuvio),
    Clock(SettingsPage.ExtrasHome, Res.string.extras_clock),
    Calendar(SettingsPage.ExtrasHome, Res.string.livetv_ui_calendar),
    Parental(SettingsPage.ExtrasParental, Res.string.extras_parental),
    Vpn(SettingsPage.ExtrasInternet, Res.string.sharing_sec_vpn),
    ConnectionHelp(SettingsPage.ExtrasInternet, Res.string.extras_connection_help),
}

/** The categories, in the TV's order. */
internal val EXTRAS_PAGES: List<SettingsPage> = listOf(
    SettingsPage.ExtrasChannels, SettingsPage.ExtrasGuide, SettingsPage.ExtrasWatching, SettingsPage.ExtrasSports,
    SettingsPage.ExtrasMovies, SettingsPage.ExtrasRecordings, SettingsPage.ExtrasMedia, SettingsPage.ExtrasHome,
    SettingsPage.ExtrasParental, SettingsPage.ExtrasInternet, SettingsPage.Sharing,
)

/** A heading only shows where the phone, tablet or iPhone has what it's about. */
private fun ExtrasHeading.available(ios: Boolean): Boolean = when (this) {
        ExtrasHeading.Downloads -> !ios || MediaPages.downloadsOptions != null
        // Both Android and iOS implement the in-app VPN profiles row.
        ExtrasHeading.Vpn -> true
        ExtrasHeading.Music -> MediaPages.available
        ExtrasHeading.NuTube -> MediaPages.videosAvailable
        ExtrasHeading.SeekThumbnails -> SeekThumbsPlatform.supported
        // They belong to the Nuvio account.
        ExtrasHeading.WatchStats -> AuthRepository.state.value is AuthState.Authenticated
        else -> true
    }

internal fun extrasHeadings(page: SettingsPage, ios: Boolean = isIos): List<ExtrasHeading> =
    ExtrasHeading.entries.filter { it.page == page && it.available(ios) }

/** The heading being shown on a category's page. */
internal class ExtrasSelection(val heading: ExtrasHeading?, val select: (ExtrasHeading) -> Unit)

/** [landing]: the setting a search result is opening, which decides the heading the page starts on. */
@Composable
internal fun rememberExtrasSelection(page: SettingsPage, landing: String?): ExtrasSelection {
    val headings = extrasHeadings(page)
    var picked by rememberSaveable(page.name, landing) { mutableStateOf<String?>(null) }
    if (headings.isEmpty()) return ExtrasSelection(null) {}
    val wanted = if (landing != null && picked == null) {
        liveTvSettingsSearchEntries().firstOrNull {
            it.extrasHeading?.page == page && it.title == landing
        }?.extrasHeading
    } else null
    val heading = headings.firstOrNull { it.name == picked } ?: wanted?.takeIf { it in headings } ?: headings.first()
    return ExtrasSelection(heading) { picked = it.name }
}

/** The list of categories. */
internal fun LazyListScope.extrasHubContent(isTablet: Boolean, onPageClick: (SettingsPage) -> Unit) {
    item(key = "extras_hub") {
        SettingsGroup(isTablet = isTablet) {
            EXTRAS_PAGES.filter { it == SettingsPage.Sharing || extrasHeadings(it).isNotEmpty() }.forEachIndexed { index, page ->
                if (index > 0) SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(page.titleRes),
                    description = extrasAbout(page),
                    icon = page.icon,
                    isTablet = isTablet,
                    onClick = { onPageClick(page) },
                )
            }
        }
    }
}

/** What a category holds: its headings, in a line. */
@Composable
private fun extrasAbout(page: SettingsPage): String? {
    val titles = if (page == SettingsPage.Sharing) {
        listOf(Res.string.sharing_section_profiles, Res.string.sharing_group_sync, Res.string.sharing_section_backups)
    } else extrasHeadings(page).map { it.title }.takeIf { it.size > 1 }
    return titles?.map { stringResource(it) }?.joinToString(", ")
}

/** One category: its headings to tap across the top, then the settings of the one picked. */
internal fun LazyListScope.extrasPageContent(page: SettingsPage, selection: ExtrasSelection, isTablet: Boolean) {
    val heading = selection.heading ?: return
    val headings = extrasHeadings(page)
    if (headings.size > 1) item(key = "extras_headings") { HeadingChips(headings, heading, selection.select) }
    when (heading) {
        ExtrasHeading.MenuFeatures -> if (PhoneMenu.supported) phoneMenuSettingsContent(isTablet) else liveHeading(heading, isTablet)
        ExtrasHeading.Downloads -> if (isIos) { item(key = "extras_ios_downloads") { MediaPages.downloadsOptions?.invoke(isTablet) } } else downloadsSettingsContent(isTablet)
        ExtrasHeading.Music -> musicSettingsContent(isTablet)
        ExtrasHeading.NuTube -> nuTubeSettingsContent(isTablet)
        // These used to sit inside Nuvio's own pages (Playback, Account); the rows are the same ones.
        ExtrasHeading.StreamSources -> item(key = "extras_sources") {
            SettingsGroup(isTablet = isTablet) { QualityRulesRows(isTablet = isTablet) }
        }
        ExtrasHeading.SeekThumbnails -> item(key = "extras_thumbs") { PlaybackSeekThumbnailSettings(isTablet) }
        ExtrasHeading.WatchStats -> item(key = "extras_stats") { WatchStatsSettingsRow(isTablet = isTablet) }
        ExtrasHeading.Vpn -> item(key = "extras_vpn") {
            SettingsGroup(isTablet = isTablet) { PlatformVpnProfilesRow(isTablet) }
        }
        else -> liveHeading(heading, isTablet)
    }
}

private fun LazyListScope.liveHeading(heading: ExtrasHeading, isTablet: Boolean) {
    val keys = LIVE_HEADING_KEYS[heading].orEmpty()
    if (keys.isNotEmpty()) item(key = "extras_whole_page_${heading.name}") { WholePageLine(keys, isTablet) }
    item(key = "extras_${heading.name}") { LiveTvSettingsBody(isTablet = isTablet, heading = heading) }
}

@Composable
private fun HeadingChips(headings: List<ExtrasHeading>, selected: ExtrasHeading, onSelect: (ExtrasHeading) -> Unit) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(50)
    val scroll = rememberScrollState()
    val margin = with(LocalDensity.current) { 48.dp.roundToPx() }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        headings.forEach { heading ->
            val on = heading == selected
            var left by remember(heading) { mutableStateOf<Int?>(null) }
            // A search result or a tap at the edge can pick one that is partly off screen.
            LaunchedEffect(on, left) { left?.let { if (on) scroll.animateScrollTo((it - margin).coerceAtLeast(0)) } }
            Box(
                modifier = Modifier
                    .onGloballyPositioned { left = it.positionInParent().x.toInt() }
                    .heightIn(min = 44.dp)
                    .clip(shape)
                    .then(
                        if (on) Modifier.background(tokens.colors.accent, shape)
                        else Modifier.border(1.dp, tokens.colors.borderStrong, shape),
                    )
                    .clickable(role = Role.Tab) { onSelect(heading) }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(heading.title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (on) tokens.colors.onAccent else tokens.colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}
