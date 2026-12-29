package com.nuvio.app.features.livetv.player

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Finds an HLS playlist at the very start of an answer that was asked for as TS, however the reads split it. */
internal class PlaylistSniffer {
    private var matched = 0
    private var bom = 0
    private var decided = false

    /** True once, on the read that completes "#EXTM3U". */
    fun sees(buffer: ByteArray, offset: Int, length: Int): Boolean {
        var i = offset
        while (!decided && i < offset + length) {
            val b = buffer[i++]
            when {
                matched == 0 && bom < BOM.size && b == BOM[bom] -> bom++
                b == HEADER[matched] -> if (++matched == HEADER.size) { decided = true; return true }
                else -> decided = true
            }
        }
        return false
    }

    private companion object {
        val HEADER = "#EXTM3U".toByteArray(Charsets.US_ASCII)
        val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    }
}

/** Why a ".ts" channel stopped loading: the link answers with a playlist. */
internal class PlaylistAnswered : IOException("The link answered with an HLS playlist") {
    companion object {
        fun causes(error: Throwable): Boolean =
            generateSequence(error) { it.cause }.take(10).any { it is PlaylistAnswered }
    }
}

/**
 * Channel links that look like TS and answer with a playlist, until the app is closed. They are read as HLS at once:
 * for playing, and for the pause and rewind buffer.
 */
internal object PlaylistLinks {
    private val links: MutableSet<String> = ConcurrentHashMap.newKeySet()
    fun known(url: String): Boolean = url in links
    fun add(url: String) { links += url }
    fun forget(url: String): Boolean = links.remove(url)
}
