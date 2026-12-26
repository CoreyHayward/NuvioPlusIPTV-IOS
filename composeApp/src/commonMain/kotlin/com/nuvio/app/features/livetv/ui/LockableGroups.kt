package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.livetv.model.LiveUserState
import com.nuvio.app.features.livetv.model.ChannelGroup
import com.nuvio.app.features.livetv.model.LiveChannel

/**
 * The channel groups the Locked groups list offers: the ones in Live TV, then any locked group with
 * nothing showing there (all its channels hidden, say), so its lock can still be changed.
 */
internal fun lockableGroups(listed: List<ChannelGroup>, channels: List<LiveChannel>, user: LiveUserState): List<ChannelGroup> {
    val groups = listed.filter { !it.special && it.id != ChannelGroup.ALL }
    val missing = user.lockedGroups - groups.mapTo(HashSet()) { it.id }
    if (missing.isEmpty()) return groups
    val rest = LinkedHashMap<String, ChannelGroup>()
    channels.forEach { c ->
        if (c.groupId in missing && !user.hidesPlaylistOf(c)) {
            rest.getOrPut(c.groupId) { ChannelGroup(c.groupId, user.groupNames[c.groupId] ?: c.group, 0, sourceId = c.sourceId) }
        }
    }
    user.customGroups.forEach { g -> if (g.id in missing) rest[g.id] = ChannelGroup(g.id, g.name, 0) }
    return groups + rest.values
}
