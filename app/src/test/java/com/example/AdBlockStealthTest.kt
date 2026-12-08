package com.example

import com.example.data.vimeus.VimeusConfigStore
import com.example.webplayer.PlayerAdBlocker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The ad shield must keep working while looking absent to anti-adblock
 * detectors: blocked resources are answered with loadable stubs instead of
 * empty bodies, and the dead Vimeus domain auto-migrates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdBlockStealthTest {

    @Test
    fun `blocked ad scripts get a loadable javascript stub`() {
        val response = PlayerAdBlocker.createShieldResponse(
            "https://ads.example.com/libs/ads.js?ver=3"
        )
        assertEquals("application/javascript", response.mimeType)
        val body = response.data.readBytes().toString(Charsets.UTF_8)
        assertTrue(body.contains("adsbygoogle"))
        assertTrue(body.contains("canRunAds"))
    }

    @Test
    fun `blocked ad images get a valid transparent gif`() {
        val response = PlayerAdBlocker.createShieldResponse(
            "https://ads.example.com/banner.gif"
        )
        assertEquals("image/gif", response.mimeType)
        val bytes = response.data.readBytes()
        assertTrue(bytes.size > 20)
        assertEquals('G'.code.toByte(), bytes[0])
        assertEquals('I'.code.toByte(), bytes[1])
    }

    @Test
    fun `blocked ad iframes get an empty html document`() {
        val response = PlayerAdBlocker.createShieldResponse(
            "https://ads.example.com/frame.php?id=1"
        )
        assertEquals("text/html", response.mimeType)
        val body = response.data.readBytes().toString(Charsets.UTF_8)
        assertTrue(body.startsWith("<!DOCTYPE html>"))
    }

    @Test
    fun `generic ad keywords are still blocked`() {
        assertTrue(PlayerAdBlocker.isAdUrl("https://doubleclick.net/pixel"))
        assertFalse(PlayerAdBlocker.isAdUrl("https://cdn.example.com/video.m3u8"))
    }

    @Test
    fun `vimeus dot com migrates to the live dot net domain`() {
        assertEquals(
            "https://vimeus.net",
            VimeusConfigStore.normalizeBaseUrl("https://vimeus.com/")
        )
        assertEquals(
            "https://vimeus.net/e/movie",
            VimeusConfigStore.normalizeBaseUrl("https://vimeus.com/e/movie")
        )
        assertEquals(
            "https://vimeus.net",
            VimeusConfigStore.normalizeBaseUrl("https://vimeus.net")
        )
    }
}
