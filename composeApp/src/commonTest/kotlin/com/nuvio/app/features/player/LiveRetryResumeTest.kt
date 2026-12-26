package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveRetryResumeTest {
    @Test
    fun aReplayThatDroppedCarriesOnWhereItWas() {
        assertEquals(1_500_000L, liveRetryResumeMs(isReplay = true, playedMs = 1_500_000L, openedAtMs = 0L))
    }

    @Test
    fun aNextLinkThatNeverPlayedKeepsThePlaceItWasOpenedAt() {
        assertEquals(1_500_000L, liveRetryResumeMs(isReplay = true, playedMs = 0L, openedAtMs = 1_500_000L))
    }

    @Test
    fun aLiveChannelHasNoPlaceToGoBackTo() {
        assertEquals(0L, liveRetryResumeMs(isReplay = false, playedMs = 90_000L, openedAtMs = 90_000L))
    }
}
