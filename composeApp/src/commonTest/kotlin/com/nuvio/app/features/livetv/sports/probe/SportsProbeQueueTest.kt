package com.nuvio.app.features.livetv.sports.probe

import com.nuvio.app.features.livetv.model.LiveChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SportsProbeQueueTest {
    private fun channel(key: String) = LiveChannel(
        key, "source", "Source", key, null, null, null, "group", "Sports", 1, "http://localhost/$key.ts",
    )

    @Test
    fun visibleFeedsLeadAndRecentResultsSurviveGameChanges() = runTest {
        var now = 1_000L
        val checked = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsProbeHistory(), { now }, { _, _ -> true }, { false }, { null }) { _, channel ->
            checked.add(channel.key)
            SportsProbeResult(SportsProbeStatus.WORKING, 1920, 1080, frameRate = 59.94f)
        }
        val channels = listOf(channel("one"), channel("two"))
        queue.open(SportsProbePage("game-a", 1), channels)
        queue.prioritize("game-a", listOf("two"))
        runCurrent()
        assertEquals(listOf("two", "one"), checked)

        queue.close("game-a")
        queue.open(SportsProbePage("game-b", 1), channels)
        runCurrent()
        assertEquals(listOf("two", "one"), checked)
        assertEquals(59.94f, queue.results.value.getValue("one").frameRate)

        queue.open(SportsProbePage("game-b", 2), channels)
        runCurrent()
        assertEquals(listOf("two", "one", "one", "two"), checked)
        queue.open(SportsProbePage("game-b", 2), listOf(channels.first().copy(url = "http://localhost/new.ts")))
        runCurrent()
        assertEquals(5, checked.size)

        queue.close("game-b")
        now += SportsProbeHistory.RETENTION_MS
        queue.open(SportsProbePage("game-c", 1), channels)
        runCurrent()
        assertEquals(7, checked.size)
    }

    @Test
    fun foregroundPlaybackWaitsForCleanupAndDoesNotRetryWhileReserved() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val finishClose = CompletableDeferred<Unit>()
        val checked = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsProbeHistory(), { 1L }, { _, _ -> true }, { false }, { null }) { _, channel ->
            checked.add(channel.key)
            if (checked.size == 1) {
                firstStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { finishClose.await() }
                }
            }
            SportsProbeResult(SportsProbeStatus.WORKING, 1280, 720)
        }
        queue.open(SportsProbePage("game", 1), listOf(channel("first"), channel("second")))
        firstStarted.await()
        val handoff = launch { queue.stopAndJoin("game") }
        runCurrent()
        assertFalse(handoff.isCompleted)
        assertEquals(listOf("first"), checked)
        finishClose.complete(Unit)
        handoff.join()
        runCurrent()
        assertEquals(listOf("first"), checked)
        assertEquals(SportsProbeStatus.DEFERRED, queue.results.value.getValue("second").status)

        queue.resume("game")
        runCurrent()
        assertEquals(listOf("first", "first", "second"), checked)
    }

    @Test
    fun previewOnlyPermitsTheOtherFeedAndRevokedChannelsStayOut() = runTest {
        var previewReady = false
        var granted = true
        val checked = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsProbeHistory(), { 1L }, { _, _ -> granted },
            { !previewReady }, { "preview" }) { _, channel ->
            checked.add(channel.key)
            SportsProbeResult(SportsProbeStatus.WORKING, 1920, 1080, frameRate = 50f)
        }
        queue.open(SportsProbePage("game", 1), listOf(channel("preview"), channel("other")))
        runCurrent()
        assertTrue(checked.isEmpty())

        previewReady = true
        queue.refresh()
        runCurrent()
        assertEquals(listOf("other"), checked)
        assertEquals(SportsProbeStatus.DEFERRED, queue.results.value.getValue("preview").status)
        granted = false
        queue.refresh()
        runCurrent()
        assertTrue(queue.results.value.isEmpty())
    }

    @Test
    fun partialPlaybackPreservesRateOnlyForTheSameResolution() {
        val history = SportsProbeHistory()
        val key = SportsProbeHistory.key(1, channel("one"))
        val verified = SportsProbeResult(SportsProbeStatus.WORKING, 1920, 1080, frameRate = 59.94f)
        history.remember(key, verified, 1L)
        assertEquals(59.94f, history.remember(key, verified.copy(frameRate = 0f, playbackVerified = true), 2L).frameRate)
        assertEquals(0f, history.remember(key, verified.copy(width = 1280, height = 720, frameRate = 0f,
            playbackVerified = true), 3L).frameRate)
    }
}
