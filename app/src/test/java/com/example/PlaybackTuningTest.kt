package com.example

import com.example.data.player.PlaybackTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTuningTest {

    @Test
    fun `a 4k capable device keeps the full 4k ceiling`() {
        val limits = PlaybackTuning.limitsFor(
            fourKDecoder = true,
            lowRam = false,
            totalRamMb = 3_000L
        )
        assertTrue(limits.fourKCapable)
        assertEquals(3840, limits.maxWidth)
        assertEquals(2160, limits.maxHeight)
        assertTrue(limits.maxBitrate >= 60_000_000)
    }

    @Test
    fun `low ram devices fall back to 1080p even with a 4k decoder`() {
        val limits = PlaybackTuning.limitsFor(
            fourKDecoder = true,
            lowRam = true,
            totalRamMb = 3_000L
        )
        assertFalse(limits.fourKCapable)
        assertEquals(1920, limits.maxWidth)
        assertEquals(1080, limits.maxHeight)
    }

    @Test
    fun `devices without a 4k decoder are capped to 1080p`() {
        val limits = PlaybackTuning.limitsFor(
            fourKDecoder = false,
            lowRam = false,
            totalRamMb = 4_000L
        )
        assertFalse(limits.fourKCapable)
        assertEquals(1920, limits.maxWidth)
    }

    @Test
    fun `devices with very little ram are capped to 1080p`() {
        val limits = PlaybackTuning.limitsFor(
            fourKDecoder = true,
            lowRam = false,
            totalRamMb = 900L
        )
        assertFalse(limits.fourKCapable)
        assertEquals(1080, limits.maxHeight)
    }

    @Test
    fun `4k detection covers UHD and DCI 4k but not 1080p`() {
        assertTrue(PlaybackTuning.is4kVideo(3840, 2160))
        assertTrue(PlaybackTuning.is4kVideo(4096, 2160))
        assertTrue(PlaybackTuning.is4kVideo(0, 2160))
        assertFalse(PlaybackTuning.is4kVideo(1920, 1080))
        assertFalse(PlaybackTuning.is4kVideo(0, 0))
    }

    @Test
    fun `1080p cap still allows 60 fps so smooth sports streams are not excluded`() {
        val limits = PlaybackTuning.limitsFor(
            fourKDecoder = false,
            lowRam = false,
            totalRamMb = 2_000L
        )
        assertEquals(60, limits.maxFrameRate)
        assertTrue(limits.maxBitrate >= 12_000_000)
    }

    @Test
    fun `load control caps 4k sample memory even with a 45 second time window`() {
        val policy = PlaybackTuning.loadControlPolicy(
            maxMemoryBytes = 512L * 1024 * 1024,
            lowRam = false,
            minBufferMs = 15_000,
            maxBufferMs = 45_000,
            playbackBufferMs = 1_200,
            afterRebufferMs = 3_000
        )
        assertEquals(15_000, policy.minBufferMs)
        assertEquals(45_000, policy.maxBufferMs)
        assertTrue(policy.targetBufferBytes <= 64 * 1024 * 1024)
        assertTrue(policy.targetBufferBytes <= (512L * 1024 * 1024 / 8).toInt())
        assertTrue(policy.backBufferMs <= 2_000)
    }

    @Test
    fun `byte bounded buffer prioritises time so the byte cap never starves playback`() {
        val normal = PlaybackTuning.loadControlPolicy(
            maxMemoryBytes = 512L * 1024 * 1024,
            lowRam = false,
            minBufferMs = 6_000,
            maxBufferMs = 45_000,
            playbackBufferMs = 1_200,
            afterRebufferMs = 3_000
        )
        // Without time priority a high-bitrate stream filled the byte target
        // before minBuffer and then stalled every few seconds.
        assertTrue(normal.prioritizeTimeOverSize)
        assertFalse(normal.lowRam)
        assertEquals(2_000, normal.backBufferMs)

        val lowRam = PlaybackTuning.loadControlPolicy(
            maxMemoryBytes = 128L * 1024 * 1024,
            lowRam = true,
            minBufferMs = 4_000,
            maxBufferMs = 25_000,
            playbackBufferMs = 1_200,
            afterRebufferMs = 2_000
        )
        assertTrue(lowRam.prioritizeTimeOverSize)
        assertTrue(lowRam.lowRam)
        assertEquals(1_000, lowRam.backBufferMs)
        // The back buffer must not hold the allocator at the byte cap.
        assertTrue(lowRam.backBufferMs < normal.backBufferMs)
    }

    @Test
    fun `low ram devices get a much smaller buffer budget`() {
        val normal = PlaybackTuning.loadControlPolicy(
            maxMemoryBytes = 512L * 1024 * 1024,
            lowRam = false,
            minBufferMs = 15_000,
            maxBufferMs = 45_000,
            playbackBufferMs = 1_200
        )
        val lowRam = PlaybackTuning.loadControlPolicy(
            maxMemoryBytes = 512L * 1024 * 1024,
            lowRam = true,
            minBufferMs = 8_000,
            maxBufferMs = 25_000,
            playbackBufferMs = 1_200
        )
        assertTrue(lowRam.targetBufferBytes <= 24 * 1024 * 1024)
        assertTrue(lowRam.targetBufferBytes < normal.targetBufferBytes)
        assertTrue(lowRam.backBufferMs < normal.backBufferMs)
    }

    @Test
    fun `buffer budget scales down on small heaps but never reaches zero`() {
        val tiny = PlaybackTuning.loadControlPolicy(
            maxMemoryBytes = 64L * 1024 * 1024,
            lowRam = false,
            minBufferMs = 15_000,
            maxBufferMs = 45_000,
            playbackBufferMs = 1_200
        )
        assertTrue(tiny.targetBufferBytes >= 12 * 1024 * 1024)
        assertTrue(tiny.targetBufferBytes <= 64 * 1024 * 1024)
        val unknown = PlaybackTuning.loadControlPolicy(
            maxMemoryBytes = 0L,
            lowRam = false,
            minBufferMs = 15_000,
            maxBufferMs = 45_000,
            playbackBufferMs = 1_200
        )
        assertTrue(unknown.targetBufferBytes > 0)
    }

    @Test
    fun `codec priority prefers codec2 hardware over legacy omx and software for video`() {
        val c2 = PlaybackTuning.decoderSortKey(
            name = "c2.rk.hevc.decoder",
            hardwareAccelerated = true,
            preferSoftware = false,
            isVideo = true
        )
        val omx = PlaybackTuning.decoderSortKey(
            name = "OMX.rk.video_decoder.hevc",
            hardwareAccelerated = true,
            preferSoftware = false,
            isVideo = true
        )
        val software = PlaybackTuning.decoderSortKey(
            name = "c2.android.hevc.decoder",
            hardwareAccelerated = false,
            preferSoftware = false,
            isVideo = true
        )
        assertTrue(c2 < omx)
        assertTrue(omx < software)
    }

    @Test
    fun `audio decoder ordering keeps hardware first but allows software fallback`() {
        val hw = PlaybackTuning.decoderSortKey(
            name = "c2.rk.aac.decoder",
            hardwareAccelerated = true,
            preferSoftware = false,
            isVideo = false
        )
        val sw = PlaybackTuning.decoderSortKey(
            name = "c2.android.aac.decoder",
            hardwareAccelerated = false,
            preferSoftware = false,
            isVideo = false
        )
        assertTrue(hw < sw)
        assertTrue(
            PlaybackTuning.decoderSortKey(
                name = "c2.android.aac.decoder",
                hardwareAccelerated = false,
                preferSoftware = true,
                isVideo = false
            ) <
                PlaybackTuning.decoderSortKey(
                    name = "c2.rk.aac.decoder",
                    hardwareAccelerated = true,
                    preferSoftware = true,
                    isVideo = false
                )
        )
    }
}
