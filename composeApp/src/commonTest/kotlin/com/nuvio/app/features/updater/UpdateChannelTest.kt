package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UpdateChannelTest {
    @Test
    fun betaNeedsExplicitConfirmation() {
        assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve("beta", betaConfirmed = false))
        assertEquals(UpdateChannel.BETA, UpdateChannel.resolve("BETA", betaConfirmed = true))
    }

    @Test
    fun stableAndUnknownChannelsDefaultToStable() {
        listOf(null, "stable", "unknown").forEach { channel ->
            assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve(channel, betaConfirmed = false))
            assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve(channel, betaConfirmed = true))
        }
    }

    @Test
    fun savedChannelsAreCaseInsensitive() {
        assertEquals(UpdateChannel.STABLE, UpdateChannel.fromStoredValue("stable"))
        assertEquals(UpdateChannel.BETA, UpdateChannel.fromStoredValue("BETA"))
        assertNull(UpdateChannel.fromStoredValue(null))
        assertNull(UpdateChannel.fromStoredValue("nightly"))
    }
}
