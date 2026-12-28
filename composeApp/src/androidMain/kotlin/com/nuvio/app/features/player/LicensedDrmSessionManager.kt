package com.nuvio.app.features.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import com.nuvio.app.features.livetv.model.DrmInfo

/**
 * DRM for a live channel whose playlist names a license server (Widevine, PlayReady or a ClearKey
 * server), as Multiview already plays it. The configuration is applied here rather than on the
 * media item, so items the player rebuilds on a reload keep it. Null for an unknown scheme.
 */
@OptIn(UnstableApi::class)
internal fun licensedDrmSessionManagerProvider(
    drm: DrmInfo,
    streamHeaders: Map<String, String>,
): DrmSessionManagerProvider? {
    val uuid = when (drm.scheme.lowercase()) {
        "widevine" -> C.WIDEVINE_UUID
        "playready" -> C.PLAYREADY_UUID
        "clearkey" -> C.CLEARKEY_UUID
        else -> return null
    }
    // The stream's own Authorization and Cookie never go to the license host.
    val headers = streamHeaders.filterKeys {
        it.equals("User-Agent", true) || it.equals("Referer", true) || it.equals("Origin", true)
    } + drm.licenseHeaders
    // createHttpDataSourceFactory returns the VPN-wrapped OkHttp HttpDataSource.Factory.
    val licenseHttp = PlayerPlaybackNetworking.createHttpDataSourceFactory(
        headers, recordDiagnostics = false, recordVpnMedia = false,
    ) as HttpDataSource.Factory
    val configuration = MediaItem.DrmConfiguration.Builder(uuid)
        .setLicenseUri(drm.license.trim())
        .setLicenseRequestHeaders(headers)
        .setMultiSession(false)
        .build()
    val delegate = DefaultDrmSessionManagerProvider().apply { setDrmHttpDataSourceFactory(licenseHttp) }
    return DrmSessionManagerProvider { item ->
        delegate.get(item.buildUpon().setDrmConfiguration(configuration).build())
    }
}
