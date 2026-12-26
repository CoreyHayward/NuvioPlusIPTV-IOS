/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.data

/** Set once before any repository starts. A small heap can be the limit even on a larger tablet. */
internal object GuideDemand {
    var compact: Boolean = false
        private set

    /** The most listings kept in memory for the hours on screen (about 25 MB). */
    const val MAX_WINDOW_LISTINGS = 150_000L

    /** The stored guide has more than that in those hours: it's read a screenful at a time instead. */
    @kotlin.concurrent.Volatile var bigGuide: Boolean = false

    /** Listings are read from the store as they're needed, rather than all kept in memory. */
    val onDemand: Boolean get() = compact || bigGuide

    fun constrained(lowRam: Boolean, physicalBytes: Long, heapBytes: Long): Boolean =
        lowRam || physicalBytes in 1..(3072L shl 20) || heapBytes in 1..(256L shl 20)

    fun configure(lowRam: Boolean, physicalBytes: Long, heapBytes: Long) {
        compact = constrained(lowRam, physicalBytes, heapBytes)
    }
}
