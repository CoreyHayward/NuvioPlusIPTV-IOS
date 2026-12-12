package com.nuvio.app.core.ui

import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.memory.MemoryCache
import coil3.request.maxBitmapSize
import coil3.size.Size
import com.nuvio.app.core.concurrent.backgroundRefreshPause
import com.nuvio.app.isLowMemoryIosDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import org.jetbrains.skia.Graphics
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification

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
    components.add(SampledArtworkDecoder)
    val workers = if (isLowMemoryIosDevice) 1 else 2
    return decoderCoroutineContext(Dispatchers.IO.limitedParallelism(workers))
        .components(components.build())
        .memoryCache { artworkCache }
}

// AppEnvironment installs one process-wide loader. Register the observer once, even
// when multiple native tabs initialize Compose.
private val artworkCache by lazy {
    val cache = MemoryCache.Builder()
        .maxSizeBytes(64L * 1024 * 1024)
        .build()
    NSNotificationCenter.defaultCenter.addObserverForName(
        name = UIApplicationDidReceiveMemoryWarningNotification,
        `object` = null,
        queue = null,
    ) {
        if (isLowMemoryIosDevice) backgroundRefreshPause.onMemoryWarning()
        cache.clear()
        Graphics.purgeResourceCache()
    }
    cache
}

internal actual val platformProvidesImageLoader: Boolean = false
