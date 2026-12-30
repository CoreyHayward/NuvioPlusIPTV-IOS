package com.nuvio.app.features.livetv.ondemand

import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.liveTvJson
import com.nuvio.app.features.livetv.data.optInt
import com.nuvio.app.features.livetv.data.optJSONArray
import com.nuvio.app.features.livetv.data.optString
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.model.LiveUserState
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.buildTmdbUrl
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject

internal enum class OnDemandTidyList(val id: String, val path: String) {
    TRENDING("trend", ""), POPULAR("popular", "popular"), TOP_RATED("top", "top_rated")
}

/** TV-compatible portable preference values, rather than provider category ids. */
internal object OnDemandTidyParts {
    const val GENRES = "part:genres"
    const val DIRECTORS = "part:directors"
    fun of(list: OnDemandTidyList) = "part:${list.id}"
}

@Serializable
internal data class OnDemandTidyPick(
    val tmdbId: String?, val title: String, val year: Int? = null,
    val poster: String? = null, val genres: Int = 0,
    /** TMDB's vote count: how well known the title is (0 in older saved copies). */
    val votes: Int = 0,
)

/** An immutable admission snapshot. Never persisted: it includes current provider configuration. */
internal data class OnDemandTidyScope(
    val profile: Int, val version: Int, val kind: VodKind, val playlist: String?,
    val providers: List<PlaylistSource>, val excluded: Set<String>, val categories: List<VodCategory>,
    val settings: LiveTvSettings, val user: LiveUserState, val unlocked: Set<String>,
    /** For a row on Home, which works with Tidy View switched off. */
    val home: Boolean = false,
)

internal data class OnDemandTidyCard(val item: VodItem, val pick: OnDemandTidyPick? = null)
/** Cursor counts SQL rows before policy filtering; rejected rows cannot truncate later pages. */
internal data class OnDemandTidySlice(val items: List<OnDemandTidyCard> = emptyList(), val nextOffset: Int = 0, val exhausted: Boolean = true)
/** [items] are the director's films you have (not all they made); [fame] ranks them by how well known those films are. */
internal data class OnDemandTidyDirector(val id: Int, val name: String, val photo: String?, val items: List<OnDemandTidyCard>, val fame: Long = 0L)
internal data class OnDemandTidyPage(
    val rows: Map<OnDemandTidyList, List<OnDemandTidyCard>> = emptyMap(),
    val genres: List<String> = emptyList(), val directors: List<OnDemandTidyDirector> = emptyList(),
    val saved: Boolean = false, val loading: Boolean = false,
) {
    val hasCurated: Boolean get() = rows.values.any { it.isNotEmpty() } || genres.isNotEmpty() || directors.isNotEmpty()
}

internal interface OnDemandTidyCatalog {
    fun isCurrent(scope: OnDemandTidyScope): Boolean
    /** Changes when what the playlists have, or which groups are shown, changes (also after a restart). */
    fun stamp(scope: OnDemandTidyScope): String
    /** Titles of a saved page, by uid; hidden, locked, adult and removed ones are left out. */
    suspend fun byUid(scope: OnDemandTidyScope, uids: Collection<String>): Map<String, VodItem>
    suspend fun inOrder(scope: OnDemandTidyScope, picks: List<OnDemandTidyPick>, limit: Int): List<OnDemandTidyCard>
    suspend fun genres(scope: OnDemandTidyScope): List<String>
    suspend fun genreItems(scope: OnDemandTidyScope, key: String, offset: Int, limit: Int): OnDemandTidySlice
    suspend fun sample(scope: OnDemandTidyScope, limit: Int): List<VodItem>
}

@Serializable
private data class TidySavedList(val at: Long, val picks: List<OnDemandTidyPick>)
@Serializable
private data class TidyPerson(val id: Int, val name: String, val photo: String? = null)
@Serializable
private data class TidyCredits(val at: Long, val directors: List<TidyPerson>)
@Serializable
private data class TidyFilmography(val at: Long, val films: List<OnDemandTidyPick>)
@Serializable
private data class TidySaved(
    val language: String = "", val lists: Map<String, TidySavedList> = emptyMap(),
    val credits: Map<String, TidyCredits> = emptyMap(), val films: Map<String, TidyFilmography> = emptyMap(),
)

