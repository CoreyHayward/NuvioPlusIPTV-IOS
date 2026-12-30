package com.nuvio.app.features.livetv.home

import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.VideoPlaying
import com.nuvio.app.features.livetv.ondemand.OnDemandGenreIndex
import com.nuvio.app.features.livetv.ondemand.OnDemandRepository
import com.nuvio.app.features.livetv.ondemand.OnDemandTidy
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyCard
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyDirector
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyGenres
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyList
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyPage
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyParts
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyScope
import com.nuvio.app.features.livetv.ondemand.VodKind
import com.nuvio.app.features.livetv.parental.ParentalControls
import com.nuvio.app.features.livetv.record.RecordingOptimizationPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A genre or director tile on Home: the Tidy View page it opens, and what it shows. */
internal data class HomeTidyTile(
    val folder: String,
    val kind: VodKind,
    /** A genre's key (its name is in the app's language), or null for a director. */
    val genre: String? = null,
    val name: String = "",
    val photo: String? = null,
    val count: Int? = null,
)

/**
 * Home's Tidy View rows: titles for the lists, genres and directors, and tiles for the rows of
 * genres and directors. They come from the same saved page as Tidy View itself, for every playlist,
 * with hidden and locked groups and adult titles left out. New lists are only fetched while the app
 * is open and no video plays.
 */
internal object HomeTidyRowsData {
    private val _cards = MutableStateFlow<Map<String, List<OnDemandTidyCard>>>(emptyMap())
    /** Each poster row's titles, by row id. */
    val cards: StateFlow<Map<String, List<OnDemandTidyCard>>> = _cards

    private val _tiles = MutableStateFlow<Map<String, List<HomeTidyTile>>>(emptyMap())
    /** Each tile row's tiles, by row id. */
    val tiles: StateFlow<Map<String, List<HomeTidyTile>>> = _tiles

    private fun idle() = VideoPlaying.open.value == 0 && RecordingOptimizationPlatform.foreground.value

    fun start(scope: CoroutineScope, rows: Flow<List<HomeLiveRow>>) {
        scope.launch {
            combine(
                rows.distinctUntilChanged(),
                combine(OnDemandRepository.version, OnDemandGenreIndex.updates) { version, sorted -> version to sorted },
                combine(LiveTvPreferences.activeProfile, LiveTvPreferences.userState, LiveTvPreferences.settings) { profile, user, settings -> Triple(profile, user, settings) },
                combine(LiveTvPreferences.playlists, ParentalControls.unlocked) { playlists, unlocked -> playlists to unlocked },
                combine(VideoPlaying.open, RecordingOptimizationPlatform.foreground) { video, foreground -> video == 0 && foreground }.distinctUntilChanged(),
            ) { list, _, _, _, idle -> list to idle }
                .collectLatest { (list, idle) ->
                    val ids = list.mapTo(HashSet()) { it.id }
                    _cards.update { it.filterKeys { id -> id in ids } }
                    _tiles.update { it.filterKeys { id -> id in ids } }
                    if (list.isEmpty() || !idle) return@collectLatest
                    try { read(list) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* The rows keep what they had. */ }
                }
        }
    }

    private suspend fun read(rows: List<HomeLiveRow>) {
        val wanted = rows.mapNotNull { row -> TidyHomeRows.of(row.source)?.let { row to it } }
        val scopes = VodKind.entries.associateWith { OnDemandRepository.tidyScope(it, null, home = true) }
        val genres = HashMap<VodKind, List<String>>()
        for ((kind, scope) in scopes) {
            val here = wanted.filter { (_, what) -> uses(what, kind) }
            if (here.isEmpty()) continue
            val tiles = here.any { it.second == TidyHomeRow.Genres }
            val hidden = scope.user.vodTidyHidden.filterTo(HashSet()) { !it.startsWith("part:") } + notNeeded(here.map { it.second })
            OnDemandTidy.source.pages(scope, hidden).collect { page -> show(scope, here, page) { if (tiles) genres[kind] = it; genres } }
            for ((row, what) in here) if (what is TidyHomeRow.Director) {
                // One hidden in Tidy View is hidden here too.
                val found = if ("dir${what.id}" in scope.user.vodTidyHidden) null else OnDemandTidy.source.director(scope, what.id, row.label)
                if (OnDemandRepository.tidyCatalog.isCurrent(scope)) put(scope, row, found?.items.orEmpty())
            }
        }
        // Everything is on screen; now new titles are sorted into genres and adult ones marked (nothing to do most times).
        // When that changes something, these rows are read again.
        for ((kind, scope) in scopes) {
            val here = wanted.filter { (_, what) -> uses(what, kind) }
            if (here.isNotEmpty()) OnDemandGenreIndex.ensure(scope, ::idle, includeGenres = here.any { it.second is TidyHomeRow.Genre || it.second == TidyHomeRow.Genres })
        }
    }

