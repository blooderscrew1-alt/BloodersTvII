package com.example.data.nativeplayer

import com.example.data.player.PlaybackTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun masterWithSeparateAudioIsNotReducedToAVideoVariant() {
        val master = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Espanol",LANGUAGE="es",DEFAULT=YES,AUTOSELECT=YES,URI="720.mp4/index-a1.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2430636,RESOLUTION=1728x720,CODECS="avc1.640028,mp4a.40.2",AUDIO="aud"
            720.mp4/index-v1.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1215526,RESOLUTION=1152x480,CODECS="avc1.64001f,mp4a.40.2",AUDIO="aud"
            480.mp4/index-v1.m3u8
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(
            master,
            "https://cdn.example.com/master.m3u8"
        )

        assertEquals("https://cdn.example.com/master.m3u8", result)
    }

    @Test
    fun separateAudioDetection() {
        val separate = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",DEFAULT=YES,URI="audio.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720,AUDIO="aud"
            video.m3u8
        """.trimIndent()
        val muxed = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",URI="subs.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2"
            video.m3u8
        """.trimIndent()

        assertTrue(NativeHlsResolver.hasSeparateAudio(separate))
        assertFalse(NativeHlsResolver.hasSeparateAudio(muxed))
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
    fun highestResolutionWinsEvenWithLowerBandwidthThanFullHd() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=25000000,RESOLUTION=1920x1080
            https://cdn.example.com/fhd-high-bitrate.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=12000000,RESOLUTION=2560x1440
            https://cdn.example.com/qhd.m3u8
        """.trimIndent()

        val result = NativeHlsResolver.extractBestVariantFromText(
            master,
            "https://site.example.com/master.m3u8"
        )

        assertEquals("https://cdn.example.com/qhd.m3u8", result)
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
