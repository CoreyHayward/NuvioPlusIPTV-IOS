package com.nuvio.app.features.livetv.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Stop Live TV in a while", as on the TV. Kept while the app runs, so it carries over to the
 * next channel; the player on screen stops when the time comes.
 */
internal object LiveSleepTimer {
    /** What the player offers, in minutes. */
    val choices = listOf(15, 30, 45, 60, 90, 120)

    private val _sleepAtMs = MutableStateFlow<Long?>(null)
    /** When to stop (null = off). */
    val sleepAtMs: StateFlow<Long?> = _sleepAtMs.asStateFlow()

    fun set(minutes: Int?, nowMs: Long) {
        _sleepAtMs.value = minutes?.let { nowMs + it * 60_000L }
    }

    /** Whole minutes left, counting a started one; null when off. */
    fun minutesLeft(nowMs: Long): Int? = _sleepAtMs.value?.let { ((it - nowMs + 59_999L) / 60_000L).toInt().coerceAtLeast(0) }

    /** True once, when the time has come; the timer is off afterwards. */
    fun takeIfDue(nowMs: Long): Boolean {
        val at = _sleepAtMs.value ?: return false
        if (nowMs < at) return false
        return _sleepAtMs.compareAndSet(at, null)
    }
}
