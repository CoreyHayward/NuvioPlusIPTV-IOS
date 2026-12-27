package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.LiveChannel

/*
 * A playlist group's id is its name while one playlist is on, and "<playlist>::<name>" while
 * several are. Locks, hidden groups and the other choices are saved by id, so they move when
 * the count does.
 */

/**
 * Old id to new ids for the groups in [now]. [before] is the list being replaced: it says which
 * playlist a plain name belonged to. When it can't, every playlist with that group takes it.
 * Portal (Stalker) groups keep one form of id, so they aren't touched.
 */
internal fun groupIdMoves(before: List<LiveChannel>, now: List<LiveChannel>, multi: Boolean): Map<String, List<String>> {
    val groups = now.filter { it.stalker == null }.map { it.sourceId to it.group }.distinct()
    if (!multi) return groups.associate { (source, group) -> "$source::$group" to listOf(group) }
    val owners = before.filter { it.stalker == null && it.groupId == it.group }
        .groupBy({ it.group }, { it.sourceId })
    return groups.groupBy({ it.second }, { it.first }).mapValues { (group, sources) ->
        val owned = sources.filter { it in owners[group].orEmpty() }
        owned.ifEmpty { sources }.map { "$it::$group" }
    }
}

/** The saved entries that change under [moves], for every profile's copy. */
internal fun movedGroupEntries(data: Map<String, PrefValue>, moves: Map<String, List<String>>): Map<String, PrefValue> {
    fun ids(id: String): List<String> = moves[id] ?: listOf(id)
    // A copied channel's tag carries the group it was copied into.
    fun spots(key: String): List<String> {
        val group = ChannelPlacement.groupOf(key) ?: return listOf(key)
        return ids(group).map { ChannelPlacement.keyFor(key, it) }
    }
    val changed = HashMap<String, PrefValue>()
    for ((name, value) in data) {
        val base = name.replace(LiveTvKeys.PROFILE_SUFFIX, "")
        if (value is PrefValue.StringSet) {
            val new = when (base) {
                LiveTvKeys.lockedGroups, LiveTvKeys.hiddenGroups, LiveTvKeys.favoriteGroups, LiveTvKeys.ownOrderLists ->
                    value.value.flatMapTo(LinkedHashSet()) { ids(it) }
                LiveTvKeys.hiddenChannels -> value.value.flatMapTo(LinkedHashSet()) { spots(it) }
                else -> continue
            }
            if (new != value.value) changed[name] = PrefValue.StringSet(new)
            continue
        }
        val raw = (value as? PrefValue.Str)?.value ?: continue
        val new = when (base) {
            LiveTvKeys.groupOrder -> LiveTvCodec.decodeStringList(raw).let { old ->
                old.flatMap { ids(it) }.distinct().takeIf { it != old }?.let(LiveTvCodec::encodeStringList)
            }
            LiveTvKeys.lastGroup -> moves[raw]?.first()
            LiveTvKeys.channelOrder, LiveTvKeys.channelCopies -> LiveTvCodec.decodeListMap(raw).let { old ->
                val moved = LinkedHashMap<String, List<String>>()
                old.forEach { (group, keys) ->
                    val newKeys = keys.flatMap { spots(it) }
                    ids(group).forEach { id -> moved[id] = (moved[id].orEmpty() + newKeys).distinct() }
                }
                moved.takeIf { it != old }?.let(LiveTvCodec::encodeListMap)
            }
            "group_names" -> LiveTvCodec.decodeStringMap(raw).let { old ->
                val moved = LinkedHashMap<String, String>()
                old.forEach { (group, shown) -> ids(group).forEach { moved[it] = shown } }
                moved.takeIf { it != old }?.let(LiveTvCodec::encodeStringMap)
            }
            "recent_groups" -> LiveTvCodec.decodeStringMap(raw).let { old ->
                old.mapValues { (_, group) -> ids(group).first() }.takeIf { it != old }?.let(LiveTvCodec::encodeStringMap)
            }
            LiveTvKeys.customGroups -> LiveTvCodec.decodeCustomGroups(raw).let { old ->
                old.map { g -> g.copy(channelKeys = g.channelKeys.flatMap { spots(it) }.distinct()) }
                    .takeIf { it != old }?.let(LiveTvCodec::encodeCustomGroups)
            }
            else -> null
        }
        if (new != null) changed[name] = PrefValue.Str(new)
    }
    return changed
}
