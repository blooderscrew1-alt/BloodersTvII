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
        "linkvertise.com",
        // Ad networks observed on Unlimplay's embed (3.16): AdAngle banners,
        // their Pin-Up landing and VAST/preroll hosts.
        "agl003.com",
        "gopupnet.com",
        "ffb7df5a878b59e42e257c042f54bed2.com",
        "bashirian.biz",
        "servetraff.com",
        "quickcore.fun"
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
        "clickadu",
        "adangle",
        "gopupnet"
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
        "bc.game", "stake.com", "gg.bet", "blaze.com", "blaze.bet",
        // Observed Pin-Up preroll landing network in Unlimplay (3.13).
        "p91up4672.com"
    )

    /**
     * Pin-Up is the casino network reported as an unskippable overlay in the
     * added video sources. It is blocked even when the rest of the optional
     * gambling shield is turned off: the reported page is
     * https://pin-up.world/es-mx/casino and its clones use the same brand
     * token (pin-up / pinup) with different TLDs or numeric suffixes.
     */
    private val PIN_UP_HOST_TOKENS = listOf("pin-up", "pinup")
    private val PIN_UP_HOST_SUFFIXES = listOf(
        "pin-up.world", "pinup.world", "pin-up.casino", "pinup.casino",
        "pin-up.bet", "pinup.bet", "p91up4672.com",
        // AdAngle sticker/banner network and its Pin-Up landing (3.16).
        "agl003.com", "gopupnet.com"
    )

    /** AdAngle rotates the numeric suffix of its serving domains. */
    private val AD_ANGLE_HOST = Regex(
        """(^|\.)agl\d{2,5}\.(?:com|net|org|io|xyz|top|site|online|info|biz)$"""
    )

    /** Possible TV domains for brands whose base name does not contain a dot. */
    private const val BRAND_TLD_REGEX = """[a-z0-9-]*\.[a-z]{2,24}"""
    private val AD_LANDING_MARKER = Regex(
        """(?:[?&](?:landing_id|form_email|form_phone|trid|sub_?id[1-5]?|s[1-5])=|preroll)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * True when the request targets a known betting/casino brand or one of
     * its numeric clones (pin-up.world, 1xbet-es.com, melbet-123.com...).
     *
     * Provider embeds get their cosmetic adblock disabled on purpose (their
     * anti-adblock bait scripts would otherwise break the player), but casino
     * pop-unders are injected as full-page iframes/subframes that cover the
     * video. Those must stay blocked regardless of that mode.
     */
    fun isGamblingUrl(url: String): Boolean {
        return matchesGamblingTarget(url, GAMBLING_HOST_TOKENS, GAMBLING_HOST_SUFFIXES)
    }

    /** Hard block for the Pin-Up casino page and every Pin-Up clone. */
    fun isPinUpUrl(url: String): Boolean {
        return matchesGamblingTarget(url, PIN_UP_HOST_TOKENS, PIN_UP_HOST_SUFFIXES)
    }

    /**
     * True for a direct casino host or for a redirect/tracker URL that hides
     * one in its query, path or fragment (including double percent-encoding).
     * Pin-Up is always blocked; the rest follows the user's preference.
     */
    fun isGamblingBlocked(url: String, blockAllGambling: Boolean = true): Boolean {
        if (isPinUpUrl(url)) return true
        return blockAllGambling && isGamblingUrl(url)
    }

    private fun matchesGamblingTarget(
        url: String,
        tokens: List<String>,
        suffixes: Collection<String>
    ): Boolean {
        if (url.isBlank()) return false
        if (hostMatchesBrand(hostOf(url), tokens, suffixes)) return true
        // Ad redirects rarely point at the casino directly: the player loads
        // tracker.example/go?u=https%3A%2F%2Fpin-up.world%2F... and only the
        // tracker host reaches WebView. Inspect a few URL-decoding layers so
        // the hidden destination is blocked before the tracker can execute.
        for (variant in decodedVariants(url)) {
            if (containsWrappedBrand(variant, tokens, suffixes)) return true
        }
        return false
    }

    private fun hostOf(url: String): String = try {
        Uri.parse(url).host?.lowercase(Locale.ROOT).orEmpty()
    } catch (_: Exception) {
        ""
    }

    private fun hostMatchesBrand(
        host: String,
        tokens: List<String>,
        suffixes: Collection<String>
    ): Boolean {
        if (host.isBlank()) return false
        for (suffix in suffixes) {
            if (host == suffix || host.endsWith(".$suffix")) return true
        }
        for (token in tokens) {
            if (host.contains(token)) return true
        }
        return false
    }

    private fun decodedVariants(url: String): List<String> {
        val variants = ArrayList<String>(5)
        var value = url
        repeat(4) {
            variants.add(value)
            val decoded = try {
                Uri.decode(value)
            } catch (_: Exception) {
                value
            }
            if (decoded == value) return variants
            value = decoded
        }
        variants.add(value)
        return variants
    }

    private val EMBEDDED_URL = Regex(
        """(?i)(?:https?:)?//([^/\s?#"'<>]+)"""
    )

    private fun containsWrappedBrand(
        text: String,
        tokens: List<String>,
        suffixes: Collection<String>
    ): Boolean {
        val lower = text.replace('\\', '/').lowercase(Locale.ROOT)
        // Campaign landings rotate random domains and only reveal the casino
        // in a tracking value, e.g. .../gGL/?landing_id=3502&s3=pinup_preroll_...
        if (containsCampaignBrand(lower, tokens)) return true
        // Full URLs left in redirect parameters after percent-decoding.
        for (match in EMBEDDED_URL.findAll(lower)) {
            val authority = match.groupValues[1]
            val host = authority.substringAfterLast('@')
                .substringBefore(':')
                .trimEnd('.')
            if (hostMatchesBrand(host, tokens, suffixes)) return true
        }
        // Also catch bare destinations such as "u=pin-up.world/es-mx/casino"
        // or "next=//www.pin-up.world" without a scheme.
        val bareSuffixes = suffixes + tokens.filter { it.contains('.') }
        for (suffix in bareSuffixes) {
            if (containsBoundedDomain(lower, suffix)) return true
        }
        for (token in tokens) {
            if (token.contains('.')) continue
            val pattern = Regex(
                "(?<![a-z0-9-])" + Regex.escape(token) + BRAND_TLD_REGEX +
                    """(?=[:/?#&"'\s]|$)"""
            )
            if (pattern.containsMatchIn(lower)) return true
        }
        return false
    }

    private fun containsCampaignBrand(text: String, tokens: List<String>): Boolean {
        if (!AD_LANDING_MARKER.containsMatchIn(text)) return false
        for (token in tokens) {
            var at = text.indexOf(token)
            while (at >= 0) {
                val before = if (at == 0) '\u0000' else text[at - 1]
                val after = text.getOrNull(at + token.length) ?: '\u0000'
                if (!before.isLetterOrDigit() && !after.isLetterOrDigit()) return true
                at = text.indexOf(token, at + 1)
            }
        }
        return false
    }

    private fun containsBoundedDomain(text: String, domain: String): Boolean {
        var at = text.indexOf(domain)
        while (at >= 0) {
            val before = if (at == 0) '\u0000' else text[at - 1]
            val after = text.getOrNull(at + domain.length) ?: '\u0000'
            val beforeIsHostChar = before.isLetterOrDigit() || before == '-'
            val afterIsHostChar = after.isLetterOrDigit() || after == '-'
            if (!beforeIsHostChar && !afterIsHostChar) return true
            at = text.indexOf(domain, at + 1)
        }
        return false
    }

    fun isAdUrl(url: String, blockGamblingAds: Boolean = true): Boolean {
        if (url.isBlank()) return false
        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return false
        }

        // Pin-Up is a hard block; the other casino brands respect the toggle.
        // Check this before the host early-return: wrappers with an opaque or
        // missing host can still carry the casino destination in a parameter.
        if (isGamblingBlocked(url, blockGamblingAds)) return true
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        for (suffix in BLOCKED_HOST_SUFFIXES) {
            if (host == suffix || host.endsWith(".$suffix")) return true
        }
        if (AD_ANGLE_HOST.containsMatchIn(host)) return true

        val lowerUrl = url.lowercase(Locale.ROOT)
        for (keyword in BLOCKED_KEYWORDS) {
            if (lowerUrl.contains(keyword)) return true
        }
        return false
    }

    private fun jsStringList(values: Collection<String>): String =
        values.joinToString(prefix = "[", postfix = "]") { value ->
            "\"" + value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"") + "\""
        }

    /**
     * Runs at document-start in every frame. Network interception is the
     * first line of defence; this second one also removes creatives already
     * painted by an unknown ad/tracker domain, where the iframe/image URL
     * does not contain the casino host but the clickable anchor does. It is
     * deliberately passive (no window.open/alert overrides) so it does not
     * trip the anti-adblock probes that broke playback in earlier versions.
     *
     * Keep this script ES5-compatible: some TV boxes still use old WebViews.
     */
    fun gamblingGuardScript(
        blockAllGambling: Boolean = true,
        logFrames: Boolean = false
    ): String {
        val tokens = if (blockAllGambling) GAMBLING_HOST_TOKENS else PIN_UP_HOST_TOKENS
        val suffixes = if (blockAllGambling) {
            (GAMBLING_HOST_SUFFIXES + PIN_UP_HOST_SUFFIXES).distinct()
        } else {
            PIN_UP_HOST_SUFFIXES
        }
        val debugLog = if (logFrames) {
            "try { console.log('[BHFRAME] ' + location.href + ' | top=' + " +
                "(window.top === window)); } catch (e) {} " +
                "setTimeout(function(){ try { " +
                "var ov=document.getElementById('vast-preroll-overlay'); " +
                "var b=document.getElementById('pbtn'); " +
                "var m=document.getElementById('overlay-msg'); " +
                "console.log('[BHSTATE] ' + location.href + ' | videos=' + " +
                "document.querySelectorAll('video').length + ' | overlay=' + " +
                "(ov ? getComputedStyle(ov).display : 'none') + ' | pbtn=' + " +
                "(b ? getComputedStyle(b).visibility + '/' + b.className : 'none') + " +
                "' | msg=' + (m ? m.textContent : '') + ' | body=' + " +
                "(document.body ? document.body.className : '')); " +
                "} catch (e) {} }, 3500);"
        } else {
            ""
        }
        return GAMBLING_GUARD_TEMPLATE
            .replace("__BH_TOKENS__", jsStringList(tokens))
            .replace("__BH_SUFFIXES__", jsStringList(suffixes))
            .replace("__BH_DEBUG_LOG__", debugLog)
    }

    private val GAMBLING_GUARD_TEMPLATE = """
        (function() {
            if (window.__bloodersGamblingGuard) return;
            window.__bloodersGamblingGuard = true;
            __BH_DEBUG_LOG__

            var TOKENS = __BH_TOKENS__;
            var SUFFIXES = __BH_SUFFIXES__;
            var CAMPAIGN = /(?:[?&](?:landing_id|form_email|form_phone|trid|sub_?id[1-5]?|s[1-5])=|preroll)/i;
            var ATTRS = [
                'href', 'src', 'action', 'data-href', 'data-url',
                'data-redirect', 'data-target-url', 'style'
            ];

            function clean(value) {
                return String(value == null ? '' : value)
                    .replace(/\\/g, '/').toLowerCase();
            }

            function hostOf(raw) {
                var value = clean(raw);
                if (!value) return '';
                try {
                    var u = new URL(value, document.baseURI || location.href);
                    return String(u.hostname || '').toLowerCase().replace(/\.$/, '');
                } catch (e) {
                    var m = value.match(/^(?:[a-z][a-z0-9+.-]*:)?\/\/([^\/?#]+)/);
                    if (!m) return '';
                    var authority = m[1].substring(m[1].lastIndexOf('@') + 1);
                    if (authority.charAt(0) === '[') return '';
                    return authority.split(':')[0].replace(/\.$/, '');
                }
            }

            function hostMatches(host) {
                if (!host) return false;
                for (var i = 0; i < SUFFIXES.length; i++) {
                    var s = SUFFIXES[i];
                    var suffixAt = host.lastIndexOf('.' + s);
                    if (host === s ||
                        (suffixAt >= 0 && suffixAt === host.length - s.length - 1)) {
                        return true;
                    }
                }
                for (var j = 0; j < TOKENS.length; j++) {
                    if (host.indexOf(TOKENS[j]) >= 0) return true;
                }
                return false;
            }

            function boundedDomain(text, domain) {
                var at = text.indexOf(domain);
                while (at >= 0) {
                    var before = at === 0 ? '' : text.charAt(at - 1);
                    var after = text.charAt(at + domain.length);
                    if (!/[a-z0-9-]/.test(before) && !/[a-z0-9-]/.test(after)) {
                        return true;
                    }
                    at = text.indexOf(domain, at + 1);
                }
                return false;
            }

            function bareBrandHost(text) {
                for (var i = 0; i < SUFFIXES.length; i++) {
                    if (boundedDomain(text, SUFFIXES[i])) return true;
                }
                for (var j = 0; j < TOKENS.length; j++) {
                    var token = TOKENS[j];
                    if (token.indexOf('.') >= 0) {
                        if (boundedDomain(text, token)) return true;
                        continue;
                    }
                    var pos = text.indexOf(token);
                    while (pos >= 0) {
                        var before = pos === 0 ? '' : text.charAt(pos - 1);
                        var rest = text.substring(
                            pos + token.length, pos + token.length + 80
                        );
                        if (!/[a-z0-9-]/.test(before) &&
                            /^[a-z0-9-]*\.[a-z]{2,24}(?:[:/?#&"'\s]|$)/.test(rest)) {
                            return true;
                        }
                        pos = text.indexOf(token, pos + 1);
                    }
                }
                return false;
            }

            function bareBrandToken(text) {
                if (!CAMPAIGN.test(text)) return false;
                for (var i = 0; i < TOKENS.length; i++) {
                    var token = TOKENS[i];
                    var pos = text.indexOf(token);
                    while (pos >= 0) {
                        var before = pos === 0 ? '' : text.charAt(pos - 1);
                        var after = text.charAt(pos + token.length);
                        if (!/[a-z0-9]/.test(before) && !/[a-z0-9]/.test(after)) {
                            return true;
                        }
                        pos = text.indexOf(token, pos + 1);
                    }
                }
                return false;
            }

            function isGamblingTarget(raw) {
                if (!raw) return false;
                var value = String(raw);
                for (var pass = 0; pass < 4; pass++) {
                    var lower = clean(value);
                    if (hostMatches(hostOf(lower)) || bareBrandHost(lower) ||
                        bareBrandToken(lower)) return true;
                    var urls = lower.match(/(?:https?:)?\/\/[^\/\s?#"'<>]+/g) || [];
                    for (var i = 0; i < urls.length && i < 6; i++) {
                        var candidate = urls[i];
                        if (candidate.indexOf('//') === 0) candidate = 'https:' + candidate;
                        if (hostMatches(hostOf(candidate))) return true;
                    }
                    var next;
                    try { next = decodeURIComponent(value); } catch (e) { break; }
                    if (next === value) break;
                    value = next;
                }
                return false;
            }

            function hasVideo(el) {
                try {
                    return !!(el && el.querySelector && el.querySelector('video'));
                } catch (e) { return false; }
            }

            function isProtectedPlayer(el) {
                try {
                    if (!el || !el.closest) return false;
                    var tag = String(el.tagName || '').toLowerCase();
                    if (tag === 'video' || tag === 'source' || tag === 'track') return true;
                    // The provider's own VAST preroll/video container is not
                    // the casino landing. Its short video must stay alive so
                    // the provider can finish the preroll and start the movie.
                    return !!el.closest(
                        '#vast-preroll-overlay, #outstream-player, ' +
                        '.outstream-slot, #vpaid-container, #iarea'
                    );
                } catch (e) { return false; }
            }

            function removeFloatingAncestor(el) {
                var node = el;
                var vw = window.innerWidth ||
                    (document.documentElement && document.documentElement.clientWidth) || 1;
                var vh = window.innerHeight ||
                    (document.documentElement && document.documentElement.clientHeight) || 1;
                for (var depth = 0; depth < 6 && node && node.nodeType === 1; depth++) {
                    if (node === document.body || node === document.documentElement) break;
                    try {
                        var style = window.getComputedStyle(node);
                        var fixed = style.position === 'fixed';
                        var floating = fixed || style.position === 'absolute';
                        if (floating) {
                            var rect = node.getBoundingClientRect();
                            var zi = parseInt(style.zIndex, 10);
                            var above = isNaN(zi) ? fixed : zi >= 10;
                            var big = rect.width >= vw * 0.25 &&
                                rect.height >= vh * 0.15;
                            if (above && big && !hasVideo(node)) {
                                if (node.parentNode) node.parentNode.removeChild(node);
                                return true;
                            }
                        }
                    } catch (e) {}
                    node = node.parentNode;
                }
                return false;
            }

            function isAdNode(el) {
                try {
                    var tag = String(el.tagName || '').toLowerCase();
                    var id = String(el.id || '').toLowerCase();
                    var cls = typeof el.className === 'string' ?
                        el.className.toLowerCase() : '';
                    // AdAngle (Unlimplay's sticker/banner network) wraps every
                    // creative in <ins id="ins-..."> with adangle-* nodes.
                    if (tag === 'ins' && id.indexOf('ins-') === 0) return true;
                    if (id.indexOf('adangle-') === 0 ||
                        cls.indexOf('adangle') >= 0) return true;
                    var values = [
                        el.getAttribute ? el.getAttribute('src') : null,
                        el.getAttribute ? el.getAttribute('href') : null
                    ];
                    for (var i = 0; i < values.length; i++) {
                        var v = clean(values[i]);
                        if (!v) continue;
                        if (v.indexOf('gopupnet.com') >= 0 ||
                            v.indexOf('pinup_banner') >= 0 ||
                            v.indexOf('pinup_sticker') >= 0 ||
                            v.indexOf('pin-up_banner') >= 0 ||
                            v.indexOf('pin-up_sticker') >= 0) return true;
                    }
                } catch (e) {}
                return false;
            }

            function removeAdNode(el) {
                var node = el;
                var sticky = null;
                for (var depth = 0; depth < 10 && node && node.nodeType === 1; depth++) {
                    if (node === document.body || node === document.documentElement) break;
                    var tag = String(node.tagName || '').toLowerCase();
                    var id = String(node.id || '').toLowerCase();
                    var cls = typeof node.className === 'string' ?
                        node.className.toLowerCase() : '';
                    if (tag === 'ins' && id.indexOf('ins-') === 0) {
                        if (node.parentNode) node.parentNode.removeChild(node);
                        return true;
                    }
                    if (!sticky && cls.indexOf('adangle_stiker') >= 0) sticky = node;
                    node = node.parentNode;
                }
                var target = sticky || el;
                if (target && target.parentNode) {
                    target.parentNode.removeChild(target);
                    return true;
                }
                return false;
            }

            function purge(el) {
                if (!el || el.nodeType !== 1) return false;
                if (el === document.body || el === document.documentElement) return false;
                if (el.getAttribute &&
                    el.getAttribute('data-blooders-provider') === '1') return false;
                // Explicit ad-network nodes win over the broad #iarea guard:
                // the AdAngle sticker is injected inside the player area.
                if (isAdNode(el)) return removeAdNode(el);
                if (isProtectedPlayer(el)) return false;
                // Remove the overlay wrapper before detaching its child: once
                // the anchor/iframe is removed it no longer has a parent to
                // walk up to, leaving an empty casino overlay on screen.
                if (removeFloatingAncestor(el)) return true;
                var tag = String(el.tagName || '').toLowerCase();
                if (tag === 'iframe' || tag === 'frame' ||
                    tag === 'object' || tag === 'embed') {
                    if (el.parentNode) el.parentNode.removeChild(el);
                    return true;
                }
                if (tag === 'form') {
                    el.setAttribute('action', 'about:blank');
                    el.removeAttribute('target');
                }
                var holder = el;
                if (tag === 'img' || tag === 'source' ||
                    tag === 'video' || tag === 'picture') {
                    var linked = el.closest ? el.closest('a') : null;
                    holder = linked || el.parentNode || el;
                }
                if (holder && holder.nodeType === 1 && holder !== document.body &&
                    holder !== document.documentElement) {
                    var parent = holder.parentNode;
                    if (parent) parent.removeChild(holder);
                }
                return true;
            }

            function inspect(el) {
                if (!el || el.nodeType !== 1) return false;
                if (el === document.body || el === document.documentElement) return false;
                if (el.getAttribute &&
                    el.getAttribute('data-blooders-provider') === '1') return false;
                if (isAdNode(el)) return purge(el);
                if (isProtectedPlayer(el)) return false;
                for (var i = 0; i < ATTRS.length; i++) {
                    var value = el.getAttribute ? el.getAttribute(ATTRS[i]) : null;
                    if (value && isGamblingTarget(value)) return purge(el);
                }
                if (String(el.tagName || '').toLowerCase() === 'a') {
                    var prop = '';
                    try { prop = el.href || ''; } catch (e) {}
                    if (prop && isGamblingTarget(prop)) return purge(el);
                }
                return false;
            }

            function inspectTree(root) {
                if (!root || root.nodeType !== 1) return false;
                var removed = inspect(root);
                var nodes;
                try {
                    nodes = root.querySelectorAll(
                        'a[href], area[href], form[action], iframe[src], ' +
                        'frame[src], object[data], embed[src], img[src], ' +
                        '[data-href], [data-url], [data-redirect], [data-target-url], ' +
                        '[style*="pin-up" i], [style*="pinup" i], ' +
                        'ins[id], [id^="adangle-"], [class*="adangle"], ' +
                        'a[href*="gopupnet"], img[src*="pinup_"], img[src*="pin-up"]'
                    );
                } catch (e) { return removed; }
                var limit = Math.min(nodes.length, 500);
                for (var i = 0; i < limit; i++) {
                    if (inspect(nodes[i])) removed = true;
                }
                return removed;
            }

            var pending = [];
            var scheduled = false;
            function flush() {
                scheduled = false;
                var roots = pending;
                pending = [];
                for (var i = 0; i < roots.length; i++) inspectTree(roots[i]);
            }
            function queue(node) {
                if (!node || node.nodeType !== 1) return;
                if (pending.length > 80) pending.shift();
                pending.push(node);
                if (!scheduled) {
                    scheduled = true;
                    setTimeout(flush, 30);
                }
            }

            function installObserver() {
                if (!document.documentElement) {
                    setTimeout(installObserver, 10);
                    return;
                }
                try {
                    var observer = new MutationObserver(function(mutations) {
                        for (var i = 0; i < mutations.length && i < 120; i++) {
                            var m = mutations[i];
                            if (m.type === 'attributes') {
                                queue(m.target);
                            } else {
                                for (var j = 0; j < m.addedNodes.length; j++) {
                                    var added = m.addedNodes[j];
                                    if (added.nodeType === 1) queue(added);
                                }
                            }
                        }
                    });
                    observer.observe(document.documentElement, {
                        childList: true, subtree: true, attributes: true,
                        attributeFilter: ATTRS
                    });
                } catch (e) {}
            }

            function clickableTarget(event) {
                var node = event.target;
                while (node && node.nodeType === 1) {
                    var tag = String(node.tagName || '').toLowerCase();
                    if (tag === 'a' || tag === 'area' || tag === 'form') return node;
                    node = node.parentNode;
                }
                return null;
            }

            function blockCasinoClick(event) {
                var el = clickableTarget(event);
                if (!el) return;
                var values = [
                    el.getAttribute('href'), el.getAttribute('action'),
                    el.getAttribute('data-href'), el.getAttribute('data-url')
                ];
                try {
                    if (String(el.tagName || '').toLowerCase() === 'a') values.push(el.href);
                } catch (e) {}
                for (var i = 0; i < values.length; i++) {
                    if (values[i] && isGamblingTarget(values[i])) {
                        event.preventDefault();
                        event.stopImmediatePropagation();
                        if (event.stopPropagation) event.stopPropagation();
                        purge(el);
                        return;
                    }
                }
            }

            function removeChildFrame(source) {
                if (!source) return;
                var frames = document.querySelectorAll('iframe, frame');
                for (var i = 0; i < frames.length; i++) {
                    if (frames[i].contentWindow !== source) continue;
                    if (frames[i].getAttribute &&
                        frames[i].getAttribute('data-blooders-provider') === '1') return;
                    purge(frames[i]);
                    return;
                }
            }

            window.addEventListener('message', function(event) {
                if (event.data === '__bloodersGamblingFrame__') {
                    removeChildFrame(event.source);
                }
            }, false);

            var vanillaPrerollSeenAt = 0;
            function bypassStalledPreroll() {
                try {
                    var ov = document.getElementById('vast-preroll-overlay');
                    if (!ov || window.getComputedStyle(ov).display === 'none') {
                        vanillaPrerollSeenAt = 0;
                        return;
                    }
                    if (!vanillaPrerollSeenAt) {
                        vanillaPrerollSeenAt = Date.now();
                        return;
                    }
                    // Unlimplay's own VAST preroll can wait forever when its
                    // casino tag is blocked. Its page exposes _vastStop() to
                    // close that overlay without a callback; use it instead
                    // of leaving the user on "Cargando anuncio...".
                    var pbtn = document.getElementById('pbtn');
                    var serversReady = pbtn &&
                        !pbtn.classList.contains('pending') &&
                        !pbtn.classList.contains('offline');
                    if (serversReady && Date.now() - vanillaPrerollSeenAt >= 1400 &&
                        typeof window._vastStop === 'function') {
                        var playerEl = document.getElementById('player');
                        var playerVisible = !!(playerEl &&
                            window.getComputedStyle(playerEl).display !== 'none');
                        vanillaPrerollSeenAt = 0;
                        try { window._vastStop(); } catch (e) {}
                        // _vastStop only closes the ad overlay; on the first
                        // launch the provider still needs buildPlayer().
                        if (!playerVisible &&
                            typeof window.buildPlayer === 'function') {
                            try { window.buildPlayer(); } catch (e) {}
                        }
                    }
                } catch (e) {}
            }

            function reportSelfIfGambling() {
                if (window.__bloodersGamblingSelfReported) return;
                var href = '';
                try { href = String(location.href || ''); } catch (e) {}
                if (!href || !isGamblingTarget(href)) return;
                window.__bloodersGamblingSelfReported = true;
                // A redirect (HTTP 302/JS) is not reported to
                // shouldInterceptRequest for its final URL. This frame knows
                // its real URL: blank itself, then ask the parent to remove
                // its iframe, or ask Android to restore the player when this
                // is the top-level document.
                try { window.stop(); } catch (e) {}
                try {
                    if (document.documentElement) {
                        document.documentElement.style.display = 'none';
                    }
                } catch (e) {}
                if (window.top === window) {
                    try {
                        if (window.BloodersShield &&
                            window.BloodersShield.reportGamblingFrame) {
                            window.BloodersShield.reportGamblingFrame(href);
                        }
                    } catch (e) {}
                } else {
                    var notify = function() {
                        try {
                            window.parent.postMessage('__bloodersGamblingFrame__', '*');
                        } catch (e) {}
                    };
                    notify();
                    setTimeout(notify, 150);
                    setTimeout(notify, 600);
                }
            }

            function sweep() {
                reportSelfIfGambling();
                bypassStalledPreroll();
                if (document.documentElement) inspectTree(document.documentElement);
            }

            installObserver();
            setTimeout(function() {
                if (document.getElementById('vast-preroll-overlay')) {
                    setInterval(bypassStalledPreroll, 500);
                }
            }, 900);
            reportSelfIfGambling();
            setTimeout(reportSelfIfGambling, 80);
            setTimeout(reportSelfIfGambling, 500);
            sweep();
            document.addEventListener('DOMContentLoaded', sweep, true);
            window.addEventListener('load', sweep, true);
            var events = ['click', 'auxclick', 'mousedown', 'touchstart', 'submit'];
            for (var e = 0; e < events.length; e++) {
                document.addEventListener(events[e], blockCasinoClick, true);
            }
            setInterval(sweep, 2500);
        })();
    """.trimIndent()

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
        .adangle_stiker, [id^="adangle-"], [class*="adangle"], ins[id^="ins-"],
        a[href*="gopupnet.com"], img[src*="gopupnet"], img[src*="pinup_banner"],
        img[src*="pinup_sticker"], img[src*="pin-up_"], iframe[src*="agl003"],
        iframe[src*="gopupnet"],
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
