package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.livetv.sports.SportsSpreads
import com.nuvio.app.features.livetv.sports.SportsSpreads.Cover
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_spread_covered
import nuvio.composeapp.generated.resources.livetv_spread_covered_by
import nuvio.composeapp.generated.resources.livetv_spread_covering
import nuvio.composeapp.generated.resources.livetv_spread_covering_by
import nuvio.composeapp.generated.resources.livetv_spread_label
import nuvio.composeapp.generated.resources.livetv_spread_not_covered
import nuvio.composeapp.generated.resources.livetv_spread_not_covering
import nuvio.composeapp.generated.resources.livetv_spread_opened
import nuvio.composeapp.generated.resources.livetv_spread_push
import nuvio.composeapp.generated.resources.livetv_spread_push_final
import nuvio.composeapp.generated.resources.livetv_spread_push_now
import nuvio.composeapp.generated.resources.livetv_spread_result
import org.jetbrains.compose.resources.stringResource

/** A game's spread ("KC -3.5") and, once there is a score to go by, whether the favourite is covering it. */
internal data class SpreadText(val line: String, val cover: Cover?) {
    /** For a card. */
    val short: String get() = when (cover) {
        Cover.YES -> "$line ✓"
        Cover.NO -> "$line ✗"
        Cover.PUSH -> "$line ="
        null -> line
    }
    val color: Color get() = when (cover) {
        Cover.YES -> Color(0xFF7BE3A0)
        Cover.NO -> Color(0xFFFF9C9E)
        else -> Color.White
    }

    /** In words: "KC -3.5 covering", and "KC -3.5 covered" once it is [over]. */
    @Composable
    fun words(over: Boolean): String = when (cover) {
        Cover.YES -> stringResource(if (over) Res.string.livetv_spread_covered else Res.string.livetv_spread_covering, line)
        Cover.NO -> stringResource(if (over) Res.string.livetv_spread_not_covered else Res.string.livetv_spread_not_covering, line)
        Cover.PUSH -> stringResource(Res.string.livetv_spread_push, line)
        null -> line
    }
}

/** [game]'s line while Point Spread is on, asking for it when it isn't known yet. */
@Composable
internal fun rememberSpreadLine(game: SportsEvent): SportsSpreads.Line? {
    val settings by SportsRepository.settings.collectAsStateWithLifecycle()
    if (!settings.showSpread) return null
    LaunchedEffect(game) { SportsSpreads.want(game) }
    val line by remember(game.id) { SportsSpreads.lines.map { it[game.id] }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = SportsSpreads.lines.value[game.id])
    return line
}

/** [game]'s spread for where it is shown; just the line with [hideScores], since the rest gives the score away. */
@Composable
internal fun rememberSpread(game: SportsEvent, hideScores: Boolean): SpreadText? {
    val line = rememberSpreadLine(game) ?: return null
    val label = SportsSpreads.label(game, line) ?: return null
    return SpreadText(label, if (hideScores) null else SportsSpreads.cover(game, line))
}

@Composable
internal fun SpreadLabel(spread: SpreadText, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelSmall) {
    Text(spread.short, modifier, color = spread.color, style = style, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
}

/** The rows of a game page: the spread, what it opened at and who is covering it ("Broncos covering by 2.5"). */
@Composable
internal fun spreadRows(game: SportsEvent, line: SportsSpreads.Line, hideScores: Boolean): List<Pair<String, String>> {
    val label = SportsSpreads.label(game, line) ?: return emptyList()
    val opened = SportsSpreads.openLabel(game, line)?.let { stringResource(Res.string.livetv_spread_opened) to it }
    val over = game.state == GameState.POST
    val result = (if (hideScores) null else SportsSpreads.margin(game, line))?.let { margin ->
        val ahead = (if (margin > 0) game.home else game.away)?.team?.name.orEmpty()
        stringResource(Res.string.livetv_spread_result) to
            if (margin == 0.0) stringResource(if (over) Res.string.livetv_spread_push_final else Res.string.livetv_spread_push_now)
            else stringResource(if (over) Res.string.livetv_spread_covered_by else Res.string.livetv_spread_covering_by, ahead, SportsSpreads.number(margin))
    }
    return listOfNotNull(stringResource(Res.string.livetv_spread_label) to label, opened, result)
}
