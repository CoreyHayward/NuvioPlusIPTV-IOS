package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsRows
import com.nuvio.app.features.settings.SettingsSwitchRow
import com.nuvio.app.features.settings.WholePageLine
import com.nuvio.app.features.sharing.SharingCategory
import com.nuvio.app.features.sharing.SharingOrder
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
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › NuTube and Settings › Music: their own pages (they used to sit in Settings › Live TV),
 * like the TV app. The switches are the same synced Live TV settings as before.
 */
internal fun LazyListScope.nuTubeSettingsContent(isTablet: Boolean) {
    item(key = "nutube_whole_page") { WholePageLine(mediaKeys(videos = true), isTablet) }
    item(key = "nutube_settings") { MediaSettingsBody(videos = true, isTablet = isTablet) }
    item(key = "nutube_options") { MediaOptionsCard(videos = true, isTablet = isTablet) }
}

internal fun LazyListScope.musicSettingsContent(isTablet: Boolean) {
    item(key = "music_whole_page") { WholePageLine(mediaKeys(videos = false), isTablet) }
    item(key = "music_settings") { MediaSettingsBody(videos = false, isTablet = isTablet) }
    item(key = "music_options") { MediaOptionsCard(videos = false, isTablet = isTablet) }
}

/** Every saved choice on Settings › NuTube or Settings › Music. */
internal fun mediaKeys(videos: Boolean): List<String> =
    SharingOrder.fields(if (videos) SharingCategory.NUTUBE else SharingCategory.MUSIC).map { it.id }

/** Every setting the page's ⚙ has (same list, same saved values), under the switches. Only while the section is on. */
@Composable
private fun MediaOptionsCard(videos: Boolean, isTablet: Boolean) {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val on = if (videos) settings.videosEnabled else settings.musicEnabled
    val options = MediaPages.options
    if (!on || options == null) return
    SettingsGroup(isTablet = isTablet, modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { options(videos, profile) }
    }
}

/**
 * The app's own Music switches as plain rows, for the top of the Music page's ⚙ (the page's own rows look like this).
 * Same synced settings as Settings › Music.
 */
@Composable
internal fun MusicPageSwitches() {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    @Composable
    fun SwitchLine(title: String, value: Boolean, update: (Boolean) -> Unit) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().clickable { update(!value) }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f))
            Switch(checked = value, onCheckedChange = update)
        }
    }
    SwitchLine(stringResource(Res.string.mobile_music_while_browsing), settings.musicWhileBrowsing) { v ->
        LiveTvPreferences.updateSettings { it.copy(musicWhileBrowsing = v) }
    }
    SwitchLine(stringResource(Res.string.mobile_music_background_play), settings.musicBackgroundPlay) { v ->
        LiveTvPreferences.updateSettings { it.copy(musicBackgroundPlay = v) }
    }
}

@Composable
private fun MediaSettingsBody(videos: Boolean, isTablet: Boolean) {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val on = if (videos) settings.videosEnabled else settings.musicEnabled
    SettingsRows(null, isTablet) {
        fun switch(title: StringResource, note: StringResource, key: String, value: Boolean, change: (Boolean) -> Unit) = row(title, key) {
            SettingsSwitchRow(
                title = stringResource(title),
                description = stringResource(note),
                checked = value,
                isTablet = isTablet,
                onCheckedChange = change,
            )
        }
        if (videos) {
            switch(Res.string.mobile_videos_enabled, Res.string.mobile_videos_enabled_desc, "live/videos_enabled", settings.videosEnabled) { v ->
                LiveTvPreferences.updateSettings { it.copy(videosEnabled = v) }
            }
        } else {
            switch(Res.string.mobile_music_enabled, Res.string.mobile_music_enabled_desc, "live/music_enabled", settings.musicEnabled) { v ->
                LiveTvPreferences.updateSettings { it.copy(musicEnabled = v) }
            }
            if (on) {
                switch(Res.string.mobile_music_while_browsing, Res.string.mobile_music_while_browsing_desc, "live/music_while_browsing", settings.musicWhileBrowsing) { v ->
                    LiveTvPreferences.updateSettings { it.copy(musicWhileBrowsing = v) }
                }
                switch(Res.string.mobile_music_background_play, Res.string.mobile_music_background_play_desc, "live/music_background_play", settings.musicBackgroundPlay) { v ->
                    LiveTvPreferences.updateSettings { it.copy(musicBackgroundPlay = v) }
                }
            }
        }
        // Its own settings (account, sources, playback) live inside the page itself.
        if (on) row {
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_media_open, stringResource(if (videos) Res.string.mobile_videos_enabled else Res.string.mobile_music_enabled)),
                description = stringResource(Res.string.settings_media_open_desc),
                isTablet = isTablet,
                onClick = { MediaPages.open(if (videos) MediaPages.VIDEOS else MediaPages.MUSIC) },
            )
        }
    }
}
