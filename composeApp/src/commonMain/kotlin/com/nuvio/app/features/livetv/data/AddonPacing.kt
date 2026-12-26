package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.LiveTvClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * How fast add-on servers are asked for lists and guides ([AddonChannels]). A server is asked at
 * a normal speed, and slower only once it says it's being asked too often. A big list can take
 * hundreds of requests (AIOStreams gives 100 channels at a time), so one slow speed for everybody
 * made adding it take half an hour. Same rules as the TV app's AddonPacing.
 */
internal class AddonPacing(private val now: () -> Long = LiveTvClock::nowMs) {
    private class Speed(val requests: Int, val windowMs: Long)
    private class Host {
        /** Background requests to one server queue up here. */
        val gate = Mutex()
        /** When the requests of the last minute were sent. This and the rest are guarded by [lock]. */
        val sent = ArrayDeque<Long>()
        var holdUntil = 0L
        var step = 0
        var slowedAt = 0L
    }

    private val lock = Mutex()
    private val hosts = HashMap<String, Host>()
    private suspend fun host(name: String) = lock.withLock { hosts.getOrPut(name) { Host() } }

    private fun note(h: Host, at: Long) {
        h.sent.addLast(at)
        while (h.sent.isNotEmpty() && at - h.sent.first() >= MINUTE_MS) h.sent.removeFirst()
    }

    /** A request that doesn't wait (tuning a channel): counted, so background ones leave it room. */
    suspend fun sendNow(name: String): Long {
        val h = host(name)
        return lock.withLock { now().also { note(h, it) } }
    }

    /**
     * Waits until a background request may be sent to [name], counts it and returns when it was
     * sent. Add-ons on this device or the home network wait only after saying "too often".
     */
    suspend fun await(name: String): Long {
        val h = host(name)
        h.gate.withLock {
            while (true) {
                var sentAt = 0L
                val wait = lock.withLock {
                    val at = now()
                    if (h.holdUntil > at) return@withLock h.holdUntil - at
                    sentAt = at
                    if (isLocal(name)) return@withLock 0L
                    val speed = speedOf(h, at)
                    val recent = h.sent.filter { at - it < speed.windowMs }
                    if (recent.size < speed.requests) { note(h, at); 0L }
                    else recent[recent.size - speed.requests] + speed.windowMs - at + 50
                }
                if (wait <= 0) return sentAt
                delay(wait)
            }
        }
    }

    /**
     * [name] said "too many requests" to the request sent at [sentAt]: nothing more is sent for a
     * while, and then more slowly. [attempt] counts this request's refusals (from 1); returns the
     * pause in ms. Requests already on their way when it slowed down don't slow it down again.
     */
    suspend fun tooOften(name: String, sentAt: Long, retryAfterSec: Long?, attempt: Int): Long {
        val h = host(name)
        val backoff = BACKOFF_SEC[(attempt - 1).coerceIn(0, BACKOFF_SEC.lastIndex)]
        val wait = maxOf(retryAfterSec ?: 0L, backoff).coerceAtMost(60L) * 1000L
        lock.withLock {
            val at = now()
            h.holdUntil = maxOf(h.holdUntil, at + wait)
            if (h.slowedAt == 0L || sentAt > h.slowedAt) {
                h.step = (h.step + 1).coerceAtMost(SPEEDS.lastIndex)
                h.slowedAt = at
            }
        }
        return wait
    }

    private fun speedOf(h: Host, at: Long): Speed {
        if (h.step > 0 && at - h.slowedAt > FORGET_MS) { h.step = 0; h.slowedAt = 0L }
        return SPEEDS[h.step]
    }

    /** An add-on on this device or the home network (CNCVerse Bridge…): asked as fast as it answers. */
    private fun isLocal(host: String): Boolean =
        host == "localhost" || host == "::1" || host.startsWith("127.") || host.startsWith("10.") ||
            host.startsWith("192.168.") || Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host) || host.endsWith(".local")

    private companion object {
        const val MINUTE_MS = 60_000L
        /** A server that hasn't complained for this long is asked at the normal speed again. */
        const val FORGET_MS = 10 * MINUTE_MS
        /**
         * Normal speed first (AIOStreams allows 30 list requests in 5 seconds unless its host
         * set it lower), then one step slower each time the server says "too often", down to 12
         * a minute.
         */
        val SPEEDS = listOf(Speed(20, 5_000L), Speed(10, 5_000L), Speed(5, 5_000L), Speed(12, MINUTE_MS))
        /** Pauses after the 1st, 2nd… refusal of one request, when the server asks for no longer one. */
        val BACKOFF_SEC = longArrayOf(5, 10, 20, 40, 60, 60)
    }
}
