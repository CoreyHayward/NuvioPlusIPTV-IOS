package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.mobile_music_background_play
import nuvio.composeapp.generated.resources.mobile_music_background_play_desc
import nuvio.composeapp.generated.resources.mobile_music_enabled
import nuvio.composeapp.generated.resources.mobile_music_enabled_desc
import nuvio.composeapp.generated.resources.mobile_music_while_browsing
import nuvio.composeapp.generated.resources.mobile_music_while_browsing_desc
import nuvio.composeapp.generated.resources.mobile_videos_enabled
import nuvio.composeapp.generated.resources.mobile_videos_enabled_desc
import nuvio.composeapp.generated.resources.settings_media_open
import nuvio.composeapp.generated.resources.settings_media_open_desc
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › NuTube and Settings › Music: their own pages (they used to sit in Settings › Live TV),
 * like the TV app. The switches are the same synced Live TV settings as before.
 */
internal fun LazyListScope.nuTubeSettingsContent(isTablet: Boolean) {
    item(key = "nutube_settings") { MediaSettingsBody(videos = true, isTablet = isTablet) }
}

internal fun LazyListScope.musicSettingsContent(isTablet: Boolean) {
    item(key = "music_settings") { MediaSettingsBody(videos = false, isTablet = isTablet) }
}

@Composable
private fun MediaSettingsBody(videos: Boolean, isTablet: Boolean) {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val on = if (videos) settings.videosEnabled else settings.musicEnabled
    SettingsGroup(isTablet = isTablet) {
        if (videos) {
            SettingsSwitchRow(
                title = stringResource(Res.string.mobile_videos_enabled),
                description = stringResource(Res.string.mobile_videos_enabled_desc),
                checked = settings.videosEnabled,
                isTablet = isTablet,
                onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(videosEnabled = v) } },
            )
        } else {
            SettingsSwitchRow(
                title = stringResource(Res.string.mobile_music_enabled),
                description = stringResource(Res.string.mobile_music_enabled_desc),
                checked = settings.musicEnabled,
                isTablet = isTablet,
                onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(musicEnabled = v) } },
            )
            if (on) {
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.mobile_music_while_browsing),
                    description = stringResource(Res.string.mobile_music_while_browsing_desc),
                    checked = settings.musicWhileBrowsing,
                    isTablet = isTablet,
                    onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(musicWhileBrowsing = v) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.mobile_music_background_play),
                    description = stringResource(Res.string.mobile_music_background_play_desc),
                    checked = settings.musicBackgroundPlay,
                    isTablet = isTablet,
                    onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(musicBackgroundPlay = v) } },
                )
            }
        }
        if (on) {
            // Its own settings (account, sources, playback) live inside the page itself.
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_media_open, stringResource(if (videos) Res.string.mobile_videos_enabled else Res.string.mobile_music_enabled)),
                description = stringResource(Res.string.settings_media_open_desc),
                isTablet = isTablet,
                onClick = { MediaPages.open(if (videos) MediaPages.VIDEOS else MediaPages.MUSIC) },
            )
        }
    }
}
