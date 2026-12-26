package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.model.LiveUserState
import com.nuvio.app.features.livetv.parental.ParentalControls

/** The PIN entered for recordings: all of them show until the app is closed. */
internal const val RECORDINGS_UNLOCK_ID = "rec:__all"

/**
 * The recordings that can be listed and played now (the TV app's rule). With a PIN set, a locked
 * group's recordings stay out until it is entered. The group is the channel's own; once the
 * channel is gone, the one saved with the recording; with neither, the recording waits for the PIN.
 */
internal fun openRecordings(
    recordings: List<LiveTvRecording>,
    channels: List<LiveChannel>,
    settings: LiveTvSettings,
    user: LiveUserState,
    unlocked: Set<String>,
): List<LiveTvRecording> {
    if (RECORDINGS_UNLOCK_ID in unlocked || !ParentalControls.enabled(settings) || recordings.isEmpty()) return recordings
    val keys = recordings.mapTo(HashSet()) { ChannelPlacement.baseKeyOf(it.channelKey) }
    val byKey = channels.asSequence().filter { it.key in keys }.associateBy { it.key }
    return recordings.filter { recording ->
        val channel = byKey[ChannelPlacement.baseKeyOf(recording.channelKey)]
        val groupId = channel?.groupId ?: recording.groupId
        val group = channel?.group ?: recording.group
        groupId != null && group != null && !ParentalControls.isLocked(groupId, group, settings, user.lockedGroups)
    }
}
