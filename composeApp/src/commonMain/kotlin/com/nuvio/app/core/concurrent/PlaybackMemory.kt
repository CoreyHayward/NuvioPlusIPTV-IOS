package com.nuvio.app.core.concurrent

import com.nuvio.app.features.livetv.data.VideoPlaying
import com.nuvio.app.isIos
import com.nuvio.app.isLowMemoryIosDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlin.concurrent.Volatile

/** Restrict optional work only. Player, source and subtitle requests must always progress. */
internal object PlaybackMemory {
    @Volatile var pressure = false
        private set

    val playing: Boolean get() = VideoPlaying.movieOpen.value || VideoPlaying.open.value > 0
    val compact: Boolean get() = isIos && (pressure || playing || backgroundRefreshPause.active)

    private val suppressAnimations = MutableStateFlow(false)
    val staticArtwork: StateFlow<Boolean> get() = suppressAnimations

    fun updatePressure(low: Boolean) {
        if (isLowMemoryIosDevice && low != pressure) suppressAnimations.value = low
        if (low && !pressure) backgroundRefreshPause.onMemoryWarning()
        pressure = low
    }

    suspend fun awaitBackgroundSlot() {
        if (!isIos) return
        // Pace optional batches after the warning cooldown, without starving Home.
        if (isLowMemoryIosDevice && pressure && !backgroundRefreshPause.active) delay(500)
        // A low reading alone must never prevent Home from loading indefinitely.
        while (playing || backgroundRefreshPause.active) {
            if (playing) {
                combine(VideoPlaying.movieOpen, VideoPlaying.open) { movie, players ->
                    !movie && players == 0
                }.first { it }
            }
            backgroundRefreshPause.awaitRecovery()
        }
    }
}
