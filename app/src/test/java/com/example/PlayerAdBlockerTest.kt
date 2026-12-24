package com.example

import com.example.webplayer.PlayerAdBlocker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pin-Up is the casino overlay that was covering added video sources. The
 * shield must catch both the direct page and tracker URLs that hide it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlayerAdBlockerTest {

    @Test
    fun `pin-up page and clones are hard blocked`() {
        val urls = listOf(
            "https://pin-up.world/es-mx/casino",
            "https://www.pin-up.world/es-mx/casino?utm_source=embed",
            "https://PIN-UP.WORLD/es-mx/casino",
            "https://pinup.world/es-mx/casino",
            "https://pin-up123.casino/es-mx",
            "https://www.pinup.bet/casino"
        )
        for (url in urls) {
            assertTrue("Pin-Up directo: $url", PlayerAdBlocker.isPinUpUrl(url))
            // Debe seguir bloqueado aunque el interruptor opcional esté apagado.
            assertTrue("Pin-Up con interruptor apagado: $url", PlayerAdBlocker.isGamblingBlocked(url, false))
            assertTrue("Pin-Up en isAdUrl: $url", PlayerAdBlocker.isAdUrl(url, false))
        }
    }

    @Test
    fun `encoded redirects to pin-up are detected before the tracker loads`() {
        val urls = listOf(
            "https://tracker.example/go?u=https%3A%2F%2Fpin-up.world%2Fes-mx%2Fcasino",
            "https://tracker.example/go?u=https%253A%252F%252Fwww.pin-up.world%252Fes-mx%252Fcasino",
            "https://tracker.example/r?next=pin-up.world/es-mx/casino",
            "https://tracker.example/r?next=//pin-up.world/es-mx/casino",
            "https://tracker.example/r?next=https%3A%2F%2Ftracker2.example%2F%3Fq%3Dhttps%253A%252F%252Fpin-up.world%252F",
            "https://tracker.example/r?next=https%3A%2F%2Fpin-up.world%2Fes-mx%2Fcasino#bonus"
        )
        for (url in urls) {
            assertTrue("Pin-Up camuflado: $url", PlayerAdBlocker.isPinUpUrl(url))
            assertTrue("Pin-Up camuflado (interruptor apagado): $url", PlayerAdBlocker.isGamblingBlocked(url, false))
            assertTrue("Pin-Up camuflado en isAdUrl: $url", PlayerAdBlocker.isAdUrl(url, false))
        }
    }

    @Test
    fun `other casino redirects respect the optional toggle`() {
        val url = "https://tracker.example/go?u=https%3A%2F%2Fmostbet.com%2Fes%2Fcasino"
        assertTrue(PlayerAdBlocker.isGamblingBlocked(url, true))
        assertTrue(PlayerAdBlocker.isAdUrl(url, true))
        assertFalse(PlayerAdBlocker.isGamblingBlocked(url, false))
        assertFalse(PlayerAdBlocker.isAdUrl(url, false))
    }

    @Test
    fun `pin-up preroll landing on a rotating ad domain is blocked`() {
        // URL real observada en Unlimplay (Elysium) dentro de BlueStacks.
        val observed =
            "https://burth.p91up4672.com/gGL/?form_email=%7Bform_email%7D" +
                "&form_phone=%7Bform_phone%7D&landing_id=3502&lang=lang&pc=30" +
                "&s1=&s2=unlimplay.com&s3=pinup_preroll_kaiserscene15sec_mx_dinero" +
                "&s4=MX&s5=&source=unlimplay.com&st=e8h7fsm0" +
                "&startTime=1797902885442380237&trId=dckt49c0hr7c73eiq0f0"
        assertTrue(PlayerAdBlocker.isPinUpUrl(observed))
        assertTrue(PlayerAdBlocker.isGamblingBlocked(observed, false))
        assertTrue(PlayerAdBlocker.isAdUrl(observed, false))

        // La red rota de dominio: el patrón de campaña debe seguir detectándolo.
        val rotating =
            "https://xz9.nuevo-rotador987.com/l/?landing_id=7" +
                "&s3=pinup_preroll_bonus_mx&trId=abc123"
        assertTrue(PlayerAdBlocker.isPinUpUrl(rotating))
        assertTrue(PlayerAdBlocker.isGamblingBlocked(rotating, false))

        val otherBrand =
            "https://xz9.nuevo-rotador987.com/l/?landing_id=7" +
                "&s3=mostbet_preroll_bonus_mx&trId=abc123"
        assertTrue(PlayerAdBlocker.isGamblingBlocked(otherBrand, true))
        assertFalse(PlayerAdBlocker.isGamblingBlocked(otherBrand, false))
    }

    @Test
    fun `adangle pin-up sticker banner network is blocked`() {
        // Respuestas reales del embed de Unlimplay (Titanic, 3.16): script de
        // AdAngle, sticker de Pin-Up, landing y CDN de la creatividad.
        val adUrls = listOf(
            "https://cvt-s2.agl003.com/o/s/114ceb8fd4b175d08f041c62576b2f82.js",
            "https://cvt-s2.agl003.com/b/data",
            "https://cvt-s2.agl003.com/dr/ZHIvM2UWNTliZDAtMTJiZSWWMDIz?cp.domain=unlimplay.com",
            "https://b-c.spix.agl003.com/pt/YTWyMDkmYzWzOTUmYjWyNDY3MyZwPTIwMA",
            "https://gopupnet.com/6hmBG0ah/?subId2=unlimplay.com" +
                "&subId3=pinup_sticker_fortun_500x200_mx_dinero&subId4=MX",
            "https://amd-cdn-1.ffb7df5a878b59e42e257c042f54bed2.com/content/stream/agl/" +
                "pinup_sticker_fortun_500x200_mx_dinero.jpg"
        )
        for (url in adUrls) {
            assertTrue("AdAngle debe bloquearse: $url", PlayerAdBlocker.isAdUrl(url, true))
        }
        // El script, el landing Pin-Up y el clic se bloquean siempre, incluso
        // con el interruptor opcional de casinos apagado.
        for (url in adUrls.take(5)) {
            assertTrue("Pin-Up/AdAngle duro: $url", PlayerAdBlocker.isGamblingBlocked(url, false))
        }
        // Dominio rotativo de AdAngle y landing rotativa con subId3=pinup...
        assertTrue(
            PlayerAdBlocker.isAdUrl("https://cvt-s3.agl004.com/o/s/abc.js", true)
        )
        assertTrue(
            PlayerAdBlocker.isGamblingBlocked(
                "https://otro-rotador.example/l/?subId2=unlimplay.com" +
                    "&subId3=pinup_banner_fortun_360x90_mx_dinero",
                false
            )
        )
        // El CDN de video legítimo de Unlimplay no se toca.
        assertFalse(
            PlayerAdBlocker.isAdUrl(
                "https://unlimplay.com/mmv.php/m/597/0/0/auto/754847cae2606f1e4c5e/index.m3u8",
                true
            )
        )
    }

    @Test
    fun `normal video URLs and ordinary query text are not blocked`() {
        val urls = listOf(
            "https://cdn.example.com/live/embed/123.m3u8",
            "https://player.example.com/embed/movie?tmdb=550",
            "https://example.com/watch?title=pin-up",
            "https://image.tmdb.org/t/p/w500/abc.jpg",
            "https://example.com/live/pin-up-free.m3u8"
        )
        for (url in urls) {
            assertFalse("No es casino: $url", PlayerAdBlocker.isGamblingBlocked(url, true))
            assertFalse("No es anuncio: $url", PlayerAdBlocker.isAdUrl(url, true))
        }
    }

    @Test
    fun `DOM guard is always pin-up aware and follows the casino toggle`() {
        val all = PlayerAdBlocker.gamblingGuardScript(true)
        assertTrue(all.contains("__bloodersGamblingGuard"))
        assertTrue(all.contains("pin-up"))
        assertTrue(all.contains("mostbet"))
        assertTrue(all.contains("MutationObserver"))

        val pinUpOnly = PlayerAdBlocker.gamblingGuardScript(false)
        assertTrue(pinUpOnly.contains("pin-up"))
        assertFalse(pinUpOnly.contains("mostbet"))

        assertTrue(all.contains("BloodersShield"))
        assertTrue(all.contains("__bloodersGamblingFrame__"))
        assertTrue(all.contains("bareBrandToken"))
        assertTrue(all.contains("data-blooders-provider"))
        assertTrue(all.contains("_vastStop"))
        assertTrue(all.contains("buildPlayer"))
        assertTrue(all.contains("isProtectedPlayer"))
        assertTrue(all.contains("adangle"))
        assertTrue(all.contains("ins-"))
        assertTrue(all.contains("gopupnet"))
        assertTrue(all.contains("sub_?id"))
        assertFalse(all.contains("[BHFRAME]"))
        assertTrue(PlayerAdBlocker.gamblingGuardScript(true, true).contains("[BHFRAME]"))
    }
}
