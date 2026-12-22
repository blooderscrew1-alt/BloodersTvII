package com.example.data.nativeplayer

import com.example.data.player.PlaybackTuning
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeHlsResolverM3u8Test {
    @Test
    fun embeddedMasterPlaylistReturnsConfiguredUrl() {
        val html = """
            <html><body>
            <script>
            var config = {"sources": [{"file":"https://cdn.example.com/master.m3u8?token=abc"}]};
            </script>
            </body></html>
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(html, "https://site.example.com/embed")

        assertEquals("https://cdn.example.com/master.m3u8?token=abc", result)
    }

    @Test
    fun masterPlaylistReturnsHighestBandwidthVariant() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            https://cdn.example.com/low.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1920x1080
            https://cdn.example.com/high.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1400000,RESOLUTION=1280x720
            https://cdn.example.com/mid.m3u8
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(master, "https://site.example.com/master.m3u8")

        assertEquals("https://cdn.example.com/high.m3u8", result)
    }

    @Test
    fun relativeVariantsResolveAgainstPlaylistUrl() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000
            /hls/low/playlist.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000
            /hls/high/playlist.m3u8
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(master, "https://site.example.com/embed/master.m3u8")

        assertEquals("https://site.example.com/hls/high/playlist.m3u8", result)
    }

    @Test
    fun escapedMasterUrlIsDiscovered() {
        val html = """
            <script>
            window.config = {file: "https:\\/\\/cdn.example.com\\/master.m3u8"};
            </script>
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(html, "https://site.example.com/video")

        assertEquals("https://cdn.example.com/master.m3u8", result)
    }

    @Test
    fun payloadWithoutHlsReturnsNull() {
        val result = NativeHlsResolver.extractBestVariantFromText(
            "<html><body>No stream here</body></html>",
            "https://site.example.com/video"
        )

        assertEquals(null, result)
    }

    private val mixedMaster = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=18000000,RESOLUTION=3840x2160
        https://cdn.example.com/uhd.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080
        https://cdn.example.com/fhd.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
        https://cdn.example.com/hd.m3u8
    """.trimIndent()

    @Test
    fun non4kDeviceGets1080pVariantInsteadOf4k() {
        val limits = PlaybackTuning.fullHdLimits()

        val result = NativeHlsResolver.extractBestVariantFromText(
            mixedMaster,
            "https://site.example.com/master.m3u8",
            limits
        )

        assertEquals("https://cdn.example.com/fhd.m3u8", result)
    }

    @Test
    fun `4kCapableDeviceKeepsThe4kVariant`() {
        val limits = PlaybackTuning.VideoLimits(
            maxWidth = 3840,
            maxHeight = 2160,
            maxBitrate = 90_000_000,
            maxFrameRate = 60,
            fourKCapable = true
        )

        val result = NativeHlsResolver.extractBestVariantFromText(
            mixedMaster,
            "https://site.example.com/master.m3u8",
            limits
        )

        assertEquals("https://cdn.example.com/uhd.m3u8", result)
    }

    @Test
    fun `4kOnlyMasterStillReturnsAPlayableVariantOnWeakDevices`() {
        val only4k = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=18000000,RESOLUTION=3840x2160
            https://cdn.example.com/uhd.m3u8
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(
            only4k,
            "https://site.example.com/master.m3u8",
            PlaybackTuning.fullHdLimits()
        )

        assertEquals("https://cdn.example.com/uhd.m3u8", result)
    }

    @Test
    fun lightestVariantIsChosenWhenNothingFitsTheDeviceCap() {
        val heavy = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=30000000,RESOLUTION=3840x2160
            https://cdn.example.com/uhd.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=20000000,RESOLUTION=2560x1440
            https://cdn.example.com/qhd.m3u8
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(
            heavy,
            "https://site.example.com/master.m3u8",
            PlaybackTuning.fullHdLimits()
        )

        assertEquals("https://cdn.example.com/qhd.m3u8", result)
    }
}
