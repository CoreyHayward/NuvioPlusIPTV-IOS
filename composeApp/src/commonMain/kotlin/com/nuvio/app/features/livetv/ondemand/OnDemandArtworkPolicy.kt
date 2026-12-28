package com.nuvio.app.features.livetv.ondemand

import com.nuvio.app.features.home.MetaPreview
import kotlin.math.abs

internal enum class OnDemandArtworkSource(
    /** How a pick is saved. "TMDB" was saved for everyone as the old default, so it means "never picked". */
    val saved: String,
) {
    TMDB("TMDB_PICKED"), ADDONS("ADDONS"), PROVIDER("PROVIDER");

    companion object {
        /** Never picked: your add-ons' posters in their order, like the rest of the app. */
        fun of(value: String?): OnDemandArtworkSource = entries.firstOrNull { it.saved == value } ?: ADDONS
    }
}

/** An addon result supplies artwork; its arbitrary metadata ID never becomes a playback TMDB ID. */
internal data class OnDemandArtworkIdentity(val match: VodMatch?, val imdbId: String? = null, val manual: Boolean = false)

internal object OnDemandArtworkPolicy {
    private val imdbPattern = Regex("tt[0-9]+")
    fun image(value: String?): String? = value?.takeIf {
        it.length <= 4096 && (it.startsWith("https://", true) || it.startsWith("http://", true))
    }

    fun choose(item: VodItem, identity: OnDemandArtworkIdentity, candidates: List<MetaPreview>): MetaPreview? {
        val type = if (item.kind == VodKind.MOVIE) setOf("movie") else setOf("series", "tv")
        val possible = candidates.filter { it.type in type && image(it.poster) != null }
            .distinctBy { "${it.type}:${it.id}" }
        val imdb = identity.imdbId?.takeIf(imdbPattern::matches)
        val tmdb = identity.match?.tmdbId ?: item.tmdbId
        val byId = imdb?.let { possible.firstOrNull { c -> c.id.removePrefix("imdb:") == it } }
            ?: tmdb?.let { possible.firstOrNull { c -> c.id == "tmdb:$it" } }
        // A higher add-on can have the same title under another kind of id: its poster comes first.
        if (byId != null) return possible.takeWhile { it !== byId }
            .filterNot { (tmdb != null && it.id.startsWith("tmdb:") && it.id != "tmdb:$tmdb") ||
                (imdb != null && imdbPattern.matches(it.id.removePrefix("imdb:")) && it.id.removePrefix("imdb:") != imdb) }
            .firstOrNull { VodTitles.normalize(it.name) == VodTitles.normalize(byId.name) && sameTitle(it, byId) } ?: byId
        val wanted = VodTitles.normalize(item.displayTitle)
        val year = item.year ?: VodTitles.yearInTitle(item.name)
        val exact = possible.filter { candidate ->
            val candidateImdb = candidate.id.removePrefix("imdb:").takeIf(imdbPattern::matches)
            val explicitTmdb = candidate.id.removePrefix("tmdb:").takeIf { candidate.id.startsWith("tmdb:") }
            (imdb == null || candidateImdb == null || candidateImdb == imdb) &&
                (tmdb == null || explicitTmdb == null || explicitTmdb == tmdb) &&
                VodTitles.normalize(candidate.name) == wanted &&
                (year == null || VodTitles.yearOf(candidate.releaseInfo.orEmpty())?.let { abs(it - year) <= 1 } == true)
        }
        if (exact.size == 1) return exact.single()
        val inYear = year?.let { wantedYear -> exact.filter { VodTitles.yearOf(it.releaseInfo.orEmpty()) == wantedYear } } ?: return null
        // Several add-ons with the same title: the highest one's. Several titles: none is picked.
        return inYear.firstOrNull()?.takeIf { first -> inYear.drop(1).all { sameTitle(first, it) } }
    }

    /** Whether two same-named results are one title under different kinds of id (same kind and year). */
    private fun sameTitle(a: MetaPreview, b: MetaPreview): Boolean {
        fun space(id: String) = if (imdbPattern.matches(id.removePrefix("imdb:"))) "imdb" else id.substringBefore(':', "")
        val year = VodTitles.yearOf(a.releaseInfo.orEmpty()) ?: return false
        return a.type == b.type && year == VodTitles.yearOf(b.releaseInfo.orEmpty()) &&
            space(a.id).isNotEmpty() && space(b.id).isNotEmpty() && space(a.id) != space(b.id)
    }

    fun overlay(item: VodItem, identity: OnDemandArtworkIdentity, meta: MetaPreview, now: Long): VodMatch = VodMatch(
        poster = image(meta.poster).orEmpty(),
        title = meta.name.take(500).ifBlank { identity.match?.title ?: item.displayTitle },
        // The existing identity, or an authoritative provider id, survives changing artwork source.
        tmdbId = identity.match?.tmdbId ?: item.tmdbId?.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true },
        checkedMs = now,
    )
}
