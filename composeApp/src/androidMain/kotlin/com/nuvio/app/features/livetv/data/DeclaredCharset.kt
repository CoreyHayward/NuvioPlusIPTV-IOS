package com.nuvio.app.features.livetv.data

import java.io.BufferedInputStream
import java.nio.charset.Charset

private val declaration = Regex("""^(?:\xEF\xBB\xBF)?\s*<\?xml[^>]*?\bencoding\s*=\s*["']([A-Za-z0-9._:-]+)["']""")

/**
 * The character set an XML guide says it is written in, or the one its byte order mark shows.
 * UTF-8 for anything else. [input] is left at its start.
 */
internal fun declaredCharset(input: BufferedInputStream): Charset {
    input.mark(HEAD)
    val head = ByteArray(HEAD)
    var length = 0
    while (length < HEAD) {
        val n = input.read(head, length, HEAD - length)
        if (n < 0) break
        length += n
    }
    input.reset()
    if (length >= 2) {
        val first = head[0].toInt() and 0xFF
        val second = head[1].toInt() and 0xFF
        if (first == 0xFF && second == 0xFE || first == 0xFE && second == 0xFF) return Charsets.UTF_16
    }
    // One character a byte, so the declaration reads the same whatever it turns out to name.
    val name = declaration.find(String(head, 0, length, Charsets.ISO_8859_1))?.groupValues?.get(1) ?: return Charsets.UTF_8
    // It was read a byte at a time, so it isn't UTF-16 or UTF-32, whatever it claims.
    if (name.startsWith("UTF-16", ignoreCase = true) || name.startsWith("UTF-32", ignoreCase = true)) return Charsets.UTF_8
    return runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
}

private const val HEAD = 200
