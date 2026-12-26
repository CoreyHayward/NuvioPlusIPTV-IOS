package com.nuvio.app.features.livetv.sports

import kotlin.concurrent.Volatile

/** The alphabets the Sports hub tells apart. */
internal enum class SportsScript {
    GREEK, CYRILLIC, ARMENIAN, HEBREW, ARABIC, SYRIAC, THAI, LAO, KHMER, MYANMAR, GEORGIAN, HANGUL, HAN, HIRAGANA,
    KATAKANA, DEVANAGARI,

    /** Any other writing that isn't Latin. */
    OTHER
}

/**
 * Writing other than Latin, for matching guides and channel names in Hebrew, Arabic, Russian, Greek and so on.
 * Latin text is cleaned up by [SportsCatalog.norm] as it always was; this only says what happens to the rest.
 */
internal object SportsScripts {
    private val RANGES: List<Pair<IntRange, SportsScript>> = listOf(
        0x0370..0x03FF to SportsScript.GREEK, 0x0400..0x052F to SportsScript.CYRILLIC,
        0x0530..0x058F to SportsScript.ARMENIAN, 0x0590..0x05FF to SportsScript.HEBREW,
        0x0600..0x06FF to SportsScript.ARABIC, 0x0700..0x074F to SportsScript.SYRIAC,
        0x0750..0x077F to SportsScript.ARABIC, 0x0780..0x07FF to SportsScript.OTHER,
        0x0870..0x08FF to SportsScript.ARABIC, 0x0900..0x097F to SportsScript.DEVANAGARI,
        0x0980..0x0DFF to SportsScript.OTHER, 0x0E00..0x0E7F to SportsScript.THAI,
        0x0E80..0x0EFF to SportsScript.LAO, 0x0F00..0x0FFF to SportsScript.OTHER,
        0x1000..0x109F to SportsScript.MYANMAR, 0x10A0..0x10FF to SportsScript.GEORGIAN,
        0x1100..0x11FF to SportsScript.HANGUL, 0x1200..0x139F to SportsScript.OTHER,
        0x1780..0x17FF to SportsScript.KHMER, 0x1800..0x18AF to SportsScript.OTHER,
        0x1C80..0x1C8F to SportsScript.CYRILLIC, 0x1C90..0x1CBF to SportsScript.GEORGIAN,
        0x1F00..0x1FFF to SportsScript.GREEK, 0x2D00..0x2D2F to SportsScript.GEORGIAN,
        0x2DE0..0x2DFF to SportsScript.CYRILLIC, 0x2E80..0x2FDF to SportsScript.HAN,
        0x3005..0x3005 to SportsScript.HAN, 0x3007..0x3007 to SportsScript.HAN, 0x3021..0x3029 to SportsScript.HAN,
        0x3041..0x309F to SportsScript.HIRAGANA, 0x30A1..0x30FA to SportsScript.KATAKANA,
        0x30FD..0x30FF to SportsScript.KATAKANA, 0x3100..0x312F to SportsScript.OTHER,
        0x3131..0x318E to SportsScript.HANGUL, 0x31F0..0x31FF to SportsScript.KATAKANA,
        0x3400..0x4DBF to SportsScript.HAN, 0x4E00..0x9FFF to SportsScript.HAN,
        0xA640..0xA69F to SportsScript.CYRILLIC, 0xA960..0xA97F to SportsScript.HANGUL,
        0xAC00..0xD7FF to SportsScript.HANGUL, 0xF900..0xFAFF to SportsScript.HAN,
        0xFB13..0xFB17 to SportsScript.ARMENIAN, 0xFB1D..0xFB4F to SportsScript.HEBREW,
        0xFB50..0xFDFF to SportsScript.ARABIC, 0xFE70..0xFEFC to SportsScript.ARABIC,
        0xFF66..0xFF6F to SportsScript.KATAKANA, 0xFF71..0xFF9D to SportsScript.KATAKANA,
        0xFFA0..0xFFDC to SportsScript.HANGUL,
    )

    /** The alphabet of [c]; null for Latin, punctuation and anything shared. */
    fun scriptOf(c: Char): SportsScript? {
        val code = c.code
        if (code < 0x370) return null
        var low = 0
        var high = RANGES.lastIndex
        while (low <= high) {
            val mid = (low + high) / 2
            val range = RANGES[mid].first
            when {
                code < range.first -> high = mid - 1
                code > range.last -> low = mid + 1
                else -> return RANGES[mid].second
            }
        }
        return null
    }

    /** Vowel points, stress marks and the like are left out of these: guides write them or not. */
    private val MARKS_OPTIONAL = setOf(
        SportsScript.GREEK, SportsScript.CYRILLIC, SportsScript.HEBREW, SportsScript.ARABIC,
        SportsScript.ARMENIAN, SportsScript.SYRIAC,
    )

    /** Written without spaces between words: each character counts as a word, so a name is found as a phrase. */
    private val NO_SPACES = setOf(
        SportsScript.HAN, SportsScript.HIRAGANA, SportsScript.KATAKANA, SportsScript.THAI,
        SportsScript.LAO, SportsScript.KHMER, SportsScript.MYANMAR,
    )

