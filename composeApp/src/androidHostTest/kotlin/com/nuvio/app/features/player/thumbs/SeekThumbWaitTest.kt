package com.nuvio.app.features.player.thumbs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekThumbWaitTest {
    @Test fun `a slow first picture says so once, and a picture puts it back`() {
        val wait = SeekThumbWait()
        assertTrue(wait.slow())
        assertFalse(wait.slow())
        assertEquals(SeekThumbMessages.SLOW, wait.message)
        wait.picture()
        assertEquals(SeekThumbMessages.MAKING, wait.message)
        wait.nothingInSight()
        assertFalse(wait.slow())
        assertEquals(SeekThumbMessages.NONE, wait.message)
    }

    @Test fun `a missed picture is asked for again once paused`() {
        assertFalse(seekThumbWanted(3, playing = true, made = 2, waiting = 1))
        assertTrue(seekThumbWanted(3, playing = false, made = 2, waiting = 1))
        assertFalse(seekThumbWanted(0, playing = true, made = 0, waiting = 8))
        assertFalse(seekThumbWanted(2, playing = false, made = 0, waiting = 0))
    }

    @Test fun `a reader that never answers isn't waited for`() {
        assertNull(readWithin<Int>(50) { Thread.sleep(5_000); 1 })
        assertEquals(1, readWithin(5_000) { 1 }?.value)
    }
}
