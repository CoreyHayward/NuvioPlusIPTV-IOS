package com.nuvio.app.core.poster

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.ErrorResult
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Coil interceptor that detects failed custom poster loads and retries with the
 * original poster URL stored in [memoryCacheKeyExtras] under [FALLBACK_URL_KEY].
 */
class CustomPosterFallbackInterceptor : Interceptor {

    companion object {
        const val FALLBACK_URL_KEY = "custom_poster_fallback_url"
        private const val MOST = 1_000

        /** Poster service's picture -> the title's own, for screens that only pass the picture's address (Live TV). */
        private val originals = LinkedHashMap<String, String>()
        private val lock = SynchronizedObject()

        fun remember(customUrl: String, originalUrl: String) {
            if (customUrl == originalUrl) return
            synchronized(lock) {
                originals.remove(customUrl)
                originals[customUrl] = originalUrl
                while (originals.size > MOST) originals.remove(originals.keys.first())
            }
        }

        private fun originalOf(data: Any): String? = (data as? String)?.let { url -> synchronized(lock) { originals[url] } }
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val extras = chain.request.memoryCacheKeyExtras
        val result = chain.proceed()

        if (result is ErrorResult) {
            val fallbackUrl = extras[FALLBACK_URL_KEY] ?: originalOf(chain.request.data)
            if (!fallbackUrl.isNullOrBlank()) {
                val fallbackRequest = chain.request.newBuilder()
                    .data(fallbackUrl)
                    .memoryCacheKeyExtras(extras - FALLBACK_URL_KEY)
                    .build()
                return chain.withRequest(fallbackRequest).proceed()
            }
        }

        return result
    }
}
