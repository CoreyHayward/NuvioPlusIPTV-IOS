// Adapted from Nuvio + IPTV TV Sports Hub (GPL-3.0-only).
package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.ForkService
import okhttp3.Request

/**
 * Where the Sports page's TheSportsDB calls go (team logos, event posters, league tables ESPN has none for).
 *
 * Our own builds carry the app key, so they ask our livetv-cloud service (/v2/tsdb/), which holds the paid
 * TheSportsDB key and keeps the answers in its cache: no key in the app and no shared demo key limits.
 * A build without the app key (someone's own build) asks TheSportsDB itself with [SportsPosters]' key.
 */
internal object SportsTsdbApi {
    private fun publicKey() = SportsRepository.settings.value.tsdbKey
        ?.trim()?.takeIf { key -> key.isNotBlank() && key.all { it.isLetterOrDigit() } } ?: "123"

    private const val PUBLIC = "https://www.thesportsdb.com/api/v1/json/"

    /** The address for one call, such as "searchteams.php?t=Arsenal". */
    fun url(call: String): String =
        if (ForkService.hasKey) "${ForkService.URL}/v2/tsdb/$call" else PUBLIC + publicKey() + "/" + call

    /** Adds the app key when [url] is our own service; TheSportsDB itself needs nothing. */
    fun auth(builder: Request.Builder, url: String): Request.Builder =
        if (ForkService.hasKey && url.startsWith(ForkService.URL)) builder.header(ForkService.HEADER, ForkService.appKey) else builder
}
