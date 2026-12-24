package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.IptvRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VideoSourceListTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("blooders_tv_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun waitForLoad(repository: IptvRepository) {
        runBlocking { repository.isContentLoaded.first { it } }
    }

    @Test
    fun `default sources do not include NSRPlay`() {
        assertFalse(IptvRepository.DEFAULT_VIDEO_SOURCES.any { it.id == "nsr" })
    }

    @Test
    fun `legacy persisted NSRPlay source and primary provider are dropped`() {
        context.getSharedPreferences("blooders_tv_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("video_source_order", "nsr,vimeus,unlimplay,tukiplay")
            .putStringSet("video_source_disabled", setOf("nsr"))
            .putString("home_provider", "nsr")
            .commit()

        val repository = IptvRepository(context)
        waitForLoad(repository)

        assertFalse(repository.videoSources.value.any { it.id == "nsr" })
        assertEquals("tukiplay", repository.homeProvider.value)
    }

    @Test
    fun `NSRPlay cannot be selected as primary provider`() {
        val repository = IptvRepository(context)
        waitForLoad(repository)

        repository.setHomeProvider("nsr")

        assertEquals("tukiplay", repository.homeProvider.value)
    }
}
