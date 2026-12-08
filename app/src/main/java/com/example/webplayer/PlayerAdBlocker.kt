package com.example.webplayer

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Locale

/**
 * Ad/tracker shield ported from Serchwebview and focused on embed players.
 *
 * NSRPlay's providers monetise their pages with pop-unders and redirects. The
 * WebView alone cannot stop those, so every request is filtered before it is
 * loaded and a small cosmetic/skip script runs on every page.
 */
object PlayerAdBlocker {

    private val BLOCKED_HOST_SUFFIXES = hashSetOf(
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "adservice.google.com",
        "adcolony.com",
        "applovin.com",
        "unityads.unity3d.com",
        "vungle.com",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerpops.com",
        "scorecardresearch.com",
        "quantserve.com",
        "adroll.com",
        "criteo.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "advertising.com",
        "adnxs.com",
        "admob.com",
        "exponential.com",
        "chartbeat.com",
        "clicksor.com",
        "infolinks.com",
        "buysellads.com",
        "revcontent.com",
        "zergnet.com",
        "mgid.com",
        "yieldmo.com",
        "smartadserver.com",
        "teads.tv",
        "casale-media.com",
        "bidswitch.net",
        "spotxchange.com",
        "lijit.com",
        "sovrn.com",
        "adblade.com",
        "content.ad",
        "disqusads.com",
        "amazon-adsystem.com",
        "flashtalking.com",
        "adsafeprotected.com",
        "moatads.com",
        "serving-sys.com",
        "adform.net",
        "fastclick.net",
        "trafficjunky.com",
        "exoclick.com",
        "juicyads.com",
        "adxcore.ch",
        "adtrue.com",
        "adsterra.com",
        "hilltopads.net",
        "clickadu.com",
        "adcash.com",
        "popmyads.com",
        "onclickads.net",
        "reviversoft.com",
        "adf.ly",
        "shorte.st",
        "linkvertise.com"
    )

    private val BLOCKED_KEYWORDS = listOf(        "/googleads/",
        "/pagead/",
        "/ad_status.js",
        "/ads/api/",
        "api/stats/ads",
        "/doubleclick/",
        "/adserver/",
        "/ads.js",
        "/ad-banner",
        "/banner_ad",
        "/popunder",
        "video-ads",
        "/pre-roll-ad",
        "/pop.js",
        "onclickads",
        "adsterra",
        "hilltopads",
        "clickadu"
    )

    /**
     * Betting/casino brands that abuse video embeds with redirects and
     * pop-unders. Matching is done against the host so numeric clones such as
     * "1xbet-es.com" or "melbet-123.com" are covered by the brand token.
     */
    private val GAMBLING_HOST_TOKENS = listOf(
        "sapphirebet", "1xbet", "melbet", "betandyou", "megapari", "linebet",
        "22bet", "888starz", "helabet", "mostbet", "ivibet", "1win",
        "vulkanvegas", "vulkan.bet", "betwinner", "betano", "bet365", "bwin",
        "betway", "pin-up", "pinup", "parimatch", "leonbet", "marathonbet",
        "fonbet", "betfair", "williamhill", "draftkings", "fanduel", "betmgm",
        "caesars", "pokerstars", "betsson", "unibet", "nordicbet", "betclic",
        "sportingbet", "bet9ja", "1xbit", "joycasino", "betmaster", "betobet",
        "betpawa", "pixbet", "vaidebet", "betesporte", "betnacional", "blaze.bet",
        "leovegas", "casumo", "jackpotcity", "royalvegas", "betcris",
        "betplay", "codere", "caliente.mx", "playdoit", "strendus", "ganabet",
        "aliexpress", "temu.com", "shein.com", "dhgate", "banggood", "gearbest"
    )

    private val GAMBLING_HOST_SUFFIXES = setOf(
        "bc.game", "stake.com", "gg.bet", "blaze.com", "blaze.bet"
    )

    fun isAdUrl(url: String, blockGamblingAds: Boolean = true): Boolean {
        if (url.isBlank()) return false
        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return false
        }

        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        for (suffix in BLOCKED_HOST_SUFFIXES) {
            if (host == suffix || host.endsWith(".$suffix")) return true
        }
        if (blockGamblingAds) {
            for (suffix in GAMBLING_HOST_SUFFIXES) {
                if (host == suffix || host.endsWith(".$suffix")) return true
            }
            for (token in GAMBLING_HOST_TOKENS) {
                if (host.contains(token)) return true
            }
        }

