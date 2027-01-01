package com.example.data.novatv

import com.example.data.novatv.connectors.MagisConnector
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

/**
 * El portal entrega varios espejos VOD, pero los dos primeros pueden devolver
 * 403 y solo el tercero reproducir. Estas pruebas fijan la selección: el CDN
 * sano va primero (sin esperar a que ExoPlayer falle dos veces) y su base se
 * recuerda para las siguientes películas.
 */
@RunWith(RobolectricTestRunner::class)
class MagisVodOrderTest {

    @Before
    fun setUp() = MagisConnector.resetForTests()

    @After
    fun tearDown() = MagisConnector.resetForTests()

    private fun candidates(vararg hosts: String): JSONArray {
        val arr = JSONArray()
        for (host in hosts) {
            arr.put(JSONObject()
                .put("url", "https://$host/vod/movie_media.ts")
                .put("headers", JSONObject().put("Content-Auth", "auth-$host")))
        }
        return arr
    }

    private fun hostOf(candidate: JSONObject): String =
        candidate.getString("url").substringAfter("://").substringBefore("/")

    @Test
    fun deadMirrorsAreSkippedAndWorkingCdnIsPrimary() {
        val arr = candidates("bad1.test", "bad2.test", "good.test", "badtls.test")

        val ordered = MagisConnector.orderVodCandidates(arr) { candidate ->
            if (hostOf(candidate) == "good.test") {
                Thread.sleep(80)
                80L
            } else {
                Thread.sleep(5)
                null // 403, error TLS o timeout
            }
        }

        assertEquals("good.test", hostOf(ordered[0]))
        // Los tres espejos muertos ya habían fallado cuando respondió el bueno.
        assertEquals(1, ordered.size)
    }

    @Test
    fun cachedWorkingCdnStartsNextMovieWithoutProbingAgain() {
        val probeCalls = AtomicInteger()
        val first = MagisConnector.orderVodCandidates(candidates("bad1.test", "good.test", "bad2.test")) {
            if (hostOf(it) == "good.test") {
                Thread.sleep(40)
                probeCalls.incrementAndGet()
                40L
            } else {
                probeCalls.incrementAndGet()
                null
            }
        }
        assertEquals("good.test", hostOf(first[0]))
        val afterFirst = probeCalls.get()

        // Siguiente película: otro orden de entrada y un probe que no debe ejecutarse.
        val second = MagisConnector.orderVodCandidates(candidates("bad2.test", "bad1.test", "good.test")) {
            probeCalls.incrementAndGet()
            null
        }

        assertEquals("good.test", hostOf(second[0]))
        assertEquals("no debe volver a sondearse un CDN recién confirmado", afterFirst, probeCalls.get())
        // Los espejos que ya fallaron quedan al final, no como primer respaldo.
        assertEquals("bad2.test", hostOf(second[1]))
        assertEquals("bad1.test", hostOf(second[2]))
    }

    @Test
    fun ifNoMirrorAnswersProbeOriginalOrderIsKeptForPlayerFallback() {
        val ordered = MagisConnector.orderVodCandidates(candidates("a.test", "b.test", "c.test")) {
            Thread.sleep(5)
            null
        }

        assertEquals(listOf("a.test", "b.test", "c.test"), ordered.map(::hostOf))
    }

    @Test
    fun slowerHealthyMirrorRemainsAsBackup() {
        val ordered = MagisConnector.orderVodCandidates(candidates("good1.test", "bad.test", "good2.test")) { candidate ->
            when (hostOf(candidate)) {
                "good1.test" -> {
                    Thread.sleep(30)
                    30L
                }
                "good2.test" -> {
                    Thread.sleep(300)
                    300L
                }
                else -> {
                    Thread.sleep(5)
                    null
                }
            }
        }

        // El primero sano gana; el que aún no había terminado se conserva como respaldo.
        assertEquals(listOf("good1.test", "good2.test"), ordered.map(::hostOf))
    }
}
