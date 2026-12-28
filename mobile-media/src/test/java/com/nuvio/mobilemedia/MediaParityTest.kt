/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import com.nuvio.mobilemedia.youtube.HttpStreamRecovery
import com.nuvio.mobilemedia.youtube.nextShortAfter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class MediaParityTest {
    @Test fun smallDragsStayAndVerticalSwipesMoveOneShort() {
        assertNull(shortDirection(55f, 56f))
        assertNull(shortDirection(-55f, 56f))
        assertEquals(false, shortDirection(-56f, 56f))
        assertEquals(true, shortDirection(600f, 56f))
    }

    @Test fun aMixedQueueStaysInShortsAndCanWalkForwardAgain() {
        val card = videoCard("first", "First", null).copy(isShorts = true)
        val queue = listOf(card, card.copy(videoId = null), card.copy(videoId = "regular", isShorts = false),
            card.copy(videoId = "live", isLive = true), card.copy(videoId = "second"), card.copy(videoId = "third"))
        val played = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        played += "second"
        assertEquals("third", queue.nextShortAfter("first", played)?.videoId)
        played.remove("second")
        assertEquals("second", queue.nextShortAfter("first", played)?.videoId)
        assertNull(queue.nextShortAfter("third", played))
        assertNull(queue.nextShortAfter("missing", played))
    }

    @Test fun seekPreviewClockHandlesHoursAndUnknownPositions() {
        assertEquals("0:00", seekTime(Long.MIN_VALUE))
        assertEquals("1:02", seekTime(62_999))
        assertEquals("1:02:03", seekTime(3_723_000))
    }

    @Test fun recoversOncePerItemAtTheExactPosition() = runBlocking {
        for (code in listOf(403, 410, 416)) {
            val log = mutableListOf<String>()
            val recovery = HttpStreamRecovery("Music", report = { log += it })
            val result = CompletableDeferred<Pair<String, Long>>()
            fun attempt() = recovery.attemptStatus(this, code, 61_044, true, { "secret" }, { true },
                { stream, ms -> result.complete(stream to ms) }, { fail() })
            assertTrue(attempt())
            assertFalse(attempt())
            assertEquals("secret" to 61_044L, withTimeout(3000) { result.await() })
            assertFalse(attempt())
            assertTrue(log.all { "HTTP $code" in it && "secret" !in it })
        }
    }

    @Test fun loginThrottlingAndIneligibleSourcesAreNeverRetried() = runBlocking {
        val recovery = HttpStreamRecovery("NuTube", report = {})
        fun attempt(code: Int?, ms: Long, eligible: Boolean) = recovery.attemptStatus(
            this, code, ms, eligible, { error("unexpected") }, { true }, { _, _ -> fail() }, { fail() })
        for (code in listOf(null, 400, 401, 404, 429, 500)) assertFalse(attempt(code, 1200, true))
        assertFalse(attempt(416, 0, true))
        assertFalse(attempt(410, 2000, false))
    }

    @Test fun linksRefusedAtTheVeryStartAreReplaced() = runBlocking {
        val recovery = HttpStreamRecovery("NuTube", report = {})
        val result = CompletableDeferred<Pair<String, Long>>()
        assertTrue(recovery.attemptStatus(this, 403, 0, true, { "new" }, { true },
            { stream, ms -> result.complete(stream to ms) }, { fail() }))
        assertEquals("new" to 0L, withTimeout(3000) { result.await() })
    }

    @Test fun aLiveStreamGetsNewLinksForMissingAndUnreadablePiecesToo() = runBlocking {
        val recovery = HttpStreamRecovery("NuTube", tries = 2, live = true, report = {})
        for ((code, unreadable) in listOf(404 to false, null to true)) {
            val result = CompletableDeferred<String>()
            assertTrue(recovery.attemptStatus(this, code, 0, true, { "new" }, { true },
                { stream, _ -> result.complete(stream) }, { fail() }, unreadable))
            assertEquals("new", withTimeout(3000) { result.await() })
        }
        assertFalse(recovery.attemptStatus(this, 403, 0, true, { "new" }, { true }, { _, _ -> fail() }, { fail() }))
    }

    @Test fun staleAndCancelledRequestsCannotRestartPlayback() = runBlocking {
        val stale = HttpStreamRecovery("NuTube", report = {})
        assertTrue(stale.attemptStatus(this, 403, 1500, true, { "fresh" }, { false },
            { _, _ -> fail() }, { fail() }))
        val cancelled = HttpStreamRecovery("Music", report = {})
        assertTrue(cancelled.attemptStatus(this, 403, 1500, true, { "fresh" }, { true },
            { _, _ -> fail() }, { fail() }))
        cancelled.cancel()
    }

    @Test fun failureAndTimeoutEndInRetryWithoutLeakingExceptionText() = runBlocking {
        for (timeout in listOf(0L, 3000L)) {
            val log = mutableListOf<String>()
            val recovery = HttpStreamRecovery("Music video", timeout, report = { log += it })
            val failed = CompletableDeferred<Unit>()
            assertTrue(recovery.attemptStatus<String>(this, 410, 4500, true,
                { error("secret") }, { true }, { _, _ -> fail() }, { failed.complete(Unit) }))
            withTimeout(3000) { failed.await() }
            assertTrue(log.any { "refresh failed" in it })
            assertFalse(log.any { "secret" in it })
        }
    }
}
