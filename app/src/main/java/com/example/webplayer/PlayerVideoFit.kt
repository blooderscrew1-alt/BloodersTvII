package com.example.webplayer

/**
 * Injected into every frame of the player (including cross-origin provider
 * iframes). It finds the main playing <video>, reads the current mode from the
 * native bridge and changes object-fit so the bars disappear.
 *
 * A poll is used instead of a one-shot command because evaluateJavascript only
 * reaches the top document; the bridge object, on the other hand, is available
 * in every frame.
 */
object PlayerVideoFit {
    const val BRIDGE_NAME = "BloodersFit"

    val SCRIPT: String = """
        (function() {
            if (window.__bloodersFitInstalled) return;
            window.__bloodersFitInstalled = true;

            var lastReport = '';

            function bridge() {
                try { return window.BloodersFit || null; } catch (e) { return null; }
            }

            function getMode() {
                try {
                    var b = bridge();
                    var m = b ? b.getMode() : 'auto';
                    return m || 'auto';
                } catch (e) { return 'auto'; }
            }

            function visible(v) {
                try {
                    if (!v || v.readyState < 1) return false;
                    var r = v.getBoundingClientRect();
                    if (r.width < 2 || r.height < 2) return false;
                    var s = window.getComputedStyle(v);
                    return s.display !== 'none' && s.visibility !== 'hidden' &&
                        s.opacity !== '0';
                } catch (e) { return false; }
            }

            function isAd(v) {
                try {
                    return !!(v.closest && v.closest(
                        '#vast-overlay, [id*="vast"], [class*="ad-overlay"], ' +
                        '[class*="video-ads"], .video-ads, .ad-showing'
                    ));
                } catch (e) { return false; }
            }

            function mainVideo() {
                var best = null;
                var bestArea = 0;
                try {
                    document.querySelectorAll('video').forEach(function(v) {
                        if (!visible(v) || isAd(v)) return;
                        var r = v.getBoundingClientRect();
                        var area = r.width * r.height;
                        if (area > bestArea) {
                            bestArea = area;
                            best = v;
                        }
                    });
                } catch (e) {}
                return best;
            }

            function clear(v) {
                if (!v || !v.__bloodersFit) return;
                try {
                    v.style.removeProperty('object-fit');
                    v.style.removeProperty('object-position');
                    v.style.removeProperty('width');
                    v.style.removeProperty('height');
                    v.style.removeProperty('max-width');
                    v.style.removeProperty('max-height');
                    v.__bloodersFit = '';
                } catch (e) {}
            }

            function apply(v, fit) {
                if (!v) return;
                try {
                    if (v.__bloodersFit === fit) return;
                    v.style.setProperty('object-fit', fit, 'important');
                    v.style.setProperty('object-position', 'center center', 'important');
                    // Most players already make the video box fill the screen;
                    // these rules only help the ones that keep a small native box.
                    v.style.setProperty('width', '100%', 'important');
                    v.style.setProperty('height', '100%', 'important');
                    v.style.setProperty('max-width', 'none', 'important');
                    v.style.setProperty('max-height', 'none', 'important');
                    v.__bloodersFit = fit;
                } catch (e) {}
            }

            function autoFit(v) {
                if (!v || !v.videoWidth || !v.videoHeight) {
                    clear(v);
                    return;
                }
                // Do not change a poster before the video actually starts.
                if (v.currentTime <= 0 && v.paused) {
                    clear(v);
                    return;
                }
                var content = v.videoWidth / v.videoHeight;
                var viewport = window.innerWidth / Math.max(1, window.innerHeight);
                if (Math.abs(content - viewport) > 0.06) {
                    apply(v, 'fill');
                } else {
                    clear(v);
                }
            }

            function applyMode() {
                var v = mainVideo();
                var mode = getMode();
                if (!v) return;
                if (mode === 'off') clear(v);
                else if (mode === 'fit') apply(v, 'contain');
                else if (mode === 'stretch') apply(v, 'fill');
                else if (mode === 'crop') apply(v, 'cover');
                else autoFit(v);

                var report = mode + ':' + (!v.paused ? '1' : '0') + ':' +
                    (v.videoWidth || 0) + 'x' + (v.videoHeight || 0);
                if (report !== lastReport) {
                    lastReport = report;
                    try {
                        var b = bridge();
                        if (b && b.onVideoState) {
                            b.onVideoState(!v.paused, v.videoWidth || 0, v.videoHeight || 0);
                        }
                    } catch (e) {}
                }
            }

            function tick() {
                try {
                    if (document.hidden) return;
                    applyMode();
                } catch (e) {}
            }

            window.__bloodersFitTick = tick;
            tick();
            // A single low-frequency poll is enough to catch late video
            // insertion without keeping a MutationObserver busy on ad-heavy
            // pages. Playback events handle the normal case immediately.
            setInterval(tick, 800);
            document.addEventListener('play', tick, true);
            document.addEventListener('pause', tick, true);
            document.addEventListener('loadedmetadata', tick, true);
            document.addEventListener('resize', tick, true);
        })();
    """.trimIndent()
}
