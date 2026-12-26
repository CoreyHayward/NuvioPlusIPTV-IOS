package com.nuvio.app.features.livetv.reminders

import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.livetv.sports.GameAlerts
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_notices_off
import org.jetbrains.compose.resources.getString

private val scope = MainScope()

/**
 * A reminder or a recording was just set: without the notification permission (Android 13 and up)
 * nothing about it would ever show, so ask, and say so when it's refused. [onRefused] closes
 * whatever is open over the app, which would otherwise cover that message.
 */
internal fun askForNotices(onRefused: () -> Unit = {}) {
    GameAlerts.askForNotifications { allowed ->
        if (!allowed) scope.launch {
            onRefused()
            NuvioToastController.show(getString(Res.string.livetv_notices_off))
        }
    }
}
