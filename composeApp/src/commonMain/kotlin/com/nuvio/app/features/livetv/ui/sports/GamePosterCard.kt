package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.sports.GameOfShow
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.Sport
import com.nuvio.app.features.livetv.sports.SportsCatalog
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.SportsLive
import com.nuvio.app.features.livetv.sports.SportsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** The game [program] on [channelKey] is (see [GameOfShow]), or null. */
@Composable
internal fun rememberGameOn(channelKey: String?, program: EpgProgram?): SportsEvent? {
    val sports by SportsRepository.settings.collectAsStateWithLifecycle()
    if (channelKey == null || !sports.showInSidebar) return null
    // Nothing listed (a channel named after its game): the live game on it, if there is one.
    if (program == null) return SportsLive.cardByChannel.collectAsStateWithLifecycle().value[channelKey]
    // A game on now is known at once, so no other picture shows first.
    var found by remember(channelKey, program.startMs, program.title) {
        mutableStateOf(SportsLive.cardByChannel.value[channelKey]?.takeIf { program.isLive(LiveTvClock.nowMs()) })
    }
    LaunchedEffect(channelKey, program.startMs, program.stopMs, program.title) {
        combine(SportsRepository.known, SportsRepository.matches, SportsLive.cardByChannel) { known, matches, live -> Triple(known, matches, live) }
            .conflate()
            .collect { (known, matches, live) ->
                found = withContext(Dispatchers.Default) { GameOfShow.find(channelKey, program, known, matches, live, LiveTvClock.nowMs()) }
            }
    }
    return found
}

/**
 * A game where a movie or a series would have its poster, in the design picked in Sports settings. It fills the box it is
 * in, upright or wide, with everything on it made bigger or smaller to fit. [aired]: a recording or a replay, so never the
 * score, the clock or who won. [heading]: the league and the clock on top.
 */
@Composable
internal fun GamePosterCard(ev: SportsEvent, modifier: Modifier = Modifier, aired: Boolean = false, heading: Boolean = true) {
    val settings by SportsRepository.settings.collectAsStateWithLifecycle()
    val use24h = LiveTvPreferences.settings.collectAsStateWithLifecycle().value.use24HourClock
    val league = SportsCatalog.league(ev.leagueId)
    val sides = ev.ordered(league?.sport ?: Sport.OTHER)
    val hide = settings.hideScores || aired
    val colors = MaterialTheme.nuvio.colors
    BoxWithConstraints(modifier) {
        val tall = maxHeight > maxWidth
        // The card is laid out at one size and scaled to the box: as wide as it needs, or as tall when the box is flat.
        val scale = if (tall) minOf(maxWidth / 160.dp, maxHeight / 238.dp) else minOf(maxWidth / 212.dp, maxHeight / 112.dp)
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, 1f)) {
            StyledGameCard(
                ev, league, sides, hide, if (tall) FaceSize.TALL else FaceSize.SMALL, Modifier.fillMaxSize(), fills = true,
                header = {
                    if (heading) {
                        LeagueMark(league, 16.dp)
                        Text(league?.short.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1)
                        if (!aired && ev.state == GameState.LIVE) Text(whenLabel(ev, LiveTvClock.nowMs(), use24h, hide), style = MaterialTheme.typography.labelSmall, color = SportsLiveRed, maxLines = 1)
                    } else Spacer(Modifier.weight(1f))
                },
                footer = null,
            )
        }
    }
}