    private suspend fun show(scope: OnDemandTidyScope, rows: List<Pair<HomeLiveRow, TidyHomeRow>>, page: OnDemandTidyPage, genres: (List<String>) -> Map<VodKind, List<String>>) {
        if (!OnDemandRepository.tidyCatalog.isCurrent(scope)) return
        for ((row, what) in rows) when (what) {
            // While a first list is still being fetched there's nothing to show yet: the row keeps what it has.
            is TidyHomeRow.Listed -> page.rows[what.list].orEmpty().let { if (it.isNotEmpty() || !page.loading) put(scope, row, it) }
            is TidyHomeRow.Genre -> genreCards(scope, what.key, page).let { if (it.isNotEmpty() || !page.loading) put(scope, row, it) }
            TidyHomeRow.Directors -> if (page.directors.isNotEmpty() || !page.loading) _tiles.update { it + (row.id to page.directors.map(::tile)) }
            TidyHomeRow.Genres -> {
                val found = genres(page.genres.filter { it != OnDemandRepository.TIDY_ADULT })
                // Movies are read first; the tiles wait for series too, so none are added while you look.
                if (VodKind.entries.all { it in found }) _tiles.update { it + (row.id to genreTiles(found)) }
            }
            is TidyHomeRow.Director -> Unit
        }
    }

    /** What's trending and popular in the genre first, then its newest titles. */
    private suspend fun genreCards(scope: OnDemandTidyScope, key: String, page: OnDemandTidyPage): List<OnDemandTidyCard> {
        val mask = OnDemandTidyGenres.byKey(key)?.mask ?: return emptyList()
        if (key in scope.user.vodTidyHidden) return emptyList()
        val ranked = (page.rows[OnDemandTidyList.TRENDING].orEmpty() + page.rows[OnDemandTidyList.POPULAR].orEmpty())
            .filter { (it.pick?.genres ?: 0) and mask != 0 }
        val newest = OnDemandTidy.source.genreItems(scope, key, 0, 60).items
        return (ranked + newest).distinctBy { it.item.tmdbId?.takeIf(String::isNotBlank) ?: it.item.uid }
    }

    private fun put(scope: OnDemandTidyScope, row: HomeLiveRow, cards: List<OnDemandTidyCard>) {
        val off = scope.user.vodHiddenHome
        _cards.update { it + (row.id to cards.filterNot { c -> c.item.uid in off }.take(HomeLiveRowsData.VOD_TITLES)) }
    }

    private fun tile(d: OnDemandTidyDirector) = HomeTidyTile("dir${d.id}", VodKind.MOVIE, name = d.name, photo = d.photo, count = d.items.size)

    internal fun genreTiles(found: Map<VodKind, List<String>>): List<HomeTidyTile> {
        val movies = found[VodKind.MOVIE].orEmpty()
        val all = (movies + found[VodKind.SERIES].orEmpty()).distinct()
        // "Other" stays last, as on the page.
        return (all.filter { it != OTHER } + all.filter { it == OTHER })
            .map { HomeTidyTile("genre:$it", if (it in movies) VodKind.MOVIE else VodKind.SERIES, genre = it) }
    }

    private fun uses(what: TidyHomeRow, kind: VodKind): Boolean = when (what) {
        is TidyHomeRow.Listed -> what.kind == kind
        is TidyHomeRow.Genre -> what.kind == kind
        is TidyHomeRow.Director, TidyHomeRow.Directors -> kind == VodKind.MOVIE
        TidyHomeRow.Genres -> true
    }

    /** The parts of the page these rows don't show, so they aren't fetched for them. */
    internal fun notNeeded(rows: List<TidyHomeRow>): Set<String> {
        val needed = HashSet<String>()
        rows.forEach { what ->
            when (what) {
                is TidyHomeRow.Listed -> needed += OnDemandTidyParts.of(what.list)
                is TidyHomeRow.Genre -> { needed += OnDemandTidyParts.of(OnDemandTidyList.TRENDING); needed += OnDemandTidyParts.of(OnDemandTidyList.POPULAR) }
                TidyHomeRow.Genres -> needed += OnDemandTidyParts.GENRES
                TidyHomeRow.Directors -> needed += OnDemandTidyParts.DIRECTORS
                is TidyHomeRow.Director -> Unit
            }
        }
        return (OnDemandTidyList.entries.map { OnDemandTidyParts.of(it) } + OnDemandTidyParts.GENRES + OnDemandTidyParts.DIRECTORS).filterTo(HashSet()) { it !in needed }
    }

    private const val OTHER = "__other"
}