        val lowerUrl = url.lowercase(Locale.ROOT)
        for (keyword in BLOCKED_KEYWORDS) {
            if (lowerUrl.contains(keyword)) return true
        }
        return false
    }

    fun createEmptyResponse(): InputStream = ByteArrayInputStream(ByteArray(0))

    /**
     * Neutral stub served for a blocked request.
     *
     * Returning an empty body is itself an adblock fingerprint: bait scripts
     * never fire `load` and bait images fire `error`. A tiny valid script or a
     * 1x1 image keeps the page convinced the resource loaded, while no ad code
     * runs and no ad pixel is painted.
     */
    fun createShieldResponse(url: String): WebResourceResponse {
        val path = try {
            Uri.parse(url).path?.lowercase(Locale.ROOT).orEmpty()
        } catch (_: Exception) {
            ""
        }
        val isImage = path.endsWith(".gif") || path.endsWith(".png") ||
            path.endsWith(".jpg") || path.endsWith(".jpeg") ||
            path.endsWith(".webp") || path.endsWith(".bmp") ||
            path.endsWith(".svg")
        val isScript = path.endsWith(".js") || path.endsWith(".mjs") ||
            path.contains("adsbygoogle") || path.contains("googlesyndication")
        val isStyle = path.endsWith(".css")

        return when {
            isImage -> WebResourceResponse(
                "image/gif",
                null,
                ByteArrayInputStream(TRANSPARENT_GIF)
            )
            isScript -> WebResourceResponse(
                "application/javascript",
                "UTF-8",
                ByteArrayInputStream(SCRIPT_STUB.toByteArray(Charsets.UTF_8))
            )
            isStyle -> WebResourceResponse(
                "text/css",
                "UTF-8",
                ByteArrayInputStream(ByteArray(0))
            )
            else -> WebResourceResponse(
                "text/html",
                "UTF-8",
                ByteArrayInputStream(EMPTY_DOCUMENT.toByteArray(Charsets.UTF_8))
            )
        }
    }

    /** 1x1 transparent GIF: a valid image so bait `load` handlers fire. */
    private val TRANSPARENT_GIF: ByteArray = byteArrayOf(
        0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00, 0x80.toByte(), 0x00,
        0x00, 0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x21,
        0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00, 0x00,
        0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02, 0x44, 0x01, 0x00, 0x3B
    )

    private const val SCRIPT_STUB =
        "/* shielded */\n(function(){try{window.adsbygoogle=window.adsbygoogle||" +
            "{loaded:true,push:function(){return 1;}};window.canRunAds=true;" +
            "window.adBlockDetected=false;}catch(e){}})();"

    private const val EMPTY_DOCUMENT =
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body></body></html>"

    /**
     * Cosmetic filter. Only well-known ad containers are hidden.
     *
     * Generic `[class*="ad-"]` / `.adsbygoogle` selectors were removed on
     * purpose: anti-adblock scripts create bait elements with those names and
     * treat a zero-sized node as proof that a blocker is installed.
     */
    val AD_HIDING_CSS: String = """
        .ytp-ad-module, .ytp-ad-overlay-container, .ytp-ad-player-overlay,
        .video-ads, .ad-showing .ad-container, .ad-overlay, .vast-overlay,
        #vast-overlay, .videoAdUi, .videoAdUiSkipButton, .ytp-ad-skip-button,
        iframe[src*="doubleclick"], iframe[src*="googleadservices"], iframe[src*="ads"],
        .taboola, .outbrain, .sponsor-box, .promoted-content,
        #cookie-notice, #cookie-banner, .cookie-consent-banner {
            display: none !important;
            visibility: hidden !important;
            height: 0 !important;
            width: 0 !important;
            opacity: 0 !important;
            pointer-events: none !important;
        }
        video { max-width: 100% !important; }
    """.trimIndent().replace("\n", " ")

    val PAGE_SCRIPT: String = """
        (function() {
            // No window.open / window.alert overrides: detecting a patched
            // function is the cheapest anti-adblock check. Popups are stopped
            // by the WebView itself and JS dialogs are answered natively.

            try {
                if (!document.getElementById('blooders-adblock-style')) {
                    var style = document.createElement('style');
                    style.id = 'blooders-adblock-style';
                    style.textContent = '$AD_HIDING_CSS';
                    (document.head || document.documentElement).appendChild(style);
                }
            } catch(e) {}

            function isVisible(el) {
                try {
                    var r = el.getBoundingClientRect();
                    var s = window.getComputedStyle(el);
                    return r.width > 0 && r.height > 0 &&
                        s.display !== 'none' && s.visibility !== 'hidden' && s.opacity !== '0';
                } catch(e) { return false; }
            }

            function accelerateAd() {
                try {
                    var videos = document.querySelectorAll('video');
                    for (var i = 0; i < videos.length; i++) {
                        var v = videos[i];
                        if (!v || !isFinite(v.duration) || v.duration <= 0) continue;
                        if (v.duration <= 120) {
                            // A short video next to a "Saltar anuncio" label is
                            // the preroll: jump to its end immediately.
                            v.playbackRate = 16;
                            v.currentTime = v.duration;
                            // Some players reuse the same <video> for the
                            // episode after the ad. Never leave it at 16x.
                            setTimeout(function(video) {
                                try {
                                    if (video.ended || video.paused ||
                                        video.duration > 120) {
                                        video.playbackRate = 1;
                                    }
                                } catch(e) {}
                            }, 2500, v);
                        }
                    }

                    // Some countdowns only use page timers. Accelerate short
                    // timers for a few seconds, then restore normal timing.
                    if (!window.__bhAdTimerBoost) {
                        window.__bhAdTimerBoost = true;
                        var originalTimeout = window.setTimeout;
                        var originalInterval = window.setInterval;
                        window.setTimeout = function(fn, delay) {
                            var args = Array.prototype.slice.call(arguments, 2);
                            var d = (delay >= 200 && delay <= 5000) ? 20 : delay;
                            return originalTimeout.apply(window, [fn, d].concat(args));
                        };
                        window.setInterval = function(fn, delay) {
                            var args = Array.prototype.slice.call(arguments, 2);
                            var d = (delay >= 400 && delay <= 5000) ? 40 : delay;
                            return originalInterval.apply(window, [fn, d].concat(args));
                        };
                        originalTimeout(function() {
                            window.setTimeout = originalTimeout;
                            window.setInterval = originalInterval;
                            window.__bhAdTimerBoost = false;
                        }, 12000);
                    }
                } catch(e) {}
            }

            function cleanVideoAds() {
                try {
                    var skipButtons = document.querySelectorAll(
                        '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, ' +
                        '.videoAdUiSkipButton, [class*="skip-button"], [class*="skipButton"], ' +
                        '[class*="btn-skip"], [id*="skip"], [aria-label*="skip" i], ' +
                        '[aria-label*="saltar" i]'
                    );
                    for (var i = 0; i < skipButtons.length; i++) {
                        if (!isVisible(skipButtons[i])) continue;
                        var now = Date.now();
                        if (!skipButtons[i].__bloodersSkipAt ||
                            now - skipButtons[i].__bloodersSkipAt > 5000) {
                            skipButtons[i].__bloodersSkipAt = now;
                            skipButtons[i].click();
                        }
                    }

                    // Scan text nodes only while an ad is actually present;
                    // scanning the whole DOM every tick makes TV boxes lag.
                    var adSignal = skipButtons.length > 0 || document.querySelector(
                        '.ad-showing, #vast-overlay, [id*="vast"], ' +
                        '[class*="ad-overlay"], [class*="skip"]'
                    );
                    if (adSignal) {
                        var candidates = document.querySelectorAll(
                            'button, a, [role="button"], [class*="skip"], [id*="skip"], div, span'
                        );
                        for (var c = 0; c < candidates.length; c++) {
                            var el = candidates[c];
                            var text = (el.textContent || '').trim().toLowerCase();
                            if (text.length > 40) continue;
                            if ((text.indexOf('saltar anuncio') >= 0 ||
                                 text.indexOf('omitir anuncio') >= 0 ||
                                 text.indexOf('skip ad') >= 0) && isVisible(el)) {
                                accelerateAd();
                                var now = Date.now();
                                if (!el.__bloodersSkipAt ||
                                    now - el.__bloodersSkipAt > 5000) {
                                    el.__bloodersSkipAt = now;
                                    el.click();
                                }
                            }
                        }
                    }

                    var adVideos = document.querySelectorAll(
                        '#vast-video, video[id*="vast"], video[class*="ad"], .ad-showing video'
                    );
                    for (var v = 0; v < adVideos.length; v++) {
                        var video = adVideos[v];
                        if (video && video.duration > 0) {
                            if (!video.paused) video.currentTime = video.duration;
                            video.style.display = 'none';
                        }
                    }
                    var vastOverlay = document.getElementById('vast-overlay');
                    if (vastOverlay) vastOverlay.style.display = 'none';

                    var isAdShowing = document.querySelector(
                        '.ad-showing, .ytp-ad-player-overlay, .video-ads .ad-container'
                    );
                    if (isAdShowing) {
                        var videos = document.querySelectorAll('video');
                        for (var a = 0; a < videos.length; a++) {
                            var mainVideo = videos[a];
                            if (mainVideo && !mainVideo.paused &&
                                mainVideo.duration > 0 && mainVideo.duration <= 120) {
                                mainVideo.currentTime = mainVideo.duration;
                            }
                        }
                    }

                    var overlayCloses = document.querySelectorAll(
                        '.ytp-ad-overlay-close-button, ' +
                        '[class*="ad_overlay"] [class*="close"], ' +
                        '[id*="ad-overlay"] [class*="close"]'
                    );
                    for (var d = 0; d < overlayCloses.length; d++) {
                        overlayCloses[d].click();
                    }
                } catch(e) {}
            }

            cleanVideoAds();
            if (!window.__bloodersAdBlockInterval) {
                window.__bloodersAdBlockInterval = setInterval(cleanVideoAds, 700);
            }
        })();
    """.trimIndent()

    fun playbackSpeedScript(speed: Float): String = """
        (function() {
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
                videos[i].playbackRate = $speed;
            }
        })();
    """.trimIndent()

    val AUTOPLAY_SCRIPT: String = """
        (function() {
            function startVideo() {
                try {
                    var videos = document.querySelectorAll('video');
                    var hasVideo = videos.length > 0;
                    for (var i = 0; i < videos.length; i++) {
                        var v = videos[i];
                        v.muted = false;
                        var p = v.play();
                        if (p && p.catch) p.catch(function() {});
                    }
                    var selectors = [
                        '.vjs-big-play-button',
                        '.jw-display-icon-container',
                        '.plyr__control[data-plyr="play"]',
                        'button[aria-label*="play" i]',
                        'button[aria-label*="reproducir" i]',
                        '[role="button"][aria-label*="play" i]',
                        '[title*="play" i]',
                        '[class*="play-button"]',
                        '[class*="playButton"]'
                    ];
                    var first = document.querySelector('video');
                    if (!first || first.paused) {
                        for (var s = 0; s < selectors.length; s++) {
                            var button = document.querySelector(selectors[s]);
                            if (button) { button.click(); break; }
                        }
                    }
                    return hasVideo;
                } catch (e) { return false; }
            }
            [350, 1000, 2200, 4500].forEach(function(ms) {
                setTimeout(startVideo, ms);
            });
        })();
    """.trimIndent()

    val TOGGLE_PLAY_SCRIPT: String = """
        (function() {
            try {
                var videos = document.querySelectorAll('video');
                if (videos.length > 0) {
                    var v = videos[0];
                    if (v.paused) {
                        var p = v.play();
                        if (p && p.catch) p.catch(function() {});
                    } else {
                        v.pause();
                    }
                    return;
                }
                var button = document.querySelector(
                    '.vjs-big-play-button, .jw-display-icon-container, .plyr__control[data-plyr="play"], [aria-label*="play" i]'
                );
                if (button) button.click();
            } catch (e) {}
        })();
    """.trimIndent()

    fun seekScript(deltaSeconds: Int): String = """
        (function() {
            try {
                var videos = document.querySelectorAll('video');
                for (var i = 0; i < videos.length; i++) {
                    var v = videos[i];
                    var max = isFinite(v.duration) ? v.duration : v.currentTime + $deltaSeconds;
                    v.currentTime = Math.max(0, Math.min(max, v.currentTime + $deltaSeconds));
                }
            } catch (e) {}
        })();
    """.trimIndent()
}
