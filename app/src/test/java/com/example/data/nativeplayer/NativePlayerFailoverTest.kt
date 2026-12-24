package com.example.data.nativeplayer

import com.example.data.player.PlaybackTuning
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

@RunWith(RobolectricTestRunner::class)
class NativePlayerFailoverTest {

    private val masterWith4k = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1280x720
        https://cdn.example.com/720.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=9000000,RESOLUTION=1920x1080
        https://cdn.example.com/1080.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=28000000,RESOLUTION=3840x2160
        https://cdn.example.com/4k.m3u8
    """.trimIndent()

    @Test
    fun maxQualityLimitsKeepsHighestOfferedVariant() {
        val picked = NativeHlsResolver.extractBestVariantFromText(
            masterWith4k,
            "https://cdn.example.com/master.m3u8",
            PlaybackTuning.maxQualityLimits()
        )
        assertEquals("https://cdn.example.com/4k.m3u8", picked)
    }

    @Test
    fun nativePlayerAlwaysUsesUnrestrictedQualityLimits() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        context.getSharedPreferences("blooders_tv_prefs", 0)
            .edit()
            .putBoolean(PlaybackTuning.PREF_NATIVE_MAX_QUALITY, false)
            .commit()
        val limits = PlaybackTuning.nativePlayerLimits(context)
        assertEquals(PlaybackTuning.maxQualityLimits(), limits)
        assertTrue(limits.fourKCapable)
        assertTrue(limits.maxWidth >= 7680)
        assertTrue(limits.maxHeight >= 4320)
    }

    @Test
    fun deviceLimitsStillCapAtFullHdWhenMaxQualityIsOff() {
        val picked = NativeHlsResolver.extractBestVariantFromText(
            masterWith4k,
            "https://cdn.example.com/master.m3u8",
            PlaybackTuning.fullHdLimits()
        )
        assertEquals("https://cdn.example.com/1080.m3u8", picked)
    }

    @Test
    fun tukiEdgeDataReturnsProxyAndRawCdnAsBackups() {
        val json = JSONObject(
            """{"stream":"https://tukiplay.com/edge/abc.m3u8","cdn":"https://cdn.example.com/abc.m3u8"}"""
        )
        assertEquals(
            listOf(
                "https://tukiplay.com/edge/abc.m3u8",
                "https://cdn.example.com/abc.m3u8"
            ),
            NativeHlsResolver.extractPlayableCandidates(json)
        )
    }

    @Test
    fun tukiEdgeDataOmitsMissingLinks() {
        val json = JSONObject("""{"cdn":"https://cdn.example.com/abc.m3u8"}""")
        assertEquals(
            listOf("https://cdn.example.com/abc.m3u8"),
            NativeHlsResolver.extractPlayableCandidates(json)
        )
    }

    @Test
    fun candidateListSurvivesIntentSerialization() {
        val original = listOf(
            NativeStreamCandidate("https://a.example/1.m3u8", "https://a.example/", "UA-A", "Latino"),
            NativeStreamCandidate("https://b.example/2.m3u8", "https://b.example/", "UA-B", "ES")
        )
        val bytes = ByteArrayOutputStream().also { out ->
            ObjectOutputStream(out).use { it.writeObject(ArrayList(original)) }
        }.toByteArray()
        @Suppress("UNCHECKED_CAST")
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use {
            it.readObject() as List<NativeStreamCandidate>
        }
        assertEquals(original, restored)
        assertTrue(restored.first().isPlayable())
        assertFalse(NativeStreamCandidate("about:blank").isPlayable())
    }
}
