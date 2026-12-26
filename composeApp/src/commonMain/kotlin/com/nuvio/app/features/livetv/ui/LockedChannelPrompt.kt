package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.parental.pinGroupFor

private fun pinGroup(channel: LiveChannel) =
    pinGroupFor(channel, LiveTvPreferences.currentSettings(), LiveTvPreferences.currentUserState())

/** Whether [channel] needs the PIN right now. */
internal fun needsPin(channel: LiveChannel): Boolean = pinGroup(channel) != null

/** Asks for the PIN of [channel]'s locked group, then calls [onUnlocked] once nothing else locks it. */
@Composable
internal fun LockedChannelPrompt(channel: LiveChannel, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    val (id, title) = pinGroup(channel) ?: return
    UnlockGroupDialog(id, title, onDismiss) { if (!needsPin(channel)) onUnlocked() }
}
