package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeHeroSection
import com.nuvio.app.features.home.components.HomeSkeletonHero
import com.nuvio.app.features.livetv.ondemand.OnDemandRepository
import com.nuvio.app.features.livetv.ondemand.VodItem
import com.nuvio.app.features.livetv.ondemand.VodKind
import com.nuvio.app.features.mdblist.MdbListMetadataService
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Home's banner at the top of On Demand: titles from this page that have a wide picture (this week's trending ones
 * with Tidy View on, else the newest). A tap opens the same title sheet as its poster.
 */

/** A title the banner can show; [tmdbId] when it's already known. */
internal data class OnDemandBannerPick(val item: VodItem, val tmdbId: String?)

/** One of the banner's titles: yours, and its details as Home's banner shows them. */
internal data class OnDemandBannerTitle(val item: VodItem, val meta: MetaPreview)

/** [titles] is null while they're looked up, and empty when there are none (no banner then). */
internal class OnDemandBannerState(val titles: List<OnDemandBannerTitle>?) {
    val shown: Boolean get() = titles == null || titles.isNotEmpty()
}

/** The last pages' banners, so coming back to On Demand shows one straight away. */
private object OnDemandBanners {
    private val kept = LinkedHashMap<String, List<OnDemandBannerTitle>>()
    operator fun get(key: String) = kept[key]
    fun keep(key: String, titles: List<OnDemandBannerTitle>) {
        kept.remove(key)
        kept[key] = titles
        while (kept.size > 4) kept.remove(kept.keys.first())
    }
}

/**
 * The banner for the page [key] (kind, playlist, what's hidden…), from the first of [picks] with a wide picture. Null
 * [picks]: the page's titles aren't read yet. Once found, the banner stays as it is while the page refreshes.
 */
@Composable
internal fun rememberOnDemandBanner(key: String, picks: List<OnDemandBannerPick>?): OnDemandBannerState {
    var found by remember(key) { mutableStateOf(OnDemandBanners[key]) }
    val ids = picks?.map { it.item.uid }
    LaunchedEffect(key, ids) {
        if (picks == null || !found.isNullOrEmpty()) return@LaunchedEffect
        val titles = findBannerTitles(picks)
        if (titles.isNotEmpty()) OnDemandBanners.keep(key, titles)
        found = titles
    }
    return OnDemandBannerState(found)
}

private suspend fun findBannerTitles(picks: List<OnDemandBannerPick>): List<OnDemandBannerTitle> {
    val titles = ArrayList<OnDemandBannerTitle>()
    // A few at a time, and never long: the page works without a banner.
    withTimeoutOrNull(LOOK_MS) {
        for (some in picks.take(MOST_LOOKED_AT).chunked(4)) {
            coroutineScope { some.map { async { bannerTitle(it) } }.awaitAll() }.filterNotNull().forEach { t ->
                if (titles.size < BANNER_TITLES && titles.none { it.meta.id == t.meta.id }) titles += t
            }
            if (titles.size >= BANNER_TITLES) break
        }
    }
    return titles
}

private suspend fun bannerTitle(pick: OnDemandBannerPick): OnDemandBannerTitle? = try {
    val raw = (pick.tmdbId ?: pick.item.tmdbId ?: OnDemandRepository.match(pick.item)?.tmdbId)?.trim().orEmpty()
    val id = when {
        raw.isEmpty() || raw == "0" -> null
        raw.all { it.isDigit() } -> "tmdb:$raw"
        else -> raw
    }
    val type = if (pick.item.kind == VodKind.SERIES) "series" else "movie"
    val details = id?.let { MetaDetailsRepository.fetch(type = type, id = it) }
    if (id == null || details == null || details.background.isNullOrBlank()) null
    else OnDemandBannerTitle(pick.item, details.toBanner(id, type))
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

private suspend fun MetaDetails.toBanner(id: String, type: String): MetaPreview {
    val mdb = MdbListSettingsRepository.run { ensureLoaded(); uiState.value }
    val ratings = if (!mdb.isActive || !mdb.showOnHero) emptyList()
        else withTimeoutOrNull(3_000L) { MdbListMetadataService.enrichMeta(meta = this@toBanner, fallbackItemId = id, settings = mdb).externalRatings }.orEmpty()
    return MetaPreview(
        id = id, type = type, name = name, poster = poster, banner = background, logo = logo, description = description,
        releaseInfo = releaseInfo, imdbRating = imdbRating, genres = genres, runtime = runtime, status = status,
        ageRating = ageRating, language = language, externalRatings = ratings,
    )
}

/** The banner itself (its shape in grey while its titles are looked up). */
@Composable
internal fun OnDemandBanner(state: OnDemandBannerState, viewportHeight: Dp, listState: LazyListState, onItem: (VodItem) -> Unit) {
    val titles = state.titles
    if (titles == null) {
        HomeSkeletonHero(viewportHeight = viewportHeight)
        return
    }
    val mdb by remember { MdbListSettingsRepository.ensureLoaded(); MdbListSettingsRepository.uiState }.collectAsStateWithLifecycle()
    val look by remember { MetaScreenSettingsRepository.ensureLoaded(); MetaScreenSettingsRepository.uiState }.collectAsStateWithLifecycle()
    HomeHeroSection(
        items = remember(titles) { titles.map { it.meta } },
        viewportHeight = viewportHeight,
        listState = listState,
        showImdbRating = look.showOverallRatings,
        showMdbListRatings = mdb.isActive && mdb.showOnHero,
        ratingOrder = mdb.ratingOrder,
        onItemClick = { meta -> titles.firstOrNull { it.meta.id == meta.id }?.let { onItem(it.item) } },
    )
}

private const val BANNER_TITLES = 8
private const val MOST_LOOKED_AT = 20
private const val LOOK_MS = 9_000L
