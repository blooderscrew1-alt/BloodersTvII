package com.example.data.nativeplayer

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

/**
 * TukiPlay native playback: the site resolves streams through
 * PELIX_CONFIG -> POST /edge-data (sets PHPSESSID) -> clean-player page
 * (`data-config`). Each resulting URL needs its own cookie/headers.
 */
@RunWith(RobolectricTestRunner::class)
class TukiPlayCandidatesTest {

    private val origin = "https://tukiplay.com/"

    /** Shape of the real clean-player page captured on 2026-12-26. */
    private val cleanPlayerHtml = """
        <html><body>
        <div id="player" data-config="{&quot;src&quot;:&quot;https://dRRh37.premilkyway.com/hls2/master.m3u8?t=abc&amp;s=1&amp;e=2&quot;,&quot;cleanUrl&quot;:&quot;https://tukiplay.com/clean-player/stream/s_83b1?sig=zz&quot;,&quot;type&quot;:&quot;application/x-mpegURL&quot;,&quot;cookies&quot;:[],&quot;headers&quot;:{&quot;Referer&quot;:&quot;https://logs.dohaxe.com/&quot;,&quot;Origin&quot;:&quot;https://logs.dohaxe.com&quot;,&quot;User-Agent&quot;:&quot;Mozilla/5.0 Firefox/148.0&quot;},&quot;useProxyFirst&quot;:true}"></div>
        </body></html>
    """.trimIndent()

    private fun edgeJson() = JSONObject(
        """
        {
          "stream": "https://tukiplay.com/clean-player/stream/s_old?sig=old",
          "cdn": "https://old.premilkyway.com/hls2/old/master.m3u8?t=old",
          "url": "https://tukiplay.com/clean-player/embed/nA1mnaYVq8"
        }
        """.trimIndent()
    )

    @Test
    fun dataConfigIsDecodedFromCleanPlayerPage() {
        val config = NativeHlsResolver.extractTukiDataConfig(cleanPlayerHtml)
        assertEquals(
            "https://dRRh37.premilkyway.com/hls2/master.m3u8?t=abc&s=1&e=2",
            config?.optString("src")
        )
        assertEquals(
            "https://tukiplay.com/clean-player/stream/s_83b1?sig=zz",
            config?.optString("cleanUrl")
        )
        val headers = config?.optJSONObject("headers")
        assertEquals("https://logs.dohaxe.com/", headers?.optString("Referer"))
        assertEquals("https://logs.dohaxe.com", headers?.optString("Origin"))
        assertEquals("Mozilla/5.0 Firefox/148.0", headers?.optString("User-Agent"))
        assertTrue(config?.optBoolean("useProxyFirst") == true)
    }

    @Test
    fun dataConfigMissingReturnsNull() {
        assertNull(NativeHlsResolver.extractTukiDataConfig("<html><body>nothing</body></html>"))
    }

    @Test
    fun proxyFirstWithCookieThenFreshCdnWithCleanPlayerHeaders() {
        val links = NativeHlsResolver.buildTukiLinks(
            cleanHtml = cleanPlayerHtml,
            edge = edgeJson(),
            cookie = "PHPSESSID=abc123",
            originReferer = origin,
            extraDirect = listOf("https://page.premilkyway.com/hls2/page/master.m3u8?t=p")
        )
        assertEquals(
            listOf(
                "https://tukiplay.com/clean-player/stream/s_83b1?sig=zz",
                "https://dRRh37.premilkyway.com/hls2/master.m3u8?t=abc&s=1&e=2",
                "https://old.premilkyway.com/hls2/old/master.m3u8?t=old",
                "https://page.premilkyway.com/hls2/page/master.m3u8?t=p"
            ),
            links.map { it.url }
        )
        // 1. Proxy: same-origin Referer + PHPSESSID cookie.
        val proxy = links[0]
        assertEquals(origin, proxy.referer)
        assertEquals("PHPSESSID=abc123", proxy.cookie)
        // 2-4. Direct masters: clean-player headers and no cookie.
        for (direct in links.drop(1)) {
            assertEquals("https://logs.dohaxe.com/", direct.referer)
            assertEquals("Mozilla/5.0 Firefox/148.0", direct.userAgent)
            assertEquals("", direct.cookie)
        }
    }

