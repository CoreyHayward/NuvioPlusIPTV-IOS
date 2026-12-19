/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.EpgStore
import com.nuvio.app.features.livetv.model.EpgProgram
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Compare the two real Android SQLite read paths against one deterministic guide revision. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GuideAdvancedParityTest {
    @Test fun viewportDoesNotKeepOrReplaceTheFullWindow() {
        EpgStore.initialize(RuntimeEnvironment.getApplication())
        val count = if (System.getenv("NUVIO_BENCHMARK_GUIDE") == "1") 8229 else 160
        val now = 1_800_000_000_000L
        val interval = 30 * 60_000L
        val rows = (-6 until 24).map { i ->
            EpgProgram(now + i * interval, now + (i + 1) * interval, "Programme $i", episode = "Episode $i")
        }
        val data = (0 until count).associate { "ch$it" to rows }
        EpgStore.replaceAll("revision1", data, emptyMap())
        val start = System.nanoTime()
        val full = EpgStore.range(now - 3 * 3_600_000, now + 12 * 3_600_000, light = true)
        val elapsed = System.nanoTime() - start
        val total = full.values.sumOf { it.size }
        assertEquals(count * rows.size, total)
        val times = mutableListOf<Long>()
        repeat(12) { step ->
            val offset = step * (count - 24) / 11
            val keys = (offset until offset + 24).map { "ch$it" }
            val before = System.nanoTime()
            val result = EpgStore.nowNext(keys, now)
            times += System.nanoTime() - before
            assertEquals(keys.toSet(), result.keys)
            keys.forEach { key ->
                val programs = full.getValue(key)
                assertEquals(programs[6].title, result[key]?.now?.title)
                assertEquals(programs[7].title, result[key]?.next?.title)
            }
        }
        assertTrue(EpgStore.nowNext(emptyList(), now).isEmpty())
        assertEquals("Programme 1", EpgStore.nowNext(listOf("ch0"), now + interval)["ch0"]?.now?.title)
        assertEquals("revision1", EpgStore.fingerprint())
        println("Synthetic Android SQLite channels=$count fullObjects=$total fullReadNs=$elapsed " +
            "pageObjects=48 firstReadNs=" + times.first() + " medianReadNs=" + times.sorted()[6])
    }
}
