package com.nuvio.app.features.player.thumbs

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

/** Seekr (seekr.tv), a second source of seek thumbnails: off by default, with the user's own API key. */
data class SeekrValues(val enabled: Boolean = false, val apiKey: String = "") {
    /** Whether anything may be sent to Seekr. */
    val ready: Boolean get() = enabled && apiKey.isNotEmpty()
}

/** A key as typed or pasted, or null when it can't be one. */
internal fun seekrKey(typed: String?): String? =
    typed?.trim()?.takeIf { key -> key.length in 8..200 && key.all { it in '!'..'~' } }

/**
 * Seekr's pictures for the movie or episode in the player, used where this phone has none of its
 * own. Nothing is ever uploaded, and the key stays on this phone: it's not in backups or a sync.
 */
expect object SeekrThumbs {
    val settings: StateFlow<SeekrValues>
    fun save(change: (SeekrValues) -> SeekrValues)
    /** Whether Seekr accepts [apiKey]; false too when it couldn't be asked. */
    suspend fun confirms(apiKey: String): Boolean

    /** Goes up when a picture arrives, so the preview redraws. */
    val version: StateFlow<Int>
    /** What the player is on. Sends nothing by itself. */
    fun open(contentId: String?, videoId: String?, season: Int?, episode: Int?, durationMs: Long)
    fun close()
    /** A seek landed on a spot this phone has its own picture of: nothing is sent. */
    fun notNeeded()
    /** The user is seeking to [positionMs], where this phone has no picture of its own. */
    fun want(positionMs: Long)
    fun frame(positionMs: Long): ImageBitmap?
}
