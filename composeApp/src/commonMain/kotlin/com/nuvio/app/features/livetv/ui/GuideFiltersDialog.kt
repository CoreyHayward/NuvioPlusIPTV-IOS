package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.features.livetv.model.GuideCoverageFilter
import com.nuvio.app.features.player.languageLabelResForCode
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_clear
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.livetv_guide_filter_all_languages
import nuvio.composeapp.generated.resources.livetv_guide_filter_all_listings
import nuvio.composeapp.generated.resources.livetv_guide_filter_coverage
import nuvio.composeapp.generated.resources.livetv_guide_filter_has_listings
import nuvio.composeapp.generated.resources.livetv_guide_filter_include_unknown
import nuvio.composeapp.generated.resources.livetv_guide_filter_language
import nuvio.composeapp.generated.resources.livetv_guide_filter_loading_languages
import nuvio.composeapp.generated.resources.livetv_guide_filter_no_listings
import nuvio.composeapp.generated.resources.livetv_guide_filter_placeholder
import nuvio.composeapp.generated.resources.livetv_guide_filters
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GuideFiltersDialog(
    availableLanguages: Set<String>?,
    language: String?,
    includeUnknown: Boolean,
    coverage: GuideCoverageFilter,
    onApply: (String?, Boolean, GuideCoverageFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    var pickedLanguage by remember { mutableStateOf(language) }
    var keepUnknown by remember { mutableStateOf(includeUnknown) }
    var pickedCoverage by remember { mutableStateOf(coverage) }

    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.livetv_guide_filters)) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
        ) {
            Text(stringResource(Res.string.livetv_guide_filter_language), style = MaterialTheme.typography.titleSmall)
            DialogOption(
                text = stringResource(Res.string.livetv_guide_filter_all_languages),
                selected = pickedLanguage == null,
                onClick = { pickedLanguage = null },
            )
            val options = availableLanguages.orEmpty() + setOfNotNull(pickedLanguage)
            val labels = options.map { code -> code to (languageLabelResForCode(code)?.let { stringResource(it) } ?: code) }
            labels.sortedBy { it.second.lowercase() }.forEach { (code, label) ->
                DialogOption(text = label, selected = pickedLanguage == code, onClick = { pickedLanguage = code })
            }
            if (availableLanguages == null) {
                Text(stringResource(Res.string.livetv_guide_filter_loading_languages), style = MaterialTheme.typography.bodySmall)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
            ) {
                Text(
                    stringResource(Res.string.livetv_guide_filter_include_unknown),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = keepUnknown, onCheckedChange = { keepUnknown = it })
            }
            Text(stringResource(Res.string.livetv_guide_filter_coverage), style = MaterialTheme.typography.titleSmall)
            GuideCoverageFilter.entries.forEach { mode ->
                val label = when (mode) {
                    GuideCoverageFilter.ALL -> Res.string.livetv_guide_filter_all_listings
                    GuideCoverageFilter.HAS_LISTINGS -> Res.string.livetv_guide_filter_has_listings
                    GuideCoverageFilter.NO_LISTINGS -> Res.string.livetv_guide_filter_no_listings
                    GuideCoverageFilter.PLACEHOLDER_ONLY -> Res.string.livetv_guide_filter_placeholder
                }
                DialogOption(text = stringResource(label), selected = pickedCoverage == mode, onClick = { pickedCoverage = mode })
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_clear), onClick = {
                pickedLanguage = null
                keepUnknown = true
                pickedCoverage = GuideCoverageFilter.ALL
            })
            DialogButton(text = stringResource(Res.string.action_done), onClick = {
                onApply(pickedLanguage, keepUnknown, pickedCoverage)
            })
        }
    }
}
