package com.example

import com.example.data.player.PlaybackTuning
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TrackSelectorAdaptationTest {

    @Test
    fun `native player allows adaptive downshift on masters`() {
        val context = RuntimeEnvironment.getApplication()
        val adaptive = PlaybackTuning.trackSelector(
            context,
            PlaybackTuning.maxQualityLimits(),
            allowVideoAdaptation = true
        )
        assertTrue(adaptive.parameters.allowVideoNonSeamlessAdaptiveness)
        // Mixed codec switching stays disabled to avoid MediaCodec re-init
        // across different codecs.
        assertFalse(adaptive.parameters.allowVideoMixedMimeTypeAdaptiveness)
    }

    @Test
    fun `default selector keeps seamless-only adaptation`() {
        val context = RuntimeEnvironment.getApplication()
        val selector = PlaybackTuning.trackSelector(
            context,
            PlaybackTuning.maxQualityLimits()
        )
        assertFalse(selector.parameters.allowVideoNonSeamlessAdaptiveness)
    }
}
