package com.nuvio.app.features.livetv.ui

/** The moves a playlist can make in the list: -1 (up) unless it's first, +1 (down) unless it's last. */
internal fun playlistMoveSteps(ids: List<String>, id: String): List<Int> {
    val at = ids.indexOf(id)
    if (at < 0) return emptyList()
    return listOfNotNull((-1).takeIf { at > 0 }, 1.takeIf { at < ids.lastIndex })
}
