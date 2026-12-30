package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.ondemand.OnDemandRepository
import com.nuvio.app.features.livetv.ondemand.VodItem
import com.nuvio.app.features.livetv.ondemand.VodKind
import com.nuvio.app.features.livetv.parental.ParentalControls
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_vod_movies
import nuvio.composeapp.generated.resources.livetv_vod_series
import org.jetbrains.compose.resources.stringResource

/**
 * One of Tidy View's lists, genres or directors on its own, opened from a row or tile on Home. Shows
 * every playlist's titles, whether Tidy View is on or not; Back returns to Home.
 */
@Composable
internal fun OnDemandTidyFolderScreen(
    folder: String,
    kindKey: String,
    title: String,
    onBack: () -> Unit,
    actions: OnDemandActions,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val version by OnDemandRepository.version.collectAsStateWithLifecycle()
    val user by LiveTvPreferences.userState.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
    var kind by rememberSaveable(folder) { mutableStateOf(kindKey) }
    var selected by remember { mutableStateOf<VodItem?>(null) }
    // A genre has both movies and series when you have both; a list's row is one of them, a director's films are movies.
    val kinds by produceState(emptySet<VodKind>(), folder, version, user, settings, unlocked) {
        value = if (folder.startsWith("genre:")) tidyFolderKinds(folder, null, home = true) else emptySet()
    }
    Column(modifier = modifier.fillMaxSize().background(tokens.colors.background).statusBarsPadding().liveTvSideInsets()) {
        NuvioScreenHeader(
            title = title,
            topPadding = tokens.spacing.screenTop,
            onBack = onBack,
            modifier = Modifier.padding(horizontal = NuvioTokens.Space.s8),
        )
        if (kinds.size > 1) Row(
            Modifier.fillMaxWidth().padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s6),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        ) {
            Chip(label = stringResource(Res.string.livetv_vod_movies), selected = kind == VodKind.MOVIE.key, onClick = { kind = VodKind.MOVIE.key })
            Chip(label = stringResource(Res.string.livetv_vod_series), selected = kind == VodKind.SERIES.key, onClick = { kind = VodKind.SERIES.key })
        }
        OnDemandTidyContent(VodKind.of(kind), playlist = null, onItem = { selected = it }, folder = folder,
            onFolder = { if (it == null) onBack() }, modifier = Modifier.fillMaxSize(), home = true, title = title)
    }
    selected?.let { item -> OnDemandTitleSheet(item = item, actions = actions, onDismiss = { selected = null }) }
}
