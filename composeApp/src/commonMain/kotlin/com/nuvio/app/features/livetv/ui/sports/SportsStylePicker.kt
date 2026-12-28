package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.iptv_sports_live
import nuvio.composeapp.generated.resources.livetv_sports_design_gradient
import nuvio.composeapp.generated.resources.livetv_sports_design_split
import nuvio.composeapp.generated.resources.livetv_sports_design_stacked
import nuvio.composeapp.generated.resources.livetv_sports_design_tiles
import nuvio.composeapp.generated.resources.livetv_sports_show_scores
import nuvio.composeapp.generated.resources.livetv_sports_style_pick_hint
import nuvio.composeapp.generated.resources.livetv_sports_style_pick_title
import nuvio.composeapp.generated.resources.sports_sample_foxes
import nuvio.composeapp.generated.resources.sports_sample_tridents
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal val SportsCardStyle.label: StringResource
    get() = when (this) {
        SportsCardStyle.SPLIT -> Res.string.livetv_sports_design_split
        SportsCardStyle.GRADIENT -> Res.string.livetv_sports_design_gradient
        SportsCardStyle.STACKED -> Res.string.livetv_sports_design_stacked
        SportsCardStyle.TILES -> Res.string.livetv_sports_design_tiles
    }

/** A made-up game: real teams would look like a pick for somebody. */
@Composable
private fun SampleCard(style: SportsCardStyle, hideScores: Boolean, size: FaceSize, modifier: Modifier = Modifier) {
    val tones = remember { cardTones(Color(0xFFE8641C), Color(0xFF17A3AC)) }
    val big = size == FaceSize.BIG
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).gameCardBack(style, tones, MaterialTheme.nuvio.colors.surface, event = false)
            .padding(horizontal = if (big) 12.dp else 5.dp, vertical = if (big) 12.dp else 5.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (big) SportsBadge(stringResource(Res.string.iptv_sports_live), SportsLiveRed)
        Box(Modifier.fillMaxWidth().heightIn(min = if (big) 100.dp else 78.dp), contentAlignment = Alignment.Center) {
            GameFace(style, tones, listOf(FaceTeam("Foxes", "FOX"), FaceTeam("Tridents", "TRI")), if (hideScores) null else "17" to "20", -1, size) { i, at ->
                Image(painterResource(if (i == 0) Res.drawable.sports_sample_foxes else Res.drawable.sports_sample_tridents), contentDescription = null, modifier = Modifier.size(at))
            }
        }
    }
}

/**
 * The four card designs, shown once per profile when Sports opens. Tapping one shows it big; Done takes it. Closing it any
 * other way keeps the one in use (Split, unless another was picked before).
 */
@Composable
internal fun SportsStylePicker(hideScores: Boolean, onHideScores: (Boolean) -> Unit, onPick: (SportsCardStyle) -> Unit, onDismiss: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val current = sportsCardStyle()
    var picked by remember { mutableStateOf(current) }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.livetv_sports_style_pick_title), message = stringResource(Res.string.livetv_sports_style_pick_hint)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SampleCard(picked, hideScores, FaceSize.BIG)
            SportsCardStyle.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { style ->
                        val chosen = style == picked
                        val shape = RoundedCornerShape(16.dp)
                        Column(
                            Modifier.weight(1f).clip(shape).background(tokens.colors.surfaceElevated)
                                .border(if (chosen) 2.dp else 1.dp, if (chosen) tokens.colors.accent else tokens.colors.borderDefault, shape)
                                .selectable(selected = chosen, role = Role.RadioButton) { picked = style }.padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SampleCard(style, hideScores, FaceSize.SMALL)
                            Text(stringResource(style.label), style = MaterialTheme.typography.labelLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().toggleable(value = !hideScores, role = Role.Switch) { onHideScores(!it) }.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.livetv_sports_show_scores), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold)
                Switch(checked = !hideScores, onCheckedChange = null)
            }
        }
        DialogButton(stringResource(Res.string.action_done), onClick = { onPick(picked) }, modifier = Modifier.fillMaxWidth(), style = DialogButtonStyle.Primary)
    }
}