/**
 * Foreground, cancellable Tidy session. The TMDB cache holds metadata only; provider rows, profile
 * ids, locators and credentials are never written into it. The finished page ([TidySavedPages], which
 * of your titles go where) is kept apart, by title id. There is no owned background scope.
 */
internal class OnDemandTidySource(
    private val catalog: OnDemandTidyCatalog,
    private val request: suspend (String, Map<String, String>) -> String,
    private val readCache: () -> String?,
    private val writeCache: (String) -> Unit,
    private val now: () -> Long = LiveTvClock::nowMs,
    private val language: () -> String = { "en" },
    /** The finished pages' own file; null = pages are worked out each time. */
    private val pageFile: TidyPageFile? = null,
    /** Changes when titles are sorted into genres, or adult titles are marked, again. */
    private val revision: () -> Long = { 0L },
) {
    private val mutex = Mutex()
    private val loadMutex = Mutex()
    private val gate = Semaphore(3)
    private var loaded = false
    @kotlin.concurrent.Volatile private var saved = TidySaved()
    @kotlin.concurrent.Volatile private var pages = TidySavedPages()
    /** The catalog as it was when a saved part was last known to be right, in this run of the app. */
    @kotlin.concurrent.Volatile private var confirmed = emptyMap<String, String>()
    private val attempted = HashMap<String, Long>()
    private val inFlight = HashSet<String>()

    /** One opening of the page: what's already worked out isn't looked up again for the next update. */
    private inner class Session(val scope: OnDemandTidyScope) {
        val slot = "${scope.profile}|${scope.kind.key}|${scope.playlist.orEmpty()}"
        val content = if (pageFile == null) "" else catalog.stamp(scope) + "|" + language()
        val live = "${scope.version}:${revision()}"
        val rows = HashMap<String, Pair<String, List<OnDemandTidyCard>>>()
        var genres: Pair<String, List<String>>? = null
        var directors: Pair<String, List<OnDemandTidyDirector>>? = null
        /** Titles were matched, which can add genres. */
        var matched = false
        var changed = false
        val saved: TidySavedPage? get() = if (pageFile == null) null else pages.pages[slot]

        fun fresh(part: String, savedStamp: String, stamp: String): Boolean =
            savedStamp == stamp && (confirmed["$slot|$part"] ?: live.also { confirmed = confirmed + ("$slot|$part" to it) }) == live

        fun keep(part: String, change: (TidySavedPage) -> TidySavedPage) {
            if (pageFile == null || !catalog.isCurrent(scope)) return
            pages = pages.with(slot, change(pages.pages[slot] ?: TidySavedPage()))
            confirmed = confirmed + ("$slot|$part" to live)
            changed = true
        }
    }

    /** The saved page first, then at most one update when something changed; refresh only while a caller is collecting this flow. */
    fun pages(scope: OnDemandTidyScope, hidden: Set<String>): Flow<OnDemandTidyPage> = flow {
        loadMutex.withLock { load() }
        if (!catalog.isCurrent(scope)) return@flow
        val session = Session(scope)
        var shown = project(session, hidden, quick = true, loading = true)
        emit(shown)
        mutex.withLock {
            try {
                if (!catalog.isCurrent(scope)) return@withLock
                if (scope.providers.isEmpty()) {
                    emit(project(session, hidden, quick = false, loading = false))
                    return@withLock
                }
                val kindPath = if (scope.kind == VodKind.MOVIE) "movie" else "tv"
                for (which in OnDemandTidyList.entries) {
                    if (OnDemandTidyParts.of(which) in hidden || !catalog.isCurrent(scope)) continue
                    val key = listKey(scope.kind, which)
                    val ttl = if (which == OnDemandTidyList.TOP_RATED) DAY else 4 * HOUR
                    if (!due(key, saved.lists[key]?.at, ttl)) continue
                    val picks = withTimeoutOrNull(18_000) {
                        coroutineScope {
                            (1..LIST_PAGES).map { page -> async {
                                val endpoint = if (which == OnDemandTidyList.TRENDING) "trending/$kindPath/week" else "$kindPath/${which.path}"
                                fetch(endpoint, mapOf("page" to "$page"))?.optJSONArray("results")
                                    ?.mapNotNull { it as? JsonObject }?.mapNotNull(::pick).orEmpty()
                            } }.awaitAll().flatten().distinctBy { it.tmdbId }.take(LIST_LIMIT)
                        }
                    }.orEmpty()
                    currentCoroutineContext().ensureActive()
                    if (!catalog.isCurrent(scope)) return@withLock
                    if (picks.isNotEmpty()) {
                        saved = saved.copy(lists = saved.lists + (key to TidySavedList(now(), picks)))
                        save()
                        // A row that's already on screen waits for the finished page; an empty one fills now.
                        val next = project(session, hidden, quick = true, loading = true)
                        if (next != shown) { shown = next; emit(next) }
                    }
                    inFlight -= key
                }
                var checked = 0L
                if (scope.kind == VodKind.MOVIE && OnDemandTidyParts.DIRECTORS !in hidden && catalog.isCurrent(scope)) {
                    val kept = session.saved?.directors
                    val recent = kept != null && now() - kept.checked in 0 until 4 * HOUR && session.fresh(DIRECTOR_PART, kept.stamp, directorStamp(session))
                    checked = if (recent) kept!!.checked else if (refreshDirectors(scope)) now() else 0L
                }
                currentCoroutineContext().ensureActive()
                if (catalog.isCurrent(scope)) emit(project(session, hidden, quick = false, loading = false, checked = checked))
                savePages(session)
            } finally {
                // A cancelled or invalidated owner did not finish these attempts. Completed
                // failures retain backoff; interrupted batches can retry on return.
                inFlight.forEach { attempted.remove(it) }
                inFlight.clear()
            }
        }
    }.flowOn(Dispatchers.Default)

    /** One director's films you have, also when they aren't among the page's directors (a row on Home). */
    suspend fun director(scope: OnDemandTidyScope, id: Int, name: String = ""): OnDemandTidyDirector? = withContext(Dispatchers.Default) {
        loadMutex.withLock { load() }
        if (id <= 0 || scope.kind != VodKind.MOVIE || !catalog.isCurrent(scope)) return@withContext null
        mutex.withLock {
            try {
                val key = "films:$id"
                if (due(key, saved.films["$id"]?.at, 30 * DAY)) {
                    val films = fetchFilms(id)
                    currentCoroutineContext().ensureActive()
                    if (!catalog.isCurrent(scope)) return@withLock null
                    if (films != null) { saved = saved.copy(films = saved.films - "$id" + ("$id" to films)); save() }
                    inFlight -= key
                }
                val session = Session(scope)
                val films = saved.films["$id"]
                val cards = row(session, "dir$id", "${films?.at ?: 0L}", films?.films.orEmpty(), 300, quick = false)
                savePages(session)
                val person = saved.credits.values.firstNotNullOfOrNull { c -> c.directors.firstOrNull { it.id == id } }
                OnDemandTidyDirector(id, person?.name ?: name, person?.photo, cards).takeIf { cards.isNotEmpty() && catalog.isCurrent(scope) }
            } finally {
                inFlight.forEach { attempted.remove(it) }
                inFlight.clear()
            }
        }
    }

    suspend fun genreItems(scope: OnDemandTidyScope, key: String, offset: Int, limit: Int = 60): OnDemandTidySlice =
        if (!catalog.isCurrent(scope)) OnDemandTidySlice() else catalog.genreItems(scope, key, offset.coerceAtLeast(0), limit.coerceIn(1, 60))
            .takeIf { catalog.isCurrent(scope) } ?: OnDemandTidySlice()

    /** [quick]: what was saved or is already on screen will do, even if it's no longer up to date. */
    private suspend fun project(session: Session, hidden: Set<String>, quick: Boolean, loading: Boolean, checked: Long = 0L): OnDemandTidyPage {
        val scope = session.scope
        if (!catalog.isCurrent(scope)) return OnDemandTidyPage()
        val rows = LinkedHashMap<OnDemandTidyList, List<OnDemandTidyCard>>()
        for (which in OnDemandTidyList.entries) if (OnDemandTidyParts.of(which) !in hidden) {
            val list = saved.lists[listKey(scope.kind, which)]
            rows[which] = row(session, which.id, "${list?.at ?: 0L}", list?.picks.orEmpty(), ROW_LIMIT, quick)
        }
        val directors = if (scope.kind != VodKind.MOVIE || OnDemandTidyParts.DIRECTORS in hidden) emptyList()
            else directors(session, quick, checked).filter { "dir${it.id}" !in hidden }
        // After the rows: titles matched there can add a genre.
        val genres = if (OnDemandTidyParts.GENRES in hidden) emptyList() else genres(session, quick).filter { it !in hidden }
        if (!catalog.isCurrent(scope)) return OnDemandTidyPage()
        val stale = OnDemandTidyList.entries.filter { OnDemandTidyParts.of(it) !in hidden }.any {
            val at = saved.lists[listKey(scope.kind, it)]?.at ?: return@any false
            now() - at > if (it == OnDemandTidyList.TOP_RATED) DAY else 4 * HOUR
        }
        return OnDemandTidyPage(rows, genres, directors, stale, loading)
    }

    /** Your titles among [picks]: from the saved page when nothing changed, otherwise looked up and saved. */
    private suspend fun row(session: Session, part: String, at: String, picks: List<OnDemandTidyPick>, limit: Int, quick: Boolean): List<OnDemandTidyCard> {
        val stamp = "${session.content}|$at"
        session.rows[part]?.let { (known, cards) -> if (known == stamp || (quick && cards.isNotEmpty())) return cards }
        val kept = session.saved?.rows?.get(part)
        if (kept != null && part !in session.rows) {
            // Without the list itself (not loaded yet, or offline) the saved row is all there is.
            val fresh = picks.isEmpty() || session.fresh(part, kept.stamp, stamp)
            if (fresh || quick) {
                val cards = restore(session.scope, kept.cards, picks)
                if (fresh || cards.isNotEmpty()) { session.rows[part] = (if (fresh) stamp else "") to cards; return cards }
            }
        }
        val cards = if (picks.isEmpty()) emptyList() else catalog.inOrder(session.scope, picks, limit).also { session.matched = true }
        session.rows[part] = stamp to cards
        if (picks.isNotEmpty()) session.keep(part) { it.copy(rows = it.rows - part + (part to TidySavedRow(stamp, cards.map(::savedCard)))) }
        return cards
    }

    private suspend fun genres(session: Session, quick: Boolean): List<String> {
        val stamp = session.content
        session.genres?.let { (known, keys) -> if (quick || (known == stamp && !session.matched)) return keys }
        val kept = session.saved?.genres
        if (kept != null && (quick || (!session.matched && session.fresh(GENRE_PART, kept.stamp, stamp))))
            return kept.keys.also { session.genres = (if (session.fresh(GENRE_PART, kept.stamp, stamp)) stamp else "") to it }
        val keys = catalog.genres(session.scope)
        session.matched = false
        session.genres = stamp to keys
        session.keep(GENRE_PART) { it.copy(genres = TidySavedGenres(stamp, keys)) }
        return keys
    }

    private fun savedCard(card: OnDemandTidyCard) = TidySavedCard(card.item.uid, card.pick?.tmdbId, card.item.copies)

    /** Saved titles as they are in the catalog now; ones since hidden, locked or removed drop out. */
    private suspend fun restore(scope: OnDemandTidyScope, cards: List<TidySavedCard>, picks: List<OnDemandTidyPick>): List<OnDemandTidyCard> {
        if (cards.isEmpty()) return emptyList()
        val items = catalog.byUid(scope, cards.map { it.uid })
        val byId = picks.associateBy { it.tmdbId }
        return cards.mapNotNull { c -> items[c.uid]?.let { OnDemandTidyCard(it.copy(copies = c.copies), byId[c.tmdb]) } }
    }

    /** Looks for new directors among your newest movies, some at a time; true = nothing left to look up for now. */
    private suspend fun refreshDirectors(scope: OnDemandTidyScope): Boolean {
        val sample = catalog.sample(scope, SAMPLE).mapNotNull { it.tmdbId?.toIntOrNull()?.takeIf { id -> id > 0 } }.distinct()
        val new = sample.asSequence().filter { due("credits:$it", saved.credits["$it"]?.at, 30 * DAY) }.take(CREDITS_AT_ONCE).toList()
        var failed = false
        val credits = coroutineScope {
            new.map { id -> async {
                val response = fetch("movie/$id/credits") ?: return@async null
                val crew = response.optJSONArray("crew").orEmpty().mapNotNull { it as? JsonObject }
                id to crew.filter { it.optString("job") == "Director" }.mapNotNull { person ->
                    val personId = person.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
                    val name = person.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    TidyPerson(personId, name, image(person.optString("profile_path")))
                }.distinctBy { it.id }.take(4)
            } }.awaitAll().filterNotNull()
        }
        if (credits.size < new.size) failed = true
        credits.forEach { (id, people) -> saved = saved.copy(credits = saved.credits + ("$id" to TidyCredits(now(), people))) }
        new.forEach { inFlight -= "credits:$it" }
        if (!catalog.isCurrent(scope)) return false
        val candidates = sample.flatMap { saved.credits["$it"]?.directors.orEmpty() }.groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<TidyPerson, Int>> { it.value }.thenBy { it.key.id }).take(PEOPLE).map { it.key }
        val due = candidates.asSequence().filter { due("films:${it.id}", saved.films["${it.id}"]?.at, 30 * DAY) }.take(FILMS_AT_ONCE).toList()
        val found = coroutineScope {
            due.map { person -> async {
                fetchFilms(person.id)?.let { person.id to it }
            } }.awaitAll().filterNotNull()
        }
        if (found.size < due.size) failed = true
        found.forEach { (id, films) -> saved = saved.copy(films = saved.films - "$id" + ("$id" to films)) }
        due.forEach { inFlight -= "films:${it.id}" }
        currentCoroutineContext().ensureActive()
        if (!catalog.isCurrent(scope)) return false
        if (new.isNotEmpty() || due.isNotEmpty()) save()
        return !failed && new.size < CREDITS_AT_ONCE && due.size < FILMS_AT_ONCE
    }

    private suspend fun fetchFilms(id: Int): TidyFilmography? {
        val response = fetch("person/$id/movie_credits") ?: return null
        val films = response.optJSONArray("crew").orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.optString("job") == "Director" }.sortedByDescending { it.optString("release_date") }
            .mapNotNull(::pick).distinctBy { it.tmdbId }.take(300)
        return TidyFilmography(now(), films)
    }

    private fun directorStamp(session: Session): String {
        var known = 17L
        saved.credits.forEach { (id, c) -> known = known * 31 + id.hashCode() + c.at }
        saved.films.forEach { (id, f) -> known = known * 31 + id.hashCode() + f.at }
        return "${session.content}|$known"
    }

    private suspend fun directors(session: Session, quick: Boolean, checked: Long): List<OnDemandTidyDirector> {
        val scope = session.scope
        val stamp = directorStamp(session)
        session.directors?.let { (known, people) ->
            if (known == stamp || (quick && people.isNotEmpty())) {
                val kept = session.saved?.directors
                if (kept != null && known == stamp && checked > kept.checked) session.keep(DIRECTOR_PART) { it.copy(directors = kept.copy(checked = checked)) }
                return people
            }
        }
        val kept = session.saved?.directors
        if (kept != null && session.directors == null) {
            val fresh = session.fresh(DIRECTOR_PART, kept.stamp, stamp)
            if (fresh || quick) {
                val items = catalog.byUid(scope, kept.people.flatMap { p -> p.cards.map { it.uid } }.distinct())
                val people = kept.people.mapNotNull { p ->
                    val picks = saved.films["${p.id}"]?.films.orEmpty().associateBy { it.tmdbId }
                    val owned = p.cards.mapNotNull { c -> items[c.uid]?.let { OnDemandTidyCard(it.copy(copies = c.copies), picks[c.tmdb]) } }
                    if (owned.size < 2) null else OnDemandTidyDirector(p.id, p.name, p.photo, owned, p.fame)
                }
                if (fresh || people.isNotEmpty()) {
                    session.directors = (if (fresh) stamp else "") to people
                    if (fresh && checked > kept.checked) session.keep(DIRECTOR_PART) { it.copy(directors = kept.copy(checked = checked)) }
                    return people
                }
            }
        }
        // Rebuild against the current provider sample, not the last profile's favorite directors.
        val sample = catalog.sample(scope, SAMPLE).mapNotNull { it.tmdbId }
        val people = sample.flatMap { saved.credits[it]?.directors.orEmpty() }.distinctBy { it.id }
            .filter { !saved.films["${it.id}"]?.films.isNullOrEmpty() }.take(PEOPLE)
        // Every film of theirs you have, so the folder and its count are complete; all looked up in one go.
        val owned = ownedFilms(scope, people.flatMap { saved.films["${it.id}"]?.films.orEmpty() })
        if (owned.isNotEmpty()) session.matched = true
        if (!catalog.isCurrent(scope)) return emptyList()
        val found = people.mapNotNull { person ->
            val films = saved.films["${person.id}"]?.films.orEmpty()
            val cards = films.mapNotNull { owned[it.tmdbId] }.distinctBy { it.item.uid }
            if (cards.size < 2) return@mapNotNull null
            val votes = films.associate { it.tmdbId to it.votes }
            val fame = cards.mapNotNull { it.item.tmdbId }.distinct().sumOf { (votes[it] ?: 0).toLong() }
            OnDemandTidyDirector(person.id, person.name, person.photo, cards, fame)
        }
        // The best known first (TMDB vote counts of the films you have), not the ones with the most films.
        val sorted = found.sortedWith(compareByDescending<OnDemandTidyDirector> { it.fame }
            .thenByDescending { it.items.size }.thenBy { it.name }).take(SHOWN_DIRECTORS)
        session.directors = stamp to sorted
        if (people.isNotEmpty()) session.keep(DIRECTOR_PART) { page ->
            page.copy(directors = TidySavedDirectors(stamp, checked, sorted.map { TidySavedDirector(it.id, it.name, it.photo, it.fame, it.items.map(::savedCard)) }))
        }
        return sorted
    }

    /** Which of these films you have, by TMDB id. Films with the same name go in separate lookups, so one never hides the other. */
    private suspend fun ownedFilms(scope: OnDemandTidyScope, films: List<OnDemandTidyPick>): Map<String?, OnDemandTidyCard> {
        val turns = HashMap<String, Int>()
        val lookups = ArrayList<ArrayList<OnDemandTidyPick>>()
        for (film in films.distinctBy { it.tmdbId }) {
            val name = VodTitles.normalize(film.title)
            val turn = turns[name] ?: 0
            turns[name] = turn + 1
            if (lookups.size <= turn) lookups += ArrayList<OnDemandTidyPick>()
            lookups[turn] += film
        }
        val out = HashMap<String?, OnDemandTidyCard>()
        for (part in lookups.flatMap { it.chunked(300) }) {
            currentCoroutineContext().ensureActive()
            catalog.inOrder(scope, part, part.size).forEach { card -> card.pick?.let { pick -> if (pick.tmdbId !in out) out[pick.tmdbId] = card } }
        }
        return out
    }

    private suspend fun fetch(path: String, params: Map<String, String> = emptyMap()): JsonObject? = gate.withPermit {
        try {
            withTimeoutOrNull(8_000) {
                liveTvJson.parseToJsonElement(request(path, params + ("language" to language().encodeURLParameter()))) as? JsonObject
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }

    private fun pick(value: JsonObject): OnDemandTidyPick? {
        // TMDB's adult bit is independent of the provider's parental category names.
        if (value["adult"]?.toString() == "true") return null
        val id = value.optInt("id").takeIf { it > 0 } ?: return null
        val title = value.optString("title").ifBlank { value.optString("name") }.takeIf { it.isNotBlank() } ?: return null
        val year = value.optString("release_date").ifBlank { value.optString("first_air_date") }.take(4).toIntOrNull()
        val genres = value.optJSONArray("genre_ids").orEmpty().mapNotNull { it.toString().toIntOrNull() }
        return OnDemandTidyPick("$id", title.take(500), year, image(value.optString("poster_path")), OnDemandTidyGenres.fromTmdb(genres),
            votes = value.optInt("vote_count").coerceAtLeast(0))
    }

    private fun due(key: String, at: Long?, ttl: Long): Boolean {
        val time = now()
        if (at != null && at <= time && time - at < ttl) return false
        val attemptedAt = attempted[key]
        if (attemptedAt != null && attemptedAt <= time && time - attemptedAt < HOUR) return false
        if (attempted.size >= 600) attempted.clear()
        attempted[key] = time
        inFlight += key
        return true
    }

    private fun listKey(kind: VodKind, which: OnDemandTidyList) = "${kind.key}:${which.id}"
    private fun load() {
        if (!loaded) {
            loaded = true
            saved = runCatching { readCache()?.takeIf { it.length <= MAX_CACHE }?.let { liveTvJson.decodeFromString<TidySaved>(it) } }.getOrNull() ?: TidySaved()
            saved = bounded(saved)
            pages = pageFile?.let { file -> runCatching { file.read()?.let { liveTvJson.decodeFromString<TidySavedPages>(it) } }.getOrNull() } ?: TidySavedPages()
        }
        if (saved.language != language()) { saved = TidySaved(language = language()); attempted.clear() }
    }

    private fun bounded(cache: TidySaved) = cache.copy(
        lists = cache.lists.entries.take(6).associate { it.key to it.value.copy(picks = it.value.picks.take(LIST_LIMIT)) },
        credits = cache.credits.entries.takeLastSafe(400).associate { it.key to it.value.copy(directors = it.value.directors.take(4)) },
        films = cache.films.entries.takeLastSafe(60).associate { it.key to it.value.copy(films = it.value.films.take(300)) },
    )
    private fun save() {
        saved = bounded(saved)
        runCatching {
            var text = liveTvJson.encodeToString(saved)
            while (text.length > MAX_CACHE && saved.films.isNotEmpty()) {
                saved = saved.copy(films = saved.films.entries.drop(1).associate { it.key to it.value })
                text = liveTvJson.encodeToString(saved)
            }
            if (text.length <= MAX_CACHE) writeCache(text)
        }
    }
    private fun savePages(session: Session) {
        val file = pageFile ?: return
        if (!session.changed) return
        session.changed = false
        runCatching { liveTvJson.encodeToString(pages).takeIf { it.length <= MAX_CACHE }?.let(file.write) }
    }
    private fun <T> Collection<T>.takeLastSafe(n: Int): List<T> = toList().takeLast(n)
    private fun image(path: String): String? = path.takeIf { it.startsWith('/') && it.length <= 500 }?.let { "https://image.tmdb.org/t/p/w500$it" }

    companion object {
        const val ROW_LIMIT = 60
        const val LIST_PAGES = 5
        const val LIST_LIMIT = 100
        /** The newest movies looked at for directors, and how many lookups one opening makes. */
        private const val SAMPLE = 80
        private const val CREDITS_AT_ONCE = 24
        private const val FILMS_AT_ONCE = 12
        private const val PEOPLE = 40
        private const val SHOWN_DIRECTORS = 24
        private const val GENRE_PART = "genres"
        private const val DIRECTOR_PART = "directors"
        private const val HOUR = 3_600_000L
        private const val DAY = 24 * HOUR
        const val MAX_CACHE = 4_000_000
    }
}

internal object OnDemandTidy {
    val source = OnDemandTidySource(
        catalog = OnDemandRepository.tidyCatalog,
        request = { path, params -> httpGetText(buildTmdbUrl(path, TmdbSettingsRepository.effectiveApiKey(), params)) },
        readCache = {
            if (LiveTvFiles.size(LiveTvDirs.STATE, "on_demand_tidy_v1.json") <= OnDemandTidySource.MAX_CACHE)
                LiveTvFiles.readSmall(LiveTvDirs.STATE, "on_demand_tidy_v1.json") else null
        },
        writeCache = {
            LiveTvFiles.writeSmall(LiveTvDirs.STATE, "on_demand_tidy_v1.json.tmp", it)
            LiveTvFiles.replace(LiveTvDirs.STATE, "on_demand_tidy_v1.json.tmp", "on_demand_tidy_v1.json")
            Unit
        },
        language = { TmdbSettingsRepository.snapshot().language },
        pageFile = TidyPageFile(
            read = {
                if (LiveTvFiles.size(LiveTvDirs.STATE, "on_demand_tidy_page_v1.json") <= OnDemandTidySource.MAX_CACHE)
                    LiveTvFiles.readSmall(LiveTvDirs.STATE, "on_demand_tidy_page_v1.json") else null
            },
            write = {
                LiveTvFiles.writeSmall(LiveTvDirs.STATE, "on_demand_tidy_page_v1.json.tmp", it)
                LiveTvFiles.replace(LiveTvDirs.STATE, "on_demand_tidy_page_v1.json.tmp", "on_demand_tidy_page_v1.json")
            },
        ),
        revision = { OnDemandGenreIndex.updates.value },
    )
}
