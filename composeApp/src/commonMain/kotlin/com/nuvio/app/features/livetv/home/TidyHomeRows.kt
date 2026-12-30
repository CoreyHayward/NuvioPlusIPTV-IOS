package com.nuvio.app.features.livetv.home

import com.nuvio.app.features.livetv.ondemand.OnDemandTidyGenres
import com.nuvio.app.features.livetv.ondemand.OnDemandTidyList
import com.nuvio.app.features.livetv.ondemand.VodKind
import com.nuvio.app.features.livetv.ui.tidyGenreLabel
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_rows_tidy_popular_movies
import nuvio.composeapp.generated.resources.home_rows_tidy_popular_series
import nuvio.composeapp.generated.resources.home_rows_tidy_top_rated_movies
import nuvio.composeapp.generated.resources.home_rows_tidy_top_rated_series
import nuvio.composeapp.generated.resources.home_rows_tidy_trending_genre_movies
import nuvio.composeapp.generated.resources.home_rows_tidy_trending_genre_series
import nuvio.composeapp.generated.resources.home_rows_tidy_trending_movies
import nuvio.composeapp.generated.resources.home_rows_tidy_trending_series
import nuvio.composeapp.generated.resources.home_rows_type_vod
import nuvio.composeapp.generated.resources.livetv_vod_tidy_directors
import nuvio.composeapp.generated.resources.livetv_vod_tidy_genres
import org.jetbrains.compose.resources.getString

/**
 * What an On Demand row on Home can show from Tidy View ([HomeLiveRow.source]; the TV app uses the
 * same texts, as rows sync): a Trending, Popular or Top Rated list, one genre, one director, or a
 * row of tiles with every genre or every director. An app that doesn't know them finds no such
 * category and leaves the row off Home.
 */
internal sealed interface TidyHomeRow {
    data class Listed(val list: OnDemandTidyList, val kind: VodKind) : TidyHomeRow
    data class Genre(val key: String, val kind: VodKind) : TidyHomeRow
    data class Director(val id: Int) : TidyHomeRow
    data object Genres : TidyHomeRow
    data object Directors : TidyHomeRow
}

internal object TidyHomeRows {
    private const val PREFIX = "tidy:"
    /** A tile for each genre, or for each director. */
    const val GENRES = "tidy:genres"
    const val DIRECTORS = "tidy:directors"

    fun list(which: OnDemandTidyList, kind: VodKind) = "${PREFIX}list:${which.id}:${kind.key}"
    fun genre(key: String, kind: VodKind) = "${PREFIX}genre:$key:${kind.key}"
    fun director(id: Int) = "${PREFIX}dir:$id"

    fun isTidy(source: String) = source.startsWith(PREFIX)
    fun isTiles(source: String) = source == GENRES || source == DIRECTORS

    /** What a row's source asks for; null for anything else (or something only a newer app knows). */
    fun of(source: String): TidyHomeRow? {
        if (!isTidy(source)) return null
        if (source == GENRES) return TidyHomeRow.Genres
        if (source == DIRECTORS) return TidyHomeRow.Directors
        val parts = source.removePrefix(PREFIX).split(':')
        val name = parts.getOrNull(1).orEmpty()
        val kind = VodKind.entries.firstOrNull { it.key == parts.getOrNull(2) }
        return when (parts[0]) {
            "list" -> OnDemandTidyList.entries.firstOrNull { it.id == name }?.let { TidyHomeRow.Listed(it, kind ?: return null) }
            "genre" -> OnDemandTidyGenres.byKey(name)?.let { TidyHomeRow.Genre(it.key, kind ?: return null) }
            "dir" -> name.toIntOrNull()?.takeIf { it > 0 }?.let { TidyHomeRow.Director(it) }
            else -> null
        }
    }

    /** The Tidy View page a row's See all opens, and whether it starts on movies or series. */
    fun folderOf(source: String): Pair<String, VodKind>? = when (val row = of(source)) {
        is TidyHomeRow.Listed -> "list:${row.list.id}" to row.kind
        is TidyHomeRow.Genre -> "genre:${row.key}" to row.kind
        is TidyHomeRow.Director -> "dir${row.id}" to VodKind.MOVIE
        else -> null
    }

    /** The row's own name, in the app's language; [label] is a director's name, saved with the row. */
    suspend fun title(source: String, label: String): String = when (val row = of(source)) {
        TidyHomeRow.Genres -> getString(Res.string.livetv_vod_tidy_genres)
        TidyHomeRow.Directors -> getString(Res.string.livetv_vod_tidy_directors)
        is TidyHomeRow.Listed -> {
            val series = row.kind == VodKind.SERIES
            getString(when (row.list) {
                OnDemandTidyList.TRENDING -> if (series) Res.string.home_rows_tidy_trending_series else Res.string.home_rows_tidy_trending_movies
                OnDemandTidyList.POPULAR -> if (series) Res.string.home_rows_tidy_popular_series else Res.string.home_rows_tidy_popular_movies
                OnDemandTidyList.TOP_RATED -> if (series) Res.string.home_rows_tidy_top_rated_series else Res.string.home_rows_tidy_top_rated_movies
            })
        }
        is TidyHomeRow.Genre -> getString(
            if (row.kind == VodKind.SERIES) Res.string.home_rows_tidy_trending_genre_series else Res.string.home_rows_tidy_trending_genre_movies,
            getString(tidyGenreLabel(row.key)),
        )
        is TidyHomeRow.Director -> label.ifBlank { getString(Res.string.livetv_vod_tidy_directors) }
        null -> label.ifBlank { getString(Res.string.home_rows_type_vod) }
    }
}
