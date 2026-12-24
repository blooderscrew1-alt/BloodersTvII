package com.example.data.nativeplayer

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlimplayFastStartTest {

    private fun quality(area: Long) = UnlimplayResolver.ProbeQuality(
        area = area,
        bandwidth = 0L,
        isMaster = true
    )

    @Test
    fun `dead servers do not delay startup once one server answered`() = runBlocking {
        var cancelled = false
        val started = System.nanoTime()
        val result = withTimeout(3_000L) {
            UnlimplayResolver.fastestProbes(
                items = listOf("ok", "dead"),
                graceMs = 150L,
                waitMs = 5_000L
            ) { item ->
                if (item == "ok") {
                    delay(50L)
                    quality(2_000_000L)
                } else {
                    try {
                        delay(10_000L)
                        null
                    } finally {
                        cancelled = true
                    }
                }
            }
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L
        assertEquals(listOf("ok" to 2_000_000L), result.map { it.first to it.second.area })
        assertTrue("expected early exit, took ${elapsedMs}ms", elapsedMs < 1_500L)
        assertTrue(cancelled)
    }

    @Test
    fun `slightly slower server still competes inside the grace window`() = runBlocking {
        val result = withTimeout(3_000L) {
            UnlimplayResolver.fastestProbes(
                items = listOf("fast", "better"),
                graceMs = 500L,
                waitMs = 5_000L
            ) { item ->
                if (item == "fast") {
                    delay(30L)
                    quality(1_000_000L)
                } else {
                    delay(150L)
                    quality(4_000_000L)
                }
            }
        }
        assertEquals(setOf("fast", "better"), result.map { it.first }.toSet())
    }

    @Test
    fun `all failing probes return an empty list`() = runBlocking {
        val result = withTimeout(3_000L) {
            UnlimplayResolver.fastestProbes(
                items = listOf("a", "b", "c"),
                graceMs = 100L,
                waitMs = 2_000L
            ) { item ->
                delay(30L)
                if (item == "b") null else error("404")
            }
        }
        assertTrue(result.isEmpty())
    }

    @Test
    fun `no probes means no wait`() = runBlocking {
        val result = UnlimplayResolver.fastestProbes(
            items = emptyList<String>(),
            graceMs = 100L,
            waitMs = 2_000L
        ) { error("must not be called") }
        assertTrue(result.isEmpty())
    }
}
