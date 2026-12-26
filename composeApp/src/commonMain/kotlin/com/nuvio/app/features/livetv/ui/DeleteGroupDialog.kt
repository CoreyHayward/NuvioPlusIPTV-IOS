package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.livetv.model.ChannelGroup
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.livetv_delete_group_message
import nuvio.composeapp.generated.resources.livetv_delete_source_title
import org.jetbrains.compose.resources.stringResource

/** Your own groups can be deleted; a locked one only after it's been unlocked. */
internal fun canDeleteGroup(group: ChannelGroup): Boolean =
    group.id.startsWith(ChannelGroup.CUSTOM_PREFIX) && !group.locked

@Composable
internal fun DeleteGroupDialog(name: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.livetv_delete_source_title, stringResource(Res.string.action_delete), name),
        message = stringResource(Res.string.livetv_delete_group_message),
    ) {
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = stringResource(Res.string.action_delete), style = DialogButtonStyle.Destructive, onClick = onDelete)
        }
    }
}
