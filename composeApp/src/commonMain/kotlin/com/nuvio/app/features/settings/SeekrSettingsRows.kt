package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.player.thumbs.SeekrThumbs
import com.nuvio.app.features.player.thumbs.seekrKey
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.iptv_seekr_key
import nuvio.composeapp.generated.resources.iptv_seekr_key_bad
import nuvio.composeapp.generated.resources.iptv_seekr_key_phone_desc
import nuvio.composeapp.generated.resources.iptv_seekr_page_invalid
import nuvio.composeapp.generated.resources.iptv_seekr_subtitle
import nuvio.composeapp.generated.resources.iptv_seekr_title
import org.jetbrains.compose.resources.stringResource

/** Settings > Playback > Seek Thumbnails: Seekr's switch, and its key while the switch is on. */
@Composable
internal fun SeekrSettingsRows(thumbnailsOn: Boolean, isTablet: Boolean) {
    val s by SeekrThumbs.settings.collectAsState()
    SettingsSwitchRow(
        title = stringResource(Res.string.iptv_seekr_title),
        description = stringResource(Res.string.iptv_seekr_subtitle),
        checked = s.enabled,
        enabled = thumbnailsOn,
        isTablet = isTablet,
        onCheckedChange = { on -> SeekrThumbs.save { it.copy(enabled = on) } },
    )
    if (!s.enabled || !thumbnailsOn) return

    // Not kept through a restart of the screen: a key isn't written anywhere but its own file.
    var draft by remember(s.apiKey) { mutableStateOf(s.apiKey) }
    var invalid by remember(draft) { mutableStateOf(false) }
    var unconfirmed by remember { mutableStateOf(false) }
    LaunchedEffect(s.apiKey) {
        unconfirmed = false
        if (s.ready) unconfirmed = !SeekrThumbs.confirms(s.apiKey)
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(Res.string.iptv_seekr_key_phone_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsSecretTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            label = stringResource(Res.string.iptv_seekr_key),
            isError = invalid,
        )
        if (invalid || unconfirmed) {
            Text(
                stringResource(if (invalid) Res.string.iptv_seekr_page_invalid else Res.string.iptv_seekr_key_bad),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(
            onClick = {
                val key = if (draft.isBlank()) "" else seekrKey(draft)
                if (key == null) invalid = true else SeekrThumbs.save { it.copy(apiKey = key) }
            },
            enabled = draft.trim() != s.apiKey,
        ) { Text(stringResource(Res.string.action_save)) }
    }
}