    @Test
    fun withoutCleanPlayerFallsBackToEdgeStreamAndCdn() {
        val links = NativeHlsResolver.buildTukiLinks(
            cleanHtml = null,
            edge = edgeJson(),
            cookie = "PHPSESSID=abc123",
            originReferer = origin
        )
        assertEquals(
            listOf(
                "https://tukiplay.com/clean-player/stream/s_old?sig=old",
                "https://old.premilkyway.com/hls2/old/master.m3u8?t=old"
            ),
            links.map { it.url }
        )
        assertEquals("PHPSESSID=abc123", links[0].cookie)
        assertEquals(origin, links[0].referer)
        assertEquals(origin, links[1].referer)
        assertEquals("", links[1].cookie)
    }

    @Test
    fun duplicateUrlsAreCollapsedKeepingTheFirstOccurrence() {
        val cleanHtml = """<div data-config="{&quot;cleanUrl&quot;:&quot;https://tukiplay.com/edge/same&quot;,&quot;src&quot;:&quot;https://cdn.example.com/same.m3u8&quot;}"></div>"""
        val edge = JSONObject(
            """{"stream":"https://tukiplay.com/edge/same","cdn":"https://cdn.example.com/same.m3u8"}"""
        )
        val links = NativeHlsResolver.buildTukiLinks(
            cleanHtml = cleanHtml,
            edge = edge,
            cookie = "PHPSESSID=abc123",
            originReferer = origin
        )
        assertEquals(
            listOf("https://tukiplay.com/edge/same", "https://cdn.example.com/same.m3u8"),
            links.map { it.url }
        )
        assertEquals("PHPSESSID=abc123", links[0].cookie)
        assertEquals("", links[1].cookie)
    }

    @Test
    fun emptyInputsProduceNoCandidates() {
        assertTrue(
            NativeHlsResolver.buildTukiLinks(
                cleanHtml = "<html></html>",
                edge = null,
                cookie = "",
                originReferer = origin
            ).isEmpty()
        )
    }

    @Test
    fun lowercaseHeadersInCleanPlayerAreHonoured() {
        val cleanHtml = """<div data-config="{&quot;cleanUrl&quot;:&quot;https://tukiplay.com/edge/lower&quot;,&quot;src&quot;:&quot;https://cdn.example.com/lower.m3u8&quot;,&quot;headers&quot;:{&quot;referer&quot;:&quot;https://ref.example/&quot;,&quot;user-agent&quot;:&quot;UA-Lower/1.0&quot;}}"></div>"""
        val links = NativeHlsResolver.buildTukiLinks(
            cleanHtml = cleanHtml,
            edge = null,
            cookie = "PHPSESSID=abc123",
            originReferer = origin
        )
        assertEquals(
            listOf("https://tukiplay.com/edge/lower", "https://cdn.example.com/lower.m3u8"),
            links.map { it.url }
        )
        val direct = links[1]
        assertEquals("https://ref.example/", direct.referer)
        assertEquals("UA-Lower/1.0", direct.userAgent)
    }

    @Test
    fun candidateKeepsCookieThroughIntentSerialization() {
        val original = NativeStreamCandidate(
            url = "https://tukiplay.com/clean-player/stream/s_1?sig=x",
            referer = origin,
            userAgent = "UA",
            label = NativeHlsResolver.LABEL_DIRECT,
            cookie = "PHPSESSID=abc123"
        )
        val bytes = ByteArrayOutputStream().also { out ->
            ObjectOutputStream(out).use { it.writeObject(ArrayList(listOf(original))) }
        }.toByteArray()
        @Suppress("UNCHECKED_CAST")
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use {
            it.readObject() as List<NativeStreamCandidate>
        }
        assertEquals("PHPSESSID=abc123", restored.first().cookie)
        assertEquals(original, restored.first())
    }
}
