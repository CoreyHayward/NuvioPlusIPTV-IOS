package com.nuvio.app.features.livetv.home

import com.nuvio.app.features.livetv.model.ChannelGroup
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.model.LiveUserState
import com.nuvio.app.features.livetv.ondemand.OnDemandGroups
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyDirector
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyGenres
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyList
import com.nuvio.app.features.livetv.ondemand.VodCategory
import com.nuvio.app.features.livetv.ondemand.VodKind
import com.nuvio.app.features.livetv.parental.ParentalControls
import com.nuvio.app.features.livetv.sports.SportsCatalog
import com.nuvio.app.features.livetv.sports.SportsSettings
import com.nuvio.app.features.livetv.sports.Sport
import com.nuvio.app.features.livetv.ui.LiveTvListState
import com.nuvio.app.features.livetv.ui.tidyGenreLabel
import org.jetbrains.compose.resources.getString

/** A selectable source or a section heading in the existing Home row sheet. */
internal data class HomeRowSourceChoice(
    val source: String,
    val title: String,
    val detail: String? = null,
    val label: String = "",
    val heading: Boolean = false,
    val enabled: Boolean = true,
)

/** The visible list already enforces profile, hidden-channel and parental restrictions. */
internal fun homeChannelSourceChoices(
    list: LiveTvListState,
    names: Map<String, String>,
    customOnly: Boolean? = null,
    favoritesLabel: String? = null,
    recentLabel: String? = null,
): List<HomeRowSourceChoice> = listOfNotNull(
    favoritesLabel?.let { HomeRowSourceChoice(ChannelGroup.FAVORITES, it) },
    recentLabel?.let { HomeRowSourceChoice(ChannelGroup.RECENT, it) },
) + list.sections.asSequence()
    .filter { !it.group.special && !it.group.locked }
    .filter { customOnly == null || it.group.id.startsWith(ChannelGroup.CUSTOM_PREFIX) == customOnly }
    .map { section ->
        HomeRowSourceChoice(section.group.id, section.group.title,
            listOfNotNull(section.group.sourceId?.let(names::get), section.channels.size.toString()).joinToString(" · "))
    }.distinctBy { it.source }.toList()

internal fun homeVodSourceChoices(
    categories: List<VodCategory>,
    user: LiveUserState,
    settings: LiveTvSettings,
    names: Map<String, String>,
    moviesLabel: String,
    seriesLabel: String,
): List<HomeRowSourceChoice> = listOf(VodKind.MOVIE to moviesLabel, VodKind.SERIES to seriesLabel).flatMap { (kind, kindLabel) ->
    OnDemandGroups.visible(categories.filter { it.kind == kind }, user)
        .filterNot { ParentalControls.isLocked("vod:${it.uid}", it.name, settings, user.lockedGroups) }
        .map { category ->
            HomeRowSourceChoice(
                source = HomeLiveRow.VOD_GROUP_PREFIX + category.uid,
                title = OnDemandGroups.name(category, user, settings),
                detail = listOfNotNull(kindLabel, names[category.playlistId]?.takeIf { names.size > 1 }, category.count.toString()).joinToString(" · "),
                // Keep the raw provider name so turning cleanup off restores it on Home.
                label = category.name,
            )
        }
}.distinctBy { it.source }

/** Tidy View's rows to pick from; [genres] and [directors] are what your playlists have now. */
internal suspend fun homeTidySourceChoices(
    kinds: List<VodKind>,
    genres: Map<VodKind, List<String>>,
    directors: List<OnDemandTidyDirector>,
    moviesLabel: String,
    seriesLabel: String,
): HomeTidyChoices {
    fun kindLabel(kind: VodKind) = if (kind == VodKind.SERIES) seriesLabel else moviesLabel
    return HomeTidyChoices(
        lists = OnDemandTidyList.entries.flatMap { which ->
            kinds.map { k -> TidyHomeRows.list(which, k).let { HomeRowSourceChoice(it, TidyHomeRows.title(it, "")) } }
        },
        tiles = listOf(TidyHomeRows.GENRES, TidyHomeRows.DIRECTORS).map { HomeRowSourceChoice(it, TidyHomeRows.title(it, "")) },
        genres = kinds.flatMap { k ->
            genres[k].orEmpty().filter { OnDemandTidyGenres.byKey(it) != null }
                .map { key -> HomeRowSourceChoice(TidyHomeRows.genre(key, k), getString(tidyGenreLabel(key)), kindLabel(k)) }
                .sortedBy { it.title.lowercase() }
        },
        directors = directors.map { d -> HomeRowSourceChoice(TidyHomeRows.director(d.id), d.name, d.items.size.toString(), label = d.name) }
            .sortedBy { it.title.lowercase() },
    )
}

internal data class HomeTidyChoices(
    val lists: List<HomeRowSourceChoice> = emptyList(),
    val tiles: List<HomeRowSourceChoice> = emptyList(),
    val genres: List<HomeRowSourceChoice> = emptyList(),
    val directors: List<HomeRowSourceChoice> = emptyList(),
) {
    val all: List<HomeRowSourceChoice> get() = lists + tiles + genres + directors
}

internal fun homeSportsSourceChoices(
    settings: SportsSettings,
    sportsHeading: String,
    leaguesHeading: String,
    allSportsLabel: String? = null,
    /** How a sport's name reads; callers in composable code pass the resolved label. Defaults to the enum name (tests only). */
    sportLabel: (Sport) -> String = { it.name },
): List<HomeRowSourceChoice> {
    val leagues = SportsCatalog.ordered(settings).filter { SportsCatalog.shown(it, settings) }
    val sports = leagues.map { it.sport }.distinct()
    return listOfNotNull(allSportsLabel?.let { HomeRowSourceChoice("", it) }) +
        listOf(HomeRowSourceChoice("", sportsHeading, heading = true)) +
        sports.map { HomeRowSourceChoice("sport:${it.name}", "${it.icon}  ${sportLabel(it)}") } +
        listOf(HomeRowSourceChoice("", leaguesHeading, heading = true)) +
        leagues.map { HomeRowSourceChoice("league:${it.id}", "${it.sport.icon}  ${it.name}") }
}

/** Keep an offline, hidden or locked saved source without exposing its old title or making it selectable. */
internal fun keepUnavailableHomeSource(
    choices: List<HomeRowSourceChoice>,
    source: String?,
    unavailableTitle: String,
    unavailableDetail: String,
): List<HomeRowSourceChoice> = if (source == null || choices.any { !it.heading && it.source == source }) choices
    else listOf(HomeRowSourceChoice(source, unavailableTitle, unavailableDetail, enabled = false)) + choices

/** Changing what a row shows never creates a new row or changes its position/presentation. */
internal fun withHomeRowSource(row: HomeLiveRow, choice: HomeRowSourceChoice): HomeLiveRow =
    if (choice.heading || !choice.enabled) row
    else row.copy(source = choice.source, label = if (row.kind == HomeLiveRow.KIND_VOD) choice.label else row.label)
