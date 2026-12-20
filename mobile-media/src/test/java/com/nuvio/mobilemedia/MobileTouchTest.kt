/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.mobilemedia

import com.nuvio.mobilemedia.music.RepeatMode
import com.nuvio.mobilemedia.youtube.PreviewCandidate
import com.nuvio.mobilemedia.youtube.autoplayRemaining
import com.nuvio.mobilemedia.youtube.previewKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MobileTouchTest {
    @Test fun manualVideoSkipWrapsOnlyForRepeatAll() {
        assertNull(videoQueueTarget(0, 0, 1, RepeatMode.ALL))
        assertNull(videoQueueTarget(2, 3, 1, RepeatMode.OFF))
        assertNull(videoQueueTarget(0, 3, -1, RepeatMode.ONE))
        assertEquals(1, videoQueueTarget(0, 3, 1, RepeatMode.ONE))
        assertEquals(0, videoQueueTarget(2, 3, 1, RepeatMode.ALL))
        assertEquals(2, videoQueueTarget(0, 3, -1, RepeatMode.ALL))
    }

    @Test fun previewUsesOnlyTheFirstMostlyVisibleCard() {
        val partial = PreviewCandidate("partial", .59f, -50f)
        assertNull(previewKey(listOf(partial)))
        assertEquals("first", previewKey(listOf(
            partial, PreviewCandidate("second", .9f, 200f), PreviewCandidate("first", .6f, 100f)
        )))
    }

    @Test fun autoplayWaitsForKnownDurationAndTheFinal45Seconds() {
        assertEquals(0L, autoplayRemaining(Long.MIN_VALUE + 1, 20_000))
        assertEquals(0L, autoplayRemaining(120_000, 74_999))
        assertEquals(45_000L, autoplayRemaining(120_000, 75_000))
        assertEquals(12_000L, autoplayRemaining(120_000, 108_000))
        assertEquals(0L, autoplayRemaining(120_000, 120_000))
    }
}
