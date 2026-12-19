package com.nuvio.app.features.settings

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import io.ktor.client.request.HttpRequestPipeline
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.takeFrom
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent

@Serializable
internal data class IosVpnProxyConfiguration(
    val enabled: Boolean = false,
    val running: Boolean = false,
    val ready: Boolean = false,
    val host: String = "",
    val port: Int = 0,
    val username: String = "",
    val password: String = "",
)

internal data class IosRoutedClient(
    val client: HttpClient,
    val protected: Boolean,
)

internal data class IosPlaybackRoute(
    val protectionRequired: Boolean,
    val proxyUrl: String?,
)

private val vpnProxyJson = Json { ignoreUnknownKeys = true }

internal fun currentIosPlaybackRoute(): IosPlaybackRoute {
    val config = IosWireGuardBridgeFactory.create()
        ?.proxyConfigurationJson()
        ?.let { runCatching { vpnProxyJson.decodeFromString<IosVpnProxyConfiguration>(it) }.getOrNull() }
        ?: return IosPlaybackRoute(protectionRequired = false, proxyUrl = null)
    if (!config.enabled) return IosPlaybackRoute(protectionRequired = false, proxyUrl = null)
    if (!config.running || !config.ready || config.host != "127.0.0.1" || config.port !in 1..65535 || config.password.isBlank()) {
        return IosPlaybackRoute(protectionRequired = true, proxyUrl = null)
    }
    return IosPlaybackRoute(
        protectionRequired = true,
        proxyUrl = "http://${config.username}:${config.password}@${config.host}:${config.port}",
    )
}

/** Creates a fresh Darwin session whose proxy is fixed for that operation. */
internal fun createIosVpnDarwinClient(
    followRedirects: Boolean,
    connectTimeoutMillis: Long,
    socketTimeoutMillis: Long,
    requestTimeoutMillis: Long,
    allowHttpsDowngrade: Boolean = false,
    requireProtection: Boolean = false,
): IosRoutedClient {
    val bridge = IosWireGuardBridgeFactory.create()
    val config = bridge?.proxyConfigurationJson()
        ?.let { runCatching { vpnProxyJson.decodeFromString<IosVpnProxyConfiguration>(it) }.getOrNull() }
        ?: IosVpnProxyConfiguration()
    if ((requireProtection && !config.enabled) ||
        (config.enabled && (!config.running || !config.ready || config.host != "127.0.0.1" || config.port !in 1..65535 || config.password.isBlank()))) {
        throw IllegalStateException("WireGuard protection is not ready. Connect the selected profile or turn protection off.")
    }
    val routed = config.enabled
    val client = HttpClient(Darwin) {
        this.followRedirects = followRedirects && !routed
        expectSuccess = false
        install(HttpTimeout) {
            this.connectTimeoutMillis = connectTimeoutMillis
            this.socketTimeoutMillis = socketTimeoutMillis
            this.requestTimeoutMillis = requestTimeoutMillis
        }
        if (!routed) {
            install(HttpRedirect) { this.allowHttpsDowngrade = allowHttpsDowngrade }
        } else {
            // URLSession may surface a CONNECT challenge as a terminal 407.
            // Send a fixed local request. Go owns every upstream hop and TLS.
            engine {
                configureSession {
                    connectionProxyDictionary = mapOf("HTTPEnable" to 0, "HTTPSEnable" to 0)
                    HTTPShouldSetCookies = false
                    URLCache = null
                }
            }
        }
    }
    if (routed) {
        client.requestPipeline.intercept(HttpRequestPipeline.Before) {
            check(context.method == HttpMethod.Get)
            val target = context.url.build().toString()
            context.url.takeFrom(Url("http://127.0.0.1:${config.port}/nuvio-refresh"))
            context.method = HttpMethod.Post
            context.headers.append("Authorization", "Bearer ${config.password}")
            proceedWith(TextContent(target, ContentType.Text.Plain))
        }
    }
    return IosRoutedClient(client, routed)
}
