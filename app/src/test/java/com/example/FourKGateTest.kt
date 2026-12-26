package com.example

import com.example.data.player.FourKGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FourKGateTest {

    @Test
    fun `iptv labels for 4k and uhd are recognised`() {
        assertTrue(FourKGate.labelIndicates4k("Cine 4K"))
        assertTrue(FourKGate.labelIndicates4k("[UHD] Deportes"))
        assertTrue(FourKGate.labelIndicates4k("Pelicula 2160p"))
        assertTrue(FourKGate.labelIndicates4k("https://cdn.example/uhd/movie.m3u8"))
        assertTrue(FourKGate.labelIndicates4k("PELICULAS", "4K UHD", null))
        assertTrue(FourKGate.labelIndicates4k("https://cdn.example/3840x2160/master.m3u8"))
    }

    @Test
    fun `hd names and unrelated numbers are not 4k`() {
        assertFalse(FourKGate.labelIndicates4k("Canal HD"))
        assertFalse(FourKGate.labelIndicates4k("Pelicula 1080p"))
        assertFalse(FourKGate.labelIndicates4k("Canal 2160"))
        assertFalse(FourKGate.labelIndicates4k("4Kids TV"))
        assertFalse(FourKGate.labelIndicates4k(null, "", "   "))
    }

    @Test
    fun `master playlist with 4k resolution advertises 4k`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=18000000,RESOLUTION=3840x2160
            https://cdn.example/uhd.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080
            https://cdn.example/fhd.m3u8
        """.trimIndent()
        assertTrue(FourKGate.playlistAdvertises4k(master))
    }

    @Test
    fun `1080p master and media playlists do not advertise 4k`() {
        val fullHd = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080
            https://cdn.example/fhd.m3u8
        """.trimIndent()
        val media = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            https://cdn.example/seg-1.ts
        """.trimIndent()
        assertFalse(FourKGate.playlistAdvertises4k(fullHd))
        assertFalse(FourKGate.playlistAdvertises4k(media))
        assertFalse(FourKGate.playlistAdvertises4k(""))
    }

    @Test
    fun `media playlist with 4k-looking segment names is not a master`() {
        val media = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            https://cdn.example/uhd/seg-1.ts
        """.trimIndent()
        assertFalse(FourKGate.playlistAdvertises4k(media))
    }

    @Test
    fun `named 4k variant without resolution is detected`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=14000000
            https://cdn.example/4k/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000
            https://cdn.example/1080p/index.m3u8
        """.trimIndent()
        assertTrue(FourKGate.playlistAdvertises4k(master))
    }

    @Test
    fun `only inline master playlists make a payload 4k`() {
        val htmlWithMaster = """
            <script>var master = "#EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=18000000,RESOLUTION=3840x2160
            uhd.m3u8";</script>
        """.trimIndent()
        assertTrue(FourKGate.textAdvertises4k(htmlWithMaster))
        assertFalse(FourKGate.textAdvertises4k("<html>Pelicula disponible en 4K</html>"))
    }

    @Test
    fun `hls urls are recognised`() {
        assertTrue(FourKGate.looksLikeHls("https://example.com/live/user/pass/123.m3u8?token=1"))
        assertTrue(FourKGate.looksLikeHls("https://example.com/list.m3u"))
        assertFalse(FourKGate.looksLikeHls("https://example.com/movie/123.mkv"))
        assertFalse(FourKGate.looksLikeHls("http://example.com:8080/live/user/pass/123"))
    }
}
