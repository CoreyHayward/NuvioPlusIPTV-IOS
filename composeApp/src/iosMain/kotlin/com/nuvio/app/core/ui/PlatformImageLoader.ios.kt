package com.nuvio.app.core.ui

import coil3.ImageLoader
import coil3.memory.MemoryCache
import coil3.request.maxBitmapSize
import coil3.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

internal actual fun ImageLoader.Builder.configurePlatformImageLoader(): ImageLoader.Builder =
    // Skia can open the source at full resolution even when Coil requests a small poster.
    decoderCoroutineContext(Dispatchers.IO.limitedParallelism(2))
        .maxBitmapSize(Size(2560, 2560))
        .memoryCache {
            MemoryCache.Builder()
                .maxSizeBytes(64L * 1024 * 1024)
                .build()
        }

internal actual val platformProvidesImageLoader: Boolean = false
