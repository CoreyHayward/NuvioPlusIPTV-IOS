package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.livetv.player.LiveSleepTimer
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.livetv_player_sleep_minutes
import nuvio.composeapp.generated.resources.livetv_player_sleep_off
import nuvio.composeapp.generated.resources.livetv_player_sleep_timer
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SleepTimerDialog(on: Boolean, onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.livetv_player_sleep_timer)) {
        DialogOption(text = stringResource(Res.string.livetv_player_sleep_off), selected = !on, onClick = { onPick(null) })
        LiveSleepTimer.choices.forEach { minutes ->
            DialogOption(text = stringResource(Res.string.livetv_player_sleep_minutes, minutes), selected = false, onClick = { onPick(minutes) })
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
        }
    }
}
