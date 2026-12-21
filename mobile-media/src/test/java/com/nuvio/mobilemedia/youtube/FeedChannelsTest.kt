/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.youtube

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class FeedChannelsTest {
    @Test fun sharesImagesOnlyByChannelOrVideoId() = runBlocking {
        var count = 0
        val channels = FeedChannels {
            count++
            yield()
            FeedChannel("a", "Name", "logo")
        }
        val first = async { channels.resolve("1", null) }
        val second = async { channels.resolve("2", "a") }
        assertEquals("logo", first.await()?.image)
        assertEquals("Name", second.await()?.name)
        assertEquals("logo", channels.resolve("1", null)?.image)
        assertEquals(1, count)
        assertNull(channels.resolve("3", "b"))
    }

    @Test fun offlineMissDoesNotPoisonLaterVisits() = runBlocking {
        var online = false
        val channels = FeedChannels {
            if (!online) error("Offline")
            FeedChannel(null, "Channel", "logo")
        }
        assertNull(channels.resolve("1", null))
        online = true
        assertEquals("logo", channels.resolve("1", null)?.image)
    }
}
