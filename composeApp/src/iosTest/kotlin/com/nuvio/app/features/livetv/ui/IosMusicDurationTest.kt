package com.nuvio.app.features.livetv.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class IosMusicDurationTest {
    @Test
    fun parsesDurationWithoutDroppingInvalidSegments() {
        assertEquals(245_000L, parseMusicDurationMs("4:05"))
        assertEquals(3_723_000L, parseMusicDurationMs("1:02:03"))
        assertEquals(0L, parseMusicDurationMs("4:bad"))
        assertEquals(0L, parseMusicDurationMs("1:60"))
        assertEquals(0L, parseMusicDurationMs("1:-2"))
    }
}
