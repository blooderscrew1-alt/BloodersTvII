package com.example.webplayer

/**
 * Anti-detection layer for the ad shield.
 *
 * Many providers (Unlimplay among them) ship a detector such as BlockAdBlock /
 * FuckAdBlock that refuses to start the video when it believes an ad blocker is
 * present. Those detectors look for a handful of specific fingerprints:
 *
 *  - patched globals (`window.open`, `window.alert`) whose `toString()` no
 *    longer reports `[native code]`;
 *  - blocked bait requests (a script/image that never loads);
 *  - an ad slot / bait element that is hidden and therefore has zero size;
 *  - missing `adsbygoogle` / `canRunAds` globals.
 *
 * This script removes those fingerprints while the ad blocking itself stays
 * enabled. It is injected at document start in every frame, before the page
 * scripts run, so the detectors never see the unpatched state.
 *
 * The script must stay ES5-compatible: TV boxes still ship old WebViews.
 */
object AdBlockStealth {

    val SCRIPT: String = """
        (function() {
            if (window.__bloodersStealthInstalled) return;
            window.__bloodersStealthInstalled = true;

            // 1. Make any patched function report itself as native code.
            var originalToString = Function.prototype.toString;
            var disguised = [];
            var isDisguised = function(fn) {
                for (var i = 0; i < disguised.length; i++) {
                    if (disguised[i] === fn) return true;
                }
                return false;
            };
            window.__bloodersDisguise = function(fn, name) {
                try {
                    if (typeof fn !== 'function') return fn;
                    if (!isDisguised(fn)) disguised.push(fn);
                    if (name) {
                        try {
                            Object.defineProperty(fn, 'name', {
                                value: name,
                                configurable: true
                            });
                        } catch (e) {}
                    }
                } catch (e) {}
                return fn;
            };
            var patchedToString = function toString() {
                try {
                    if (isDisguised(this)) {
                        var n = '';
                        try { n = this.name || ''; } catch (e) {}
                        return 'function ' + n + '() { [native code] }';
                    }
                } catch (e) {}
                return originalToString.call(this);
            };
            window.__bloodersDisguise(patchedToString, 'toString');
            try {
                Function.prototype.toString = patchedToString;
            } catch (e) {}

            // 2. Ad-tech globals that anti-adblock scripts probe for.
            try {
                var googleAd = window.adsbygoogle || {};
                googleAd.loaded = true;
                if (typeof googleAd.push !== 'function') {
                    googleAd.push = function() { return 1; };
                }
                window.__bloodersDisguise(googleAd.push, 'push');
                window.adsbygoogle = googleAd;
                window.canRunAds = true;
                window.adBlockDetected = false;
                window.adblockDetected = false;
                window.__adblockDetected = false;
                window.adblock = false;
                window.isAdBlockActive = false;
            } catch (e) {}

            // 3. Bait elements must look visible: the detectors create a div
            //    with an ad-like id/class and measure it. Our cosmetic filter
            //    hides ad containers, so hidden baits would report 0px and
            //    trigger the "disable your adblock" screen. Give only those
            //    bait elements a believable non-zero geometry.
            var baitPattern = /(^|[^a-z0-9])(ad|ads|adsbox|adbox|advert|advertisement|adsense|adsbygoogle|banner|sponsor|pub)([^a-z0-9]|$)/i;
            var baitCache = [];
            var isBait = function(el) {
                try {
                    if (!el || el.nodeType !== 1) return false;
                    var sig = (el.id || '') + ' ';
                    var cls = el.className;
                    if (typeof cls === 'string') sig += cls;
                    else if (cls && typeof cls.baseVal === 'string') sig += cls.baseVal;
                    if (el.getAttribute) {
                        sig += ' ' + (el.getAttribute('data-ad') || '') +
                            ' ' + (el.getAttribute('data-ad-slot') || '') +
                            ' ' + (el.getAttribute('aria-label') || '');
                    }
                    if (!baitPattern.test(sig)) return false;
                    for (var i = 0; i < baitCache.length; i++) {
                        if (baitCache[i] === el) return true;
                    }
                    if (baitCache.length > 80) baitCache.shift();
                    baitCache.push(el);
                    return true;
                } catch (e) {
                    return false;
                }
            };

            var realGetRect = Element.prototype.getBoundingClientRect;
            try {
                Element.prototype.getBoundingClientRect = function() {
                    var rect = realGetRect.call(this);
                    try {
                        if (rect && rect.width === 0 && rect.height === 0 && isBait(this)) {
                            return {
                                width: 1, height: 1,
                                top: 0, left: 0, right: 1, bottom: 1,
                                x: 0, y: 0,
                                toJSON: function() { return {}; }
                            };
                        }
                    } catch (e) {}
                    return rect;
                };
                window.__bloodersDisguise(
                    Element.prototype.getBoundingClientRect,
                    'getBoundingClientRect'
                );
            } catch (e) {}

            var spoofSize = function(proto, prop) {
                try {
                    var desc = Object.getOwnPropertyDescriptor(proto, prop);
                    if (!desc || !desc.get) return;
                    var getter = function() {
                        var value = desc.get.call(this);
                        try {
                            if (value === 0 && isBait(this)) return 1;
                        } catch (e) {}
                        return value;
                    };
                    Object.defineProperty(proto, prop, {
                        configurable: true,
                        enumerable: desc.enumerable,
                        get: getter
                    });
                    window.__bloodersDisguise(getter, 'get ' + prop);
                } catch (e) {}
            };
            spoofSize(HTMLElement.prototype, 'offsetHeight');
            spoofSize(HTMLElement.prototype, 'offsetWidth');
            spoofSize(HTMLElement.prototype, 'clientHeight');
            spoofSize(HTMLElement.prototype, 'clientWidth');

            // 4. Last resort: if a detector still paints its warning overlay,
            //    remove it instead of leaving the user with a blocked player.
            try {
                var detectPattern = /(ad[\s\-_]?block(er)?|bloqueador de anuncios|bloqueo de anuncios|adblock detected|disable.{0,20}adblock|desactiv.{0,20}adblock|deshabilita.{0,30}bloqueador|allow.{0,15}pop-?ups?|permite.{0,20}ventanas)/i;
                var scrubDetection = function() {
                    try {
                        if (!document.body) return;
                        var nodes = document.body.querySelectorAll(
                            'div, section, aside, dialog, p, h1, h2, h3, span'
                        );
                        var limit = Math.min(nodes.length, 700);
                        for (var i = 0; i < limit; i++) {
                            var el = nodes[i];
                            if (el.__bloodersScrubChecked) continue;
                            var text = (el.textContent || '').trim();
                            if (!text || text.length > 240) continue;
                            if (!detectPattern.test(text)) continue;
                            el.__bloodersScrubChecked = true;
                            var style = window.getComputedStyle(el);
                            var rect = realGetRect.call(el);
                            var floating = (style.position === 'fixed' ||
                                style.position === 'absolute') &&
                                rect.width > 80 && rect.height > 30;
                            if (!floating) continue;
                            el.style.setProperty('display', 'none', 'important');
                            el.style.setProperty('visibility', 'hidden', 'important');
                            el.style.setProperty('pointer-events', 'none', 'important');
                        }
                    } catch (e) {}
                };
                scrubDetection();
                if (!window.__bloodersScrubTimer) {
                    window.__bloodersScrubTimer = setInterval(scrubDetection, 2500);
                }
            } catch (e) {}
        })();
    """.trimIndent()
}
