package com.nuvio.app.features.settings

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import platform.Foundation.create
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLCredentialPersistence
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential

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
        this.followRedirects = followRedirects
        expectSuccess = false
        install(HttpTimeout) {
            this.connectTimeoutMillis = connectTimeoutMillis
            this.socketTimeoutMillis = socketTimeoutMillis
            this.requestTimeoutMillis = requestTimeoutMillis
        }
        install(HttpRedirect) { this.allowHttpsDowngrade = allowHttpsDowngrade }
        if (routed) {
            engine {
                configureSession {
                    // Use the URLSession proxy dictionary so HTTPS uses CONNECT. The old Ktor
                    // Darwin ProxyConfig path only documents HTTP support for HTTPS targets.
                    connectionProxyDictionary = mapOf(
                        "HTTPEnable" to 1,
                        "HTTPProxy" to config.host,
                        "HTTPPort" to config.port,
                        "HTTPSEnable" to 1,
                        "HTTPSProxy" to config.host,
                        "HTTPSPort" to config.port,
                    )
                }
                handleChallenge { _, _, challenge, completionHandler ->
                    val space = challenge.protectionSpace
                    if (space.isProxy() && space.host == config.host && space.port == config.port.toLong() &&
                        space.realm == "Nuvio playback" && challenge.previousFailureCount == 0L) {
                        completionHandler(
                            NSURLSessionAuthChallengeUseCredential,
                            NSURLCredential.create(
                                config.username,
                                password = config.password,
                                persistence = NSURLCredentialPersistence.NSURLCredentialPersistenceForSession,
                            ),
                        )
                    } else {
                        completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, null)
                    }
                }
            }
        }
    }
    return IosRoutedClient(client, routed)
}
