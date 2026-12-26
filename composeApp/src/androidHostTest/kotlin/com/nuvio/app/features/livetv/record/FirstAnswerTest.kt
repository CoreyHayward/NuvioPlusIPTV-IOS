package com.nuvio.app.features.livetv.record

import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FirstAnswerTest {
    @Test fun itAsksAgainUntilTheChannelAnswers() = runBlocking {
        var asked = 0
        val waits = mutableListOf<Long>()
        val answer = askUntilAnswered(keepTrying = { true }, onNoAnswer = {}, pause = { waits += it }) {
            if (++asked < 8) error("no answer") else "list"
        }
        assertEquals("list", answer)
        assertEquals(listOf(3_000L, 6_000L, 12_000L, 24_000L, 48_000L, 60_000L, 60_000L), waits)
    }

    @Test fun itGivesUpWhenThereIsNoTimeLeft() {
        var asked = 0
        assertFailsWith<IllegalStateException> {
            runBlocking {
                askUntilAnswered<String>(keepTrying = { false }, onNoAnswer = {}, pause = {}) { asked++; error("no answer") }
            }
        }
        assertEquals(1, asked)
    }
}
