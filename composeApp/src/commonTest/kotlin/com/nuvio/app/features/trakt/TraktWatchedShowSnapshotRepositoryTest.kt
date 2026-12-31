package com.nuvio.app.features.trakt

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The sync engine now owns the authoritative watched-show snapshot and activity watermark. */
class TraktWatchedShowSnapshotRepositoryTest {
    @Test
    fun `unchanged activities reuse the authoritative watched show snapshot`() = runTest {
        val remote = CountingRemote()
        var now = 1000L
        val engine = TraktSyncEngine(remote) { now }
        val initial = engine.synchronize(TraktSyncSnapshot())
        now += 100
        val second = engine.synchronize(initial)

        assertEquals(1, remote.showRequests)
        assertEquals(initial.watchedShows, second.watchedShows)
        assertEquals(now, second.lastCheckedAtEpochMs)
        assertEquals(initial.lastSyncedAtEpochMs, second.lastSyncedAtEpochMs)
    }

    @Test
    fun `changed watched activity fetches new snapshot and failure preserves caller snapshot`() = runTest {
        val remote = CountingRemote()
        val engine = TraktSyncEngine(remote) { 1000L }
        val initial = engine.synchronize(TraktSyncSnapshot())
        remote.activities = TraktSyncActivities(all = "2", episodesWatchedAt = "2")
        remote.shows = listOf(show(2))
        val second = engine.synchronize(initial)
        assertEquals(2, remote.showRequests)
        assertEquals(listOf(show(2)), second.watchedShows)
        remote.activities = TraktSyncActivities(all = "3", episodesWatchedAt = "3")
        remote.failShows = true
        assertFailsWith<IllegalStateException> { engine.synchronize(second) }
        assertEquals(listOf(show(2)), second.watchedShows)
        assertTrue(second.isInitialized)
    }

    private class CountingRemote : TraktSyncRemote {
        var activities = TraktSyncActivities(all = "1", episodesWatchedAt = "1")
        var shows = listOf(show(1))
        var showRequests = 0
        var failShows = false
        override suspend fun fetchActivities() = activities
        override suspend fun fetchWatchedMovies() = emptyList<TraktSyncMovie>()
        override suspend fun fetchWatchedShows(): List<TraktSyncShow> {
            showRequests++
            check(!failShows) { "Network failure" }
            return shows
        }
        override suspend fun fetchPlayback() = emptyList<TraktSyncPlayback>()
        override suspend fun fetchDroppedShows() = emptyList<TraktSyncMedia>()
        override suspend fun fetchRatings() = emptyList<TraktSyncRating>()
    }

    private companion object {
        fun show(id: Int) = TraktSyncShow(TraktSyncMedia(TraktSyncIds(imdb = "tt$id")),
            episodes = listOf(TraktSyncEpisode(1, 1, 1, 1000)))
    }
}
