/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.mobilemedia.youtube

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class FeedChannel(val id: String?, val name: String?, val image: String?)

// Scoped to the account in the feed. Serialize lookups so a fling cannot
// fan out into a burst of metadata requests or duplicate a channel fetch.
internal class FeedChannels(private val fetch: suspend (String) -> FeedChannel?) {
    private val lock = Mutex()
    private val cache = object : LinkedHashMap<String, FeedChannel>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FeedChannel>?) = size > 128
    }

    suspend fun resolve(videoId: String, channelId: String?): FeedChannel? = lock.withLock {
        if (videoId.isBlank()) return null
        val id = channelId?.takeIf { it.isNotBlank() }
        id?.let { cache["channel:$it"] }?.let { return it }
        cache["video:$videoId"]?.let { return it }
        val result = try {
            fetch(videoId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        if (id != null && !result.id.isNullOrBlank() && result.id != id) return null
        if (!result.image.isNullOrBlank()) {
            cache["video:$videoId"] = result
            (result.id?.takeIf { it.isNotBlank() } ?: id)?.let { cache["channel:$it"] = result }
        }
        result
    }
}
