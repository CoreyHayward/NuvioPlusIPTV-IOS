package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.EpgAssignment

/**
 * Whether a hand-picked guide still counts. One whose guide was deleted or switched off doesn't:
 * the channel is matched automatically until the guide comes back. "No guide" always counts.
 * [guides] are the guides in use; empty means they aren't known yet.
 */
internal fun guidePickCounts(pick: EpgAssignment, guides: Set<String>): Boolean =
    pick.isNone || guides.isEmpty() || pick.sourceId in guides
