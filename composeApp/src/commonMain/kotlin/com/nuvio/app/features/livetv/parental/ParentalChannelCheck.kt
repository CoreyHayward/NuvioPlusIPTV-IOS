package com.nuvio.app.features.livetv.parental

import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.model.LiveUserState

/**
 * The group (id and name) whose PIN [channel] needs before it's opened straight away, or null.
 * The same rule as the TV app: the channel's own group, or the group a copy of it sits in.
 */
internal fun pinGroupFor(channel: LiveChannel, settings: LiveTvSettings, user: LiveUserState): Pair<String, String>? {
    if (ParentalControls.isLocked(channel.groupId, channel.group, settings, user.lockedGroups)) return channel.groupId to channel.group
    val spot = ChannelPlacement.groupOf(channel.key) ?: return null
    val name = user.customGroups.firstOrNull { it.id == spot }?.name.orEmpty()
    return if (ParentalControls.isLocked(spot, name, settings, user.lockedGroups)) spot to name else null
}
