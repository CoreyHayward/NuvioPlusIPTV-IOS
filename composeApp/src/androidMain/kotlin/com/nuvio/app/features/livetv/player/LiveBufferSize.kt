package com.nuvio.app.features.livetv.player

import androidx.media3.common.MediaItem

/** How much of a live channel is loaded ahead, for the Buffer Size setting. The same sizes as the TV app. */
internal enum class LiveBufferSize(
    val saved: String,
    val minMs: Int,
    val maxMs: Int,
    val startMs: Int,
    val restartMs: Int,
    /** How far behind live an HLS channel plays. */
    val behindLiveMs: Long,
) {
    NONE("none", 1_500, 4_000, 250, 500, 3_000),
    SMALL("small", 10_000, 30_000, 1_000, 2_000, 10_000),
    LARGE("large", 40_000, 90_000, 3_000, 6_000, 30_000),
    XLARGE("xlarge", 60_000, 150_000, 5_000, 10_000, 45_000);

    fun applyTo(item: MediaItem): MediaItem = item.buildUpon().setLiveConfiguration(
        // No speeding up or slowing down to chase the live edge.
        MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(behindLiveMs).setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build(),
    ).build()

    companion object {
        /** Null for Normal: the player's usual buffer. */
        fun of(saved: String): LiveBufferSize? = entries.firstOrNull { it.saved == saved }
    }
}
