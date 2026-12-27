package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

internal actual fun createApiHttpClient(): HttpClient = HttpClient(OkHttp) {
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 15_000
        socketTimeoutMillis = 30_000
    }
    engine {
        config {
            followRedirects(false)
            followSslRedirects(false)
            retryOnConnectionFailure(false)
        }
        addInterceptor(NetworkErrorInterceptor())
        // Live TV fork: public information goes around a Full app VPN that cannot load it.
        addInterceptor(com.nuvio.app.features.livetv.sports.AroundVpn.interceptor(com.nuvio.app.features.livetv.sports.AroundVpn.SHARED_API + com.nuvio.app.features.livetv.sports.AroundVpn.ratingsHosts(), followRedirects = false))
    }
}
