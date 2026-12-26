package com.nuvio.app.features.trailer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * Once [source] has said its data ended, keeps saying so without asking it again. The chunked
 * YouTube source closes its connection at the end, and a reader that asks once more (the playlist
 * reader of a streamed trailer does) then got a NullPointerException: "Unable to play trailer".
 *
 * It also keeps the address it opened: the popup player reads a playlist whole while opening it,
 * and only then asks where it came from. With the connection closed by then the answer was null,
 * which was the same message from a second place.
 */
@UnstableApi
internal class StaysEndedDataSource(private val source: DataSource) : DataSource {
    private var ended = false
    private var opened: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) =
        source.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        ended = false
        opened = null
        return source.open(dataSpec).also { opened = source.uri }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (ended) return C.RESULT_END_OF_INPUT
        return source.read(buffer, offset, length).also { ended = it == C.RESULT_END_OF_INPUT }
    }

    override fun getUri(): Uri? = source.uri ?: opened

    override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders

    override fun close() {
        opened = null
        source.close()
    }
}
