package com.nuvio.app.features.livetv.ondemand

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val MAX_PAGES = 6
private const val MAX_ROWS = 24

/**
 * Tidy View's finished page: which of your titles are in each row, the genres and the directors.
 * Opening the page reads it instead of matching every list with the playlists again. Each part
 * carries the state it was made from; when that changes (an import, a hidden group, a newer list)
 * the saved part shows until the new one is ready. Kept in its own file on this device: never
 * synced and never part of Nuvio's collections. Holds title ids only, no addresses or logins.
 */
@Serializable
internal data class TidySavedPages(val pages: Map<String, TidySavedPage> = emptyMap()) {
    /** The last few pages (movies, series, a picked playlist, another profile). */
    fun with(slot: String, page: TidySavedPage): TidySavedPages {
        val kept = page.copy(rows = page.rows.entries.toList().takeLast(MAX_ROWS).associate { it.key to it.value })
        return TidySavedPages(((pages - slot).entries.toList().takeLast(MAX_PAGES - 1).associate { it.key to it.value }) + (slot to kept))
    }
}

@Serializable
internal data class TidySavedPage(
    val rows: Map<String, TidySavedRow> = emptyMap(),
    val genres: TidySavedGenres? = null,
    val directors: TidySavedDirectors? = null,
)

/** One title: its uid, the TMDB title it was matched to and how many copies of it you have. */
@Serializable
internal data class TidySavedCard(
    @SerialName("u") val uid: String,
    @SerialName("t") val tmdb: String? = null,
    @SerialName("c") val copies: Int = 1,
)

@Serializable
internal data class TidySavedRow(val stamp: String, val cards: List<TidySavedCard>)

@Serializable
internal data class TidySavedGenres(val stamp: String, val keys: List<String>)

/** [checked]: when new directors were last looked for, with none left to look up (0 = more to come). */
@Serializable
internal data class TidySavedDirectors(val stamp: String, val checked: Long, val people: List<TidySavedDirector>)

@Serializable
internal data class TidySavedDirector(val id: Int, val name: String, val photo: String? = null, val fame: Long = 0L, val cards: List<TidySavedCard> = emptyList())

/** Where the pages are kept. */
internal class TidyPageFile(val read: () -> String?, val write: (String) -> Unit)
