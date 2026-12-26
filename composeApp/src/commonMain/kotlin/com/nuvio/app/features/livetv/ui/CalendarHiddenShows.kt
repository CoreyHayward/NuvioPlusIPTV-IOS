package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import com.nuvio.app.features.livetv.calendar.CalendarHidden
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_ui_cal_hidden_unhide
import nuvio.composeapp.generated.resources.sharing_f_live_calendar_hidden_shows
import org.jetbrains.compose.resources.stringResource

/** The shows and movies taken off the Calendar, each with a tap to put it back. Nothing when none are. */
@Composable
internal fun CalendarHiddenShows(hidden: List<CalendarHidden>, isTablet: Boolean, onUnhide: (String) -> Unit) {
    if (hidden.isEmpty()) return
    SettingsSection(title = stringResource(Res.string.sharing_f_live_calendar_hidden_shows), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            hidden.sortedBy { it.name.lowercase() }.forEachIndexed { i, show ->
                if (i > 0) SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = show.name,
                    description = stringResource(Res.string.livetv_ui_cal_hidden_unhide),
                    isTablet = isTablet,
                    onClick = { onUnhide(show.id) },
                )
            }
        }
    }
}
