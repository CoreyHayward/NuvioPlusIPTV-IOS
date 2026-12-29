package com.nuvio.app.features.livetv.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec

/** A continuous channel has no file tail for the progressive TS duration probe to seek to. */
@UnstableApi
internal class ContinuousTsDataSourceFactory(
    private val upstream: DataSource.Factory,
    /** The channel's link: an answer that turns out to be a playlist ends the load at once, to be read as HLS. */
    private val channelUrl: String? = null,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = ContinuousTsDataSource(upstream.createDataSource(), channelUrl)

    private class ContinuousTsDataSource(private val upstream: DataSource, private val channelUrl: String?) : DataSource by upstream {
        private var sniffer: PlaylistSniffer? = null

        // Kotlin delegation does not forward this Java interface's default implementation.
        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = upstream.read(buffer, offset, length)
            if (count > 0 && sniffer?.sees(buffer, offset, count) == true) {
                // The loader doesn't try a parser failure again, unlike a plain read error.
                throw ParserException.createForMalformedContainer("Playlist instead of a container", PlaylistAnswered())
            }
            return count
        }

        override fun open(dataSpec: DataSpec): Long {
            sniffer = if (channelUrl != null && dataSpec.position == 0L && !PlaylistLinks.known(channelUrl)) PlaylistSniffer() else null
            upstream.open(dataSpec)
            // Keep HTTP requests, headers, reads and real EOF/errors unchanged. Only the loader's
            // file-length estimate is unknown, so TsExtractor does not reopen the channel at its tail.
            return C.LENGTH_UNSET.toLong()
        }
    }
}

/** Explicit live intent is required: a TS extension alone also describes recordings and replays. */
@UnstableApi
internal fun continuousTsTransport(
    upstream: DataSource.Factory,
    url: String,
    mimeType: String?,
    continuousLive: Boolean,
): DataSource.Factory {
    val scheme = Uri.parse(url).scheme
    return if (continuousLive && mimeType == MimeTypes.VIDEO_MP2T &&
        (scheme.equals("http", true) || scheme.equals("https", true))) {
        ContinuousTsDataSourceFactory(upstream, url)
    } else upstream
}
