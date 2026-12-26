package com.nuvio.app.features.livetv.record

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HlsByteRangeTest {
    @Test
    fun aPieceWithItsOffset() {
        val range = HlsByteRange.parse("75232@752", previousEnd = 0L)!!
        assertEquals("bytes=752-75983", range.header)
        assertEquals(75984L, range.end)
    }

    @Test
    fun aPieceWithoutOneFollowsTheLast() {
        assertEquals(HlsByteRange(75984L, 82112L), HlsByteRange.parse("82112", previousEnd = 75984L))
    }

    @Test
    fun nonsenseIsNotARange() {
        for (value in listOf("", "x", "0@5", "5@-1", "5@x", "1@2@3")) assertNull(HlsByteRange.parse(value, 0L), value)
    }
}
