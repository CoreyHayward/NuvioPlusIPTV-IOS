package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals

/** Check removal against the current sync snapshot's exact server receipts. */
class TraktProgressRemovalTest {
    @Test
    fun `confirmed playback removal removes only exact playback ids`() {
        val target = playback(1, "tt1", 2, 3)
        val otherEpisode = playback(2, "tt1", 2, 4)
        val otherShow = playback(3, "tt2", 2, 3)
        val snapshot = TraktSyncSnapshot(playback = listOf(target, otherEpisode, otherShow))
        val result = snapshot.applyReceipt(TraktMutationReceipt.PlaybackRemoved(setOf(1L)))
        assertEquals(listOf(otherEpisode, otherShow), result.playback)
        assertEquals(3, snapshot.playback.size)
    }

    @Test
    fun `empty removal receipt never widens removal to the whole show`() {
        val snapshot = TraktSyncSnapshot(playback = listOf(playback(1, "tt1", 2, 3)))
        assertEquals(snapshot, snapshot.applyReceipt(TraktMutationReceipt.PlaybackRemoved(emptySet())))
    }

    @Test
    fun `history removal is scoped to the requested parent and episode`() {
        val first = TraktSyncShow(media("tt1"), episodes = listOf(
            TraktSyncEpisode(2, 3, 1), TraktSyncEpisode(2, 4, 1)))
        val other = TraktSyncShow(media("tt2"), episodes = listOf(TraktSyncEpisode(2, 3, 1)))
        val snapshot = TraktSyncSnapshot(watchedShows = listOf(first, other))
        val result = snapshot.applyReceipt(TraktMutationReceipt.HistoryRemoved(
            shows = listOf(TraktReceiptShow(first.media, listOf(2 to 3)))))
        assertEquals(listOf(first.copy(episodes = listOf(TraktSyncEpisode(2, 4, 1))), other), result.watchedShows)
    }

    private fun media(id: String) = TraktSyncMedia(TraktSyncIds(imdb = id))
    private fun playback(id: Long, show: String, season: Int, episode: Int) =
        TraktSyncPlayback(id, 50f, 1000L, show = media(show), episode = TraktSyncPlaybackEpisode(season, episode))
}