    /** Accented letters and the plain ones, for where [SportsPlatform.foldAccents] only knows Latin. */
    private const val ACCENTED = "ΆΈΉΊΌΎΏΐάέήίΰϊϋόύώЁЙЃЌЇЎЀЍёйѓќїўѐѝأإآؤئ"
    private const val UNACCENTED = "ΑΕΗΙΟΥΩιαεηιυιυουωЕИГКІУЕИеигкіуеиاااوي"

    /** The long-vowel mark of Japanese, which Unicode files under no script of its own. */
    private fun isLongMark(c: Char) = c == '\u30FC' || c == '\uFF70'

    fun isForeign(c: Char): Boolean =
        c.code >= 0x370 && (c == TATWEEL || isLongMark(c) || scriptOf(c) != null)

    /** Whether a word is long enough to look for in the guide: two letters will do in another alphabet ("다트"). */
    fun worthLooking(word: String): Boolean = word.length >= 3 || word.length == 2 && isForeign(word[0])

    fun isAlone(c: Char): Boolean = isLongMark(c) || (c.code >= 0x0E00 && scriptOf(c) in NO_SPACES)

    /** What each character was folded to, plus one (0: not worked out yet). */
    @Volatile private var folded: IntArray? = null

    /** What a foreign character is cleaned up to: a letter or digit, a space between words, or 0 to leave it out. */
    fun fold(c: Char): Char {
        val known = folded ?: IntArray(65_536).also { folded = it }
        if (known[c.code] != 0) return (known[c.code] - 1).toChar()
        return work(c).also { known[c.code] = it.code + 1 }
    }

    private fun work(c: Char): Char {
        if (c == TATWEEL) return NONE
        if (isLongMark(c)) return '\u30FC'
        if (c.isDigit()) return '0' + c.digitToInt()
        val optional = scriptOf(c) in MARKS_OPTIONAL
        return when (c.category) {
            CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK ->
                if (optional) NONE else c
            else -> if (!c.isLetter()) ' ' else {
                val accent = if (optional) ACCENTED.indexOf(c) else -1
                val base = when {
                    accent >= 0 -> UNACCENTED[accent]
                    optional -> SportsPlatform.foldAccents(c.toString()).firstOrNull() ?: c
                    else -> c
                }
                when (val low = base.lowercaseChar()) {
                    'ς' -> 'σ'
                    'ى', 'ی' -> 'ي'
                    'ة' -> 'ه'
                    'ک' -> 'ك'
                    'ٱ' -> 'ا'
                    else -> low
                }
            }
        }
    }

    // ---- Words Hebrew and Arabic write onto the front of a name ("and", "the", "in", "to").

    private val HEBREW_PREFIXES = setOf("ו", "ה", "ב", "ל", "מ", "ש", "כ", "וה", "וב", "ול", "ומ", "וש", "וכ",
        "שה", "שב", "של", "שמ", "מה", "כש")
    private val ARABIC_PREFIXES = setOf("و", "ف", "ب", "ل", "ك", "ال", "وال", "فال", "بال", "كال", "وب", "ول",
        "لل", "ولل")
    private const val LONGEST_PREFIX = 3

    /** Whether a name starting with [c] can have one of those written onto it. */
    fun takesPrefix(c: Char): Boolean = c in '\u0590'..'\u06FF'

    private fun isPrefix(text: String, from: Int, to: Int): Boolean {
        if (to - from !in 1..LONGEST_PREFIX || !takesPrefix(text[from])) return false
        val part = text.substring(from, to)
        return part in HEBREW_PREFIXES || part in ARABIC_PREFIXES
    }

    /** Whether [term], found at [at], only has a prefix between it and the space before. */
    fun afterPrefix(text: String, at: Int): Boolean {
        val space = text.lastIndexOf(' ', at - 1)
        return space >= 0 && isPrefix(text, space + 1, at)
    }

    /** Arabic "to the": "ل" and "ال" are written "لل", so the name's own "ال" isn't all there. */
    fun hasContracted(text: String, term: String): Boolean =
        term.length > 3 && term.startsWith("ال") && term.substring(2).let { rest ->
            SportsCatalog.hasWord(text, "لل$rest") || SportsCatalog.hasWord(text, "ولل$rest")
        }

    /** [word] without what may be written onto its front, for lookups by a name's first word. */
    fun stems(word: String): List<String> {
        if (word.isEmpty() || !takesPrefix(word[0])) return emptyList()
        val out = ArrayList<String>(4)
        for (length in 1..LONGEST_PREFIX) {
            if (word.length - length < 2 || !isPrefix(word, 0, length)) continue
            val rest = word.substring(length)
            out += rest
            if (word.startsWith("لل") && length == 2 || word.startsWith("ولل") && length == 3) out += "ال$rest"
        }
        return out
    }

    private const val TATWEEL = '\u0640'
    private const val NONE = '\u0000'
}
