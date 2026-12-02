package com.nuvio.app.features.simkl

import com.nuvio.app.appDeepLinkScheme

internal val simklAuthRedirectUri: String
    get() = resolveSimklRedirectUri(SimklConfig.REDIRECT_URI, appDeepLinkScheme)

internal fun resolveSimklRedirectUri(configuredUri: String, appScheme: String): String {
    val configured = configuredUri.trim()
    val separator = configured.indexOf("://")
    if (separator < 0) return configured.ifBlank { "$appScheme://auth/simkl" }

    val configuredScheme = configured.substring(0, separator)
    return if (configuredScheme.equals("nuvio", ignoreCase = true) ||
        configuredScheme.equals("nuvioiptv", ignoreCase = true)
    ) {
        "$appScheme://${configured.substring(separator + 3)}"
    } else {
        configured
    }
}
