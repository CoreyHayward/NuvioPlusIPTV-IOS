package com.nuvio.app.features.trakt

import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Exercise the current Trakt sync remote rather than removed legacy pagination helpers. */
class TraktProgressPagingTest {
    @Test
    fun `reads every advertised page in order`() = runTest {
        val requested = mutableListOf<Int>()
        val remote = remote { url ->
            val page = page(url)
            requested += page
            response(url, body = movies(page), headers = mapOf("X-Pagination-Page-Count" to "3"))
        }
        assertEquals(listOf(1, 2, 3), remote.fetchWatchedMovies().map { it.media.ids.trakt })
        assertEquals(setOf(1, 2, 3), requested.toSet())
    }

    @Test
    fun `without pagination header reads until a short page`() = runTest {
        val requested = mutableListOf<Int>()
        val remote = remote { url ->
            val page = page(url)
            requested += page
            response(url, body = if (page == 1) movies(*(1..250).toList().toIntArray()) else movies(251))
        }
        assertEquals((1..251).toList(), remote.fetchWatchedMovies().map { it.media.ids.trakt })
        assertEquals(listOf(1, 2), requested)
    }

    @Test
    fun `a failed later page rejects the whole list`() = runTest {
        val remote = remote { url ->
            if (page(url) == 1) response(url, body = movies(1), headers = mapOf("x-pagination-page-count" to "2"))
            else response(url, status = 503, body = "")
        }
        assertEquals(503, assertFailsWith<TraktWatchedHttpException> { remote.fetchWatchedMovies() }.status)
    }

    @Test
    fun `an undecodable page rejects the whole list`() = runTest {
        val remote = remote { url ->
            if (page(url) == 1) response(url, body = movies(1), headers = mapOf("x-pagination-page-count" to "2"))
            else response(url, body = "not json")
        }
        assertFailsWith<kotlinx.serialization.SerializationException> { remote.fetchWatchedMovies() }
    }

    @Test
    fun `an empty watched response is a valid result`() = runTest {
        val remote = remote { url -> response(url, body = "[]") }
        assertTrue(remote.fetchWatchedMovies().isEmpty())
    }

    @Test
    fun `projection keeps only newest watched episode per show as recent next up seed`() {
        fun show(id: String, episodes: List<TraktSyncEpisode>) =
            TraktSyncShow(TraktSyncMedia(TraktSyncIds(imdb = id), title = id), episodes = episodes)
        val snapshot = TraktSyncSnapshot(watchedShows = listOf(
            show("tt1", listOf(TraktSyncEpisode(1, 3, 1, 3000), TraktSyncEpisode(1, 1, 1, 1000))),
            show("tt2", listOf(TraktSyncEpisode(1, 2, 1, 2000))),
        ))
        val seeds = TraktSnapshotProjection.create(snapshot).nextUp(preferFurthestEpisode = false)
        assertEquals(listOf("tt1" to 3, "tt2" to 2), seeds.map { it.parentMetaId to it.episodeNumber })
    }

    private fun remote(handler: (String) -> RawHttpResponse) = TraktApiSyncRemote(
        pageClient = TraktWatchedPageClient(TraktWatchedHttpEngine { url, _, _ -> handler(url) }, sleep = {}),
        headers = { mapOf("Authorization" to "Bearer test") },
    )

    private fun page(url: String): Int = url.substringAfter("?page=").substringBefore("&").toInt()

    private fun movies(vararg ids: Int): String = ids.joinToString(prefix = "[", postfix = "]") { id ->
        """{"plays":1,"movie":{"title":"Movie $id","ids":{"trakt":$id}}}"""
    }

    private fun response(url: String, status: Int = 200, body: String, headers: Map<String, String> = emptyMap()) =
        RawHttpResponse(status, "", url, body, headers)
}
