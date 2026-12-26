package com.nuvio.app.features.livetv.record

/** One piece of a file that an HLS list cuts up with `#EXT-X-BYTERANGE` ("length@offset"). */
internal data class HlsByteRange(val offset: Long, val length: Long) {
    /** The offset just past this piece: where the next one of the same file starts if it gives none. */
    val end: Long get() = offset + length

    /** The value of the request's `Range` header. */
    val header: String get() = "bytes=$offset-${end - 1}"

    companion object {
        /** Reads "length" or "length@offset"; null when it isn't one. */
        fun parse(value: String, previousEnd: Long): HlsByteRange? {
            val parts = value.trim().split('@')
            if (parts.size > 2) return null
            val length = parts[0].toLongOrNull()?.takeIf { it > 0 } ?: return null
            val offset = if (parts.size == 1) previousEnd else parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            return HlsByteRange(offset, length)
        }
    }
}
