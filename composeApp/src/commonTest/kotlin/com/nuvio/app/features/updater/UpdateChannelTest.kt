package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UpdateChannelTest {
    @Test
    fun betaRequiresAnExplicitChoiceOnThisDevice() {
        listOf(null, "stable", "unknown", "beta", "BETA").forEach {
            assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve(it, betaConfirmed = false))
        }
        assertEquals(UpdateChannel.BETA, UpdateChannel.resolve("beta", betaConfirmed = true))
        assertEquals(UpdateChannel.STABLE, UpdateChannel.resolve("stable", betaConfirmed = true))
    }

    @Test
    fun savedChannelsAreCaseInsensitive() {
        assertEquals(UpdateChannel.STABLE, UpdateChannel.fromStoredValue("stable"))
        assertEquals(UpdateChannel.BETA, UpdateChannel.fromStoredValue("BETA"))
        assertNull(UpdateChannel.fromStoredValue(null))
        assertNull(UpdateChannel.fromStoredValue("nightly"))
    }
}
