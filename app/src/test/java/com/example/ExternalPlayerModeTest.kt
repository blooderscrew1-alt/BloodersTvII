package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.player.ExternalPlayerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The secondary player has three modes: automatic (saved app is also used for
 * fallbacks), manual (saved app only opens from the "Otra app" button) and ask
 * always. This locks the persisted flag and the label shown in Settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExternalPlayerModeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `manual mode is persisted and reported`() {
        ExternalPlayerManager.clear(context)
        ExternalPlayerManager.save(
            context,
            ExternalPlayerManager.SelectedPlayer(
                packageName = "video.player.videoplayer",
                label = "XPlayer",
                component = null,
                manualOnly = true
            )
        )

        val selected = ExternalPlayerManager.selection(context).value
        assertTrue(selected != null && selected.manualOnly)
        assertEquals("XPlayer (manual)", ExternalPlayerManager.displayName(context))

        ExternalPlayerManager.clear(context)
    }

    @Test
    fun `automatic mode keeps the manual flag disabled`() {
        ExternalPlayerManager.clear(context)
        ExternalPlayerManager.save(
            context,
            ExternalPlayerManager.SelectedPlayer(
                packageName = "org.videolan.vlc",
                label = "VLC",
                component = null,
                manualOnly = false
            )
        )

        assertTrue(ExternalPlayerManager.selection(context).value?.manualOnly == false)
        assertEquals("VLC", ExternalPlayerManager.displayName(context))

        ExternalPlayerManager.clear(context)
    }
}
