package com.nuvio.app.core.ui

import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.maxBitmapSize
import coil3.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

internal actual fun ImageLoader.Builder.configurePlatformImageLoader(
    components: ComponentRegistry.Builder,
): ImageLoader.Builder {
    // Coil 3.6.3 on iOS passes request extras to the decoder without loader defaults.
    components.add(Interceptor { chain ->
        val request = chain.request.newBuilder()
            .maxBitmapSize(Size(2560, 2560))
            .build()
        chain.withRequest(request).proceed()
    })
    // Skia can open the source at full resolution even when Coil requests a small poster.
    return decoderCoroutineContext(Dispatchers.IO.limitedParallelism(2))
        .components(components.build())
        .memoryCache {
            MemoryCache.Builder()
                .maxSizeBytes(64L * 1024 * 1024)
                .build()
        }
}

internal actual val platformProvidesImageLoader: Boolean = false
