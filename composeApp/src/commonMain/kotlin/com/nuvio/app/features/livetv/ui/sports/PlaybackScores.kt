/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.ui.sports

import nuvio.composeapp.generated.resources.livetv_lc_unpin
import nuvio.composeapp.generated.resources.Res
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.sports.*

@Composable
internal fun PlaybackScores() {
    val pins by SportsLive.pins.collectAsStateWithLifecycle()
    if (pins.ids.isEmpty()) return
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val settings by SportsRepository.settings.collectAsStateWithLifecycle()
    val visible = pins.visible(profile, settings)
    if (visible.isEmpty()) return
    val games by SportsRepository.events.collectAsStateWithLifecycle()
    Column(Modifier.safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (id in visible) {
            val game = games.firstOrNull { it.id == id && it.state == GameState.LIVE } ?: continue
            val unpinLabel = org.jetbrains.compose.resources.stringResource(nuvio.composeapp.generated.resources.Res.string.livetv_lc_unpin)
            ScoreBadge(game, false, Modifier.clickable(onClickLabel = unpinLabel) {
                SportsLive.toggleScore(profile, id)
            })
        }
    }
}

@Composable
internal fun ScoreBadge(game: SportsEvent, hideScores: Boolean, modifier: Modifier) {
    val sides = game.ordered(SportsCatalog.league(game.leagueId)?.sport ?: Sport.OTHER)
    val text = if (sides.size == 2) sides.joinToString("    ") {
        it.team.abbr.ifBlank { it.team.name } + if (hideScores) "" else " " + it.score.orEmpty()
    } else game.title
    val spread = rememberSpread(game, hideScores)
    val words = buildAnnotatedString {
        append(text)
        if (spread != null) {
            append("    ")
            withStyle(SpanStyle(color = spread.color)) { append(spread.short) }
        }
    }
    Text(words, modifier.widthIn(max = 240.dp).background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(8.dp))
        .padding(horizontal = 12.dp, vertical = 8.dp), color = Color.White,
        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
}
