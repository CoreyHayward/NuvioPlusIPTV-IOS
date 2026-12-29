package com.nuvio.app.features.player.thumbs

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Seek thumbnails are Android only, and so is Seekr. */
actual object SeekrThumbs {
    actual val settings: StateFlow<SeekrValues> = MutableStateFlow(SeekrValues())
    actual fun save(change: (SeekrValues) -> SeekrValues) = Unit
    actual suspend fun confirms(apiKey: String): Boolean = false
    actual val version: StateFlow<Int> = MutableStateFlow(0)
    actual fun open(contentId: String?, videoId: String?, season: Int?, episode: Int?, durationMs: Long) = Unit
    actual fun close() = Unit
    actual fun notNeeded() = Unit
    actual fun want(positionMs: Long) = Unit
    actual fun frame(positionMs: Long): ImageBitmap? = null
}
