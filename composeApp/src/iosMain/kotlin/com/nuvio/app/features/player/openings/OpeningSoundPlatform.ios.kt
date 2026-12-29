package com.nuvio.app.features.player.openings

import com.nuvio.app.features.player.skip.SkipInterval

internal actual object OpeningSoundPlatform {
    actual val isSupported: Boolean = false
    actual fun open(request: OpeningRequest) = Unit
    actual fun close(request: OpeningRequest) = Unit
    actual fun onSegments(segments: List<SkipInterval>) = Unit
    actual fun skippableEnd(interval: SkipInterval): Double = interval.endTime
    actual fun isSkippable(interval: SkipInterval, position: Double): Boolean = true
}
