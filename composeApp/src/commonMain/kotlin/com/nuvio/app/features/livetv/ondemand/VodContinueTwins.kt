package com.nuvio.app.features.livetv.ondemand

import com.nuvio.app.features.watching.domain.isSeriesLikeWatchingContentType
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.concurrent.Volatile

/** Collapses provider and add-on copies of the same title in Continue Watching. */
object VodContinueTwins {
    /** Visible progress id → older copies hidden behind it. */
    @Volatile private var hidden: Map<String, List<String>> = emptyMap()

    fun twinsOf(parentMetaId: String): List<String> = hidden[parentMetaId].orEmpty()

    /** Keeps the newest copy when a title was watched from both On Demand and add-ons. */
    fun collapse(entries: List<WatchProgressEntry>): List<WatchProgressEntry> {
        if (entries.none { isOnDemand(it.parentMetaId) }) {
            hidden = emptyMap()
            return entries
        }

        val sorted = entries.sortedByDescending { it.lastUpdatedEpochMs }
        val groups = sorted.indices
            .mapNotNull { index -> nameKey(sorted[index])?.let { it to index } }
            .groupBy({ it.first }, { it.second })
        val drop = HashSet<Int>()
        val twins = HashMap<String, MutableList<String>>()
        groups.values.forEach { indices ->
            if (indices.size < 2 || indices.none { isOnDemand(sorted[it].parentMetaId) }) return@forEach
            val shown = sorted[indices.first()].parentMetaId
            indices.drop(1).forEach { index ->
                val id = sorted[index].parentMetaId
                if (id == shown) return@forEach
                drop += index
                twins.getOrPut(shown) { mutableListOf() }.let { if (id !in it) it += id }
            }
        }
        hidden = twins.mapValues { (_, ids) -> ids.toList() }
        return if (drop.isEmpty()) sorted else sorted.filterIndexed { index, _ -> index !in drop }
    }

    private fun isOnDemand(id: String): Boolean = id.startsWith("${OnDemandPlayback.PROVIDER_ID}:")

    private fun nameKey(entry: WatchProgressEntry): String? {
        val name = VodTitles.displayTitle(entry.title)
            .lowercase()
            .replace(TRAILING_YEAR, "")
            .filter(Char::isLetterOrDigit)
        if (name.isEmpty()) return null
        return (if (entry.parentMetaType.isSeriesLikeWatchingContentType()) "s|" else "m|") + name
    }

    private val TRAILING_YEAR = Regex("""[\s(\[]*(19|20)\d{2}[)\]]?\s*$""")
}
