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
}
