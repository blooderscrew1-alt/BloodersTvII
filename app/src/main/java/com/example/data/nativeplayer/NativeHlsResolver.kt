package com.example.data.nativeplayer

import com.example.data.network.HttpClients
import com.example.data.player.FourKGate
import com.example.data.player.PlaybackTuning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI

/**
 * Resolves the direct HLS URL for providers that expose it in their embed
 * page. Used when the user selects native playback for a source: if a direct
 * stream cannot be found the caller falls back to the WebView embed.
 */
object NativeHlsResolver {

    data class DirectStream(
        val url: String,
        val referer: String,
        val userAgent: String
    )

    private const val UA =
        "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/66.0.3359.158 Mobile Safari/537.36"

    const val LABEL_DIRECT = "direct"
    const val LABEL_QUALITY = "quality"
    const val LABEL_MASTER = "master"

    private val M3U8_URL = Regex(
        """https?://[^\s"'<>\\]+?\.m3u8(?:[^\s"'<>\\]*)""",
        RegexOption.IGNORE_CASE
    )
    private val QUOTED_M3U8 = Regex(
        """["']([^"']+?\.m3u8[^"']*)["']""",
        RegexOption.IGNORE_CASE
    )
    private val CONFIG_URL = Regex(
        """(?i)(?:file|src|url|source|hls|playback_url|stream_url|embed_url|play)\s*["']?\s*[:=]\s*["']([^"']+?\.m3u8[^"']*)["']"""
    )
    private val HTTP_URL = Regex("""https?://[^\s"'<>\\]+""", RegexOption.IGNORE_CASE)
    private val PELIX_CONFIG = Regex(
        """(?s)(?:window\.)?PELIX_CONFIG\s*=\s*(\{.*?\})\s*(?:;|</script>)"""
    )
    private val TUKI_DATA_CONFIG = Regex(
        """(?s)data-config="([^"]+)\""""
    )

    fun supports(url: String): Boolean {
        val host = hostOf(url)
        val path = runCatching { URI(url).path.orEmpty() }.getOrDefault("")
        return host.endsWith("tukiplay.com") && path.startsWith("/embed/") ||
            host.endsWith("vimeus.com") ||
            host.endsWith("vimeus.net")
    }

    /**
     * All playable direct streams for the given provider page, in playback
     * order. The native player receives the whole list so it can switch to the
     * next server/link automatically if the first one stops working.
     */
    suspend fun resolveAll(
        pageUrl: String,
        limits: PlaybackTuning.VideoLimits? = null
    ): List<NativeStreamCandidate> = withContext(Dispatchers.IO) {
        try {
            val referer = pageUrl.substringBefore("/e/").trimEnd('/') + "/"
            val html = get(pageUrl, pageUrl) ?: return@withContext emptyList()
            val host = hostOf(pageUrl)
            val isTuki = host.endsWith("tukiplay.com")
            if (isTuki) {
                // TukiPlay resolves to its own candidates because each link
                // needs its own session cookie / origin headers (see
                // resolveTukiLinks). Probing those URLs without the cookie
                // yields links ExoPlayer cannot open.
                return@withContext tukiCandidates(html, pageUrl, limits, referer)
            }
            val streams = when {
                host.endsWith("vimeus.com") || host.endsWith("vimeus.net") ->
                    resolveVimeusFromHtml(html, pageUrl, limits)?.let { listOf(it) }.orEmpty()
                else -> resolveFromHtml(html, pageUrl, pageUrl, limits)?.let { listOf(it) }.orEmpty()
            }
            val cleaned = streams
                .map { it.trim() }
                .filter { it.startsWith("http", true) }
                .distinct()
            // Read every master playlist concurrently so several links do not
            // add up their round trips before the player can start.
            val payloadIs4k = FourKGate.textAdvertises4k(html)
            val ladders = coroutineScope {
                cleaned.map { raw -> async { raw to analyzeLadder(raw, pageUrl) } }
                    .awaitAll()
                    .toMap()
            }
            val candidates = mutableListOf<NativeStreamCandidate>()
            for ((rawIndex, raw) in cleaned.withIndex()) {
                // Offer every rendition of the master from highest to lowest,
                // then the master itself as last resort. The player starts at
                // the maximum quality, but can step down quickly if the device
                // or connection cannot sustain it instead of looping forever.
                val ladder = ladders[raw]
                val playable = ladder?.playableVariants.orEmpty()
                val serverId = "stream:$rawIndex:$raw"
                val serverName = streamServerName(raw, rawIndex, cleaned.size)
                if (playable.isNotEmpty()) {
                    for (variant in playable) {
                        candidates += NativeStreamCandidate(
                            variant.url,
                            referer,
                            UA,
                            LABEL_QUALITY,
                            is4k = PlaybackTuning.is4kVideo(variant.width, variant.height) ||
                                FourKGate.labelIndicates4k(variant.url) || payloadIs4k,
                            serverId = serverId,
                            serverName = serverName
                        )
                    }
                    candidates += NativeStreamCandidate(
                        raw, referer, UA, LABEL_MASTER,
                        is4k = ladder?.offers4k == true || payloadIs4k,
                        serverId = serverId,
                        serverName = serverName
                    )
                } else {
                    candidates += NativeStreamCandidate(
                        raw, referer, UA, LABEL_DIRECT,
                        is4k = ladder?.offers4k == true || payloadIs4k ||
                            FourKGate.labelIndicates4k(raw),
                        serverId = serverId,
                        serverName = serverName
                    )
                }
            }
            candidates.distinctBy { it.url }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun resolve(
        pageUrl: String,
        limits: PlaybackTuning.VideoLimits? = null
    ): String? = resolveAll(pageUrl, limits).firstOrNull()?.url

    /**
     * Direct playback for the additional TMDB embed sources. Every provider
     * first tries generic HLS extraction; TukiPlay additionally understands
     * its PELIX_CONFIG server list. An empty list means the caller should use
     * the embed player.
     */
    suspend fun resolveTmdbEmbedAll(
        pageUrl: String,
        referer: String,
        limits: PlaybackTuning.VideoLimits? = null
    ): List<NativeStreamCandidate> = withContext(Dispatchers.IO) {
        try {
            val html = get(pageUrl, referer) ?: return@withContext emptyList()
            val host = hostOf(pageUrl)
            if (host.endsWith("tukiplay.com")) {
                return@withContext tukiCandidates(html, pageUrl, limits, referer)
            }
            val streams = when {
                host.endsWith("vimeus.com") || host.endsWith("vimeus.net") ->
                    resolveVimeusFromHtml(html, pageUrl, limits)
                        ?.let { listOf(it) }
                        .orEmpty()
                else -> resolveFromHtml(html, pageUrl, referer, limits)
                    ?.let { listOf(it) }
                    .orEmpty()
            }
            val cleaned = streams
                .map { it.trim() }
                .filter { it.startsWith("http", true) }
                .distinct()
            val payloadIs4k = FourKGate.textAdvertises4k(html)
            val ladders = coroutineScope {
                cleaned.map { raw -> async { raw to analyzeLadder(raw, referer) } }
                    .awaitAll()
                    .toMap()
            }
            val candidates = mutableListOf<NativeStreamCandidate>()
            for ((rawIndex, raw) in cleaned.withIndex()) {
                val ladder = ladders[raw]
                val playable = ladder?.playableVariants.orEmpty()
                val serverId = "stream:$rawIndex:$raw"
                val serverName = streamServerName(raw, rawIndex, cleaned.size)
                if (playable.isNotEmpty()) {
                    for (variant in playable) {
                        candidates += NativeStreamCandidate(
                            variant.url,
                            referer,
                            UA,
                            LABEL_QUALITY,
                            is4k = PlaybackTuning.is4kVideo(variant.width, variant.height) ||
                                FourKGate.labelIndicates4k(variant.url) || payloadIs4k,
                            serverId = serverId,
                            serverName = serverName
                        )
                    }
                    candidates += NativeStreamCandidate(
                        raw, referer, UA, LABEL_MASTER,
                        is4k = ladder?.offers4k == true || payloadIs4k,
                        serverId = serverId,
                        serverName = serverName
                    )
                } else {
                    candidates += NativeStreamCandidate(
                        raw, referer, UA, LABEL_DIRECT,
                        is4k = ladder?.offers4k == true || payloadIs4k ||
                            FourKGate.labelIndicates4k(raw),
                        serverId = serverId,
                        serverName = serverName
                    )
                }
            }
            candidates.distinctBy { it.url }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun resolveTmdbEmbed(
        pageUrl: String,
        referer: String,
        limits: PlaybackTuning.VideoLimits? = null
    ): DirectStream? = resolveTmdbEmbedAll(pageUrl, referer, limits).firstOrNull()?.let {
        DirectStream(it.url, it.referer, it.userAgent)
    }

    /**
     * Extracts a playable HLS URL from an embed page, a JSON config, or a
     * master playlist. When [limits] is supplied the highest variant that fits
     * the device is selected (for example 1080p on a TV box without a 4K
     * decoder); if every variant exceeds the limits the least demanding one is
     * used so playback still starts. With `null` limits the old "highest
     * bandwidth" behavior is kept for backwards compatibility.
     */
    fun extractBestVariantFromText(
        payload: String,
        baseUrl: String,
        limits: PlaybackTuning.VideoLimits? = null
    ): String? {
        if (payload.isBlank()) return null
        val text = normalizeText(payload)
        if (text.contains("#EXT-X-STREAM-INF", true) || text.contains("#EXTM3U", true)) {
            // Masters with a separate audio rendition must be played through
            // the master URL: a concrete video variant has no audio tracks.
            if (hasSeparateAudio(text) && baseUrl.contains(".m3u8", true)) {
                return baseUrl
            }
            parseMasterPlaylist(text, baseUrl, limits)?.let { return it }
        }
        val candidates = mutableListOf<String>()
        M3U8_URL.findAll(text).forEach { candidates += normalizeUrl(it.value) }
        CONFIG_URL.findAll(text).forEach { candidates += resolveUrl(it.groupValues[1], baseUrl) }
        QUOTED_M3U8.findAll(text).forEach { candidates += resolveUrl(it.groupValues[1], baseUrl) }
        return candidates
            .map { normalizeUrl(it) }
            .filter { it.startsWith("http", true) && it.contains(".m3u8", true) }
            .distinct()
            .firstOrNull()
    }

    /**
     * If [url] is a master HLS playlist, returns the concrete variant URL that
     * fits the limits; otherwise returns the URL unchanged. Fixing the
     * rendition avoids adaptive resolution switches that leave green/corrupted
     * frames on hardware decoders.
     */
    internal fun preferConcreteVariant(
        url: String,
        referer: String,
        limits: PlaybackTuning.VideoLimits?
    ): String {
        if (!url.contains(".m3u8", true)) return url
        val fetched = runCatching { getWithFinalUrl(url, referer) }.getOrNull() ?: return url
        val (playlist, finalUrl) = fetched
        if (!playlist.contains("#EXT-X-STREAM-INF", true)) return url
        // A concrete video variant of a master with a separate audio rendition
        // would play silently. Keep the master so ExoPlayer can load its audio.
        if (hasSeparateAudio(playlist)) return url
        // Relative rendition paths must be resolved against the URL after
        // redirects, otherwise the resulting variant URL does not exist.
        return parseMasterPlaylist(playlist, finalUrl, limits) ?: url
    }

    /**
     * Every rendition advertised by a master playlist, ordered from highest
     * quality to lowest (resolution first, then bandwidth). Unlike
     * [variantLadder] the list is kept even when the master has a separate
     * audio rendition, so the caller can still tell that the stream offers 4K
     * and warn before playing it.
     */
    internal data class LadderInfo(
        val variants: List<Variant>,
        val separateAudio: Boolean
    ) {
        val offers4k: Boolean
            get() = variants.any { PlaybackTuning.is4kVideo(it.width, it.height) }

        /**
         * Fixed video renditions drop the separate audio track of the master
         * (the variant playlist only carries video segments). In that case the
         * caller must play the master URL to keep the audio.
         */
        val playableVariants: List<Variant>
            get() = if (separateAudio) emptyList() else variants
    }

    internal fun analyzeLadder(url: String, referer: String): LadderInfo? {
        if (!url.contains(".m3u8", true)) return null
        val fetched = runCatching { getWithFinalUrl(url, referer) }.getOrNull() ?: return null
        val (playlist, finalUrl) = fetched
        if (!playlist.contains("#EXT-X-STREAM-INF", true)) return null
        val variants = parseVariants(playlist, finalUrl)
            .sortedWith(
                compareByDescending<Variant> { it.width.toLong() * it.height.toLong() }
                    .thenByDescending { it.bandwidth }
            )
        if (variants.isEmpty()) return null
        return LadderInfo(
            variants = variants,
            separateAudio = hasSeparateAudio(playlist)
        )
    }

    /**
     * Concrete rendition URLs of a master playlist, highest quality first.
     * Empty when [url] is not a readable master or it needs the master itself
     * to keep its separate audio track.
     */
    internal fun variantLadder(url: String, referer: String): List<String> =
        analyzeLadder(url, referer)
            ?.playableVariants
            ?.map { it.url }
            ?.distinct()
            .orEmpty()

    /**
     * Returns the body plus the final URL after redirects, used to resolve
     * relative variant paths inside master playlists.
     */
    private fun getWithFinalUrl(url: String, referer: String): Pair<String, String>? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Accept", "application/vnd.apple.mpegurl,application/x-mpegURL,*/*")
            .get()
            .build()
        return try {
            HttpClients.api.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.bytes() ?: return null
                if (body.size > 4 * 1024 * 1024) return null
                body.toString(Charsets.UTF_8) to response.request.url.toString()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveFromHtml(
        html: String,
        baseUrl: String,
        referer: String,
        limits: PlaybackTuning.VideoLimits?
    ): String? {
        val text = normalizeText(html)
        extractBestVariantFromText(text, baseUrl, limits)?.let { return it }
        // Some providers return an intermediate player page that renders the
        // stream config only after a second request.
        for (url in intermediateUrls(text, baseUrl)) {
            val child = get(url, referer) ?: continue
            extractBestVariantFromText(child, url, limits)?.let { return it }
        }
        return null
    }

    private fun intermediateUrls(text: String, baseUrl: String): List<String> {
        val baseHost = hostOf(baseUrl)
        return HTTP_URL.findAll(text)
            .map { normalizeUrl(it.value) }
            .filter { url ->
                hostOf(url).equals(baseHost, true) &&
                    !url.contains(".m3u8", true) &&
                    !url.contains(".jpg", true) &&
                    !url.contains(".png", true) &&
                    !url.contains(".css", true) &&
                    !url.contains(".js", true) &&
                    (url.contains("embed", true) || url.contains("player", true) ||
                        url.contains("play", true) || url.contains("watch", true) ||
                        url.contains(".php", true) || url.contains(".html", true))
            }
            .distinct()
            .take(3)
            .toList()
    }

    /**
     * One resolved TukiPlay stream plus the exact headers/cookie the page's
     * own player uses for it. The proxy URL only answers with the PHPSESSID
     * cookie set by /edge-data; the direct CDN master only answers with the
     * Referer/Origin/User-Agent that the clean-player page hands over.
     */
    internal data class ResolvedLink(
        val url: String,
        val referer: String,
        val userAgent: String,
        val cookie: String = ""
    )

    /** Cookie-bearing client kept alive between /edge-data and clean-player. */
    private class TukiSession(
        val client: OkHttpClient,
        val cookie: String
    )

    /**
     * TukiPlay Clean Player (PelixPlay) flow:
     *  1. PELIX_CONFIG gives the page token and the preferred server link.
     *  2. POST /edge-data with that link/token sets the PHPSESSID cookie and
     *     returns the session-protected proxy (stream_url) plus a CDN master.
     *  3. The returned clean-player URL is opened with the same cookie jar to
     *     read its data-config: fresh `src` (CDN), `cleanUrl` (proxy) and the
     *     headers (Referer/Origin/User-Agent) required by the CDN.
     * Every resulting URL becomes a candidate with its own headers/cookie so
     * ExoPlayer can play it natively and fail over to the next one.
     */
    /**
     * One server listed in TukiPlay's PELIX_CONFIG (`langs -> <idioma> ->
     * servers[]`). The native player uses [displayName] in its server selector.
     */
    internal data class TukiServerEntry(
        val languageKey: String,
        val languageLabel: String,
        val name: String,
        val json: JSONObject,
        val isVimeos: Boolean,
        val score: Long
    ) {
        val id: String get() = "tuki:${languageKey.lowercase()}:$name"
        val displayName: String
            get() = if (languageLabel.isBlank()) name else "$languageLabel · $name"
    }

    private const val MAX_TUKI_SERVERS = 5
    /** Extra wait after the preferred server answered for its alternatives. */
    private const val TUKI_EXTRA_SERVERS_GRACE_MS = 1_500L

    /** Readable server name for generic resolvers (Vimeus, TMDB embeds...). */
    private fun streamServerName(raw: String, index: Int, total: Int): String {
        val host = hostOf(raw).ifBlank { "Servidor ${index + 1}" }
        return if (total <= 1) host else "Opción ${index + 1} · $host"
    }

    /**
     * Every TukiPlay server offered by the embed page, in playback priority
     * order: Latino/ES first, non-Vimeos live servers before Vimeos mirrors and
     * the most popular/picked server first inside each group. The first entry
     * is the same server the old pickTukiServer() chose, so startup playback
     * does not change.
     */
    internal fun tukiServerEntries(config: JSONObject): List<TukiServerEntry> {
        val langs = config.optJSONObject("langs") ?: return emptyList()
        val langKeys = mutableListOf<String>()
        val allKeys = langs.keys()
        while (allKeys.hasNext()) langKeys.add(allKeys.next())
        val orderedLangs = langKeys.sortedBy { if (it.isLatinoKey()) 0 else 1 }
        val entries = mutableListOf<TukiServerEntry>()
        for (langKey in orderedLangs) {
            val lang = langs.optJSONObject(langKey) ?: continue
            val servers = lang.optJSONArray("servers") ?: continue
            for (i in 0 until servers.length()) {
                val server = servers.optJSONObject(i) ?: continue
                if (server.optString("link").isBlank() && server.optString("play").isBlank()) continue
                val rawName = server.optString("server").trim().ifBlank { "Servidor ${i + 1}" }
                val score = server.optLong("popular", 0L) + server.optLong("picks", 0L) * 1_000_000L
                entries += TukiServerEntry(
                    languageKey = langKey,
                    languageLabel = tukiLanguageLabel(langKey),
                    name = rawName,
                    json = server,
                    isVimeos = rawName.contains("vimeos", ignoreCase = true),
                    score = score
                )
            }
        }
        return entries.sortedWith(
            compareBy<TukiServerEntry> { if (it.languageKey.isLatinoKey()) 0 else 1 }
                .thenBy { if (it.isVimeos) 1 else 0 }
                .thenByDescending { it.score }
        )
    }

    private fun tukiLanguageLabel(key: String): String {
        val k = key.trim().lowercase()
        return when {
            k.startsWith("lat") -> "Latino"
            k.contains("espa") || k == "es" || k == "esp" || k == "esmx" || k == "es-mx" || k == "mx" ->
                "Español"
            k.startsWith("sub") -> "Subtitulado"
            k.startsWith("ing") || k == "en" -> "Inglés"
            k.isBlank() -> ""
            else -> key.trim().replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(java.util.Locale.ROOT) else it.toString()
            }
        }
    }

    private suspend fun tukiCandidates(
        html: String,
        pageUrl: String,
        limits: PlaybackTuning.VideoLimits?,
        fallbackReferer: String
    ): List<NativeStreamCandidate> {
        val payloadIs4k = FourKGate.textAdvertises4k(html)
        // TukiPlay only accepts its own origin as Referer; never send a deep
        // page URL as Referer to the proxy/CDN.
        val origin = runCatching {
            URI(pageUrl).let { "${it.scheme}://${it.host}/" }
        }.getOrDefault("https://tukiplay.com/")
        val safeReferer = if (fallbackReferer.startsWith(origin, ignoreCase = true)) {
            fallbackReferer
        } else {
            origin
        }
        val text = normalizeText(html)
        val config = PELIX_CONFIG.find(text)?.groupValues?.getOrNull(1)
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
        val entries = config?.let { tukiServerEntries(it) }.orEmpty()
        val linksWithServers = mutableListOf<Pair<ResolvedLink, TukiServerEntry?>>()

        if (config != null && entries.isNotEmpty()) {
            val picked = entries.take(MAX_TUKI_SERVERS)
            // Preferred server (the old pickTukiServer pick) drives startup;
            // the other TukiPlay servers resolve at the same time and get a
            // short grace window so a slow mirror cannot delay playback. A
            // separate scope keeps a blocked HTTP call from holding the launch.
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val jobs = picked.map { entry ->
                    scope.async {
                        val links = runCatching {
                            resolveTukiServerLinks(
                                html = html,
                                text = text,
                                config = config,
                                server = entry.json,
                                pageUrl = pageUrl,
                                limits = limits,
                                fallbackReferer = safeReferer,
                                tryModern = true,
                                allowFallback = false
                            )
                        }.getOrDefault(emptyList())
                        entry to links
                    }
                }
                val preferred = jobs.first().await()
                val others = if (jobs.size > 1) {
                    withTimeoutOrNull(TUKI_EXTRA_SERVERS_GRACE_MS) {
                        jobs.drop(1).awaitAll()
                    }.orEmpty()
                } else {
                    emptyList()
                }
                for ((entry, links) in listOf(preferred) + others) {
                    for (link in links) linksWithServers += link to entry
                }
                jobs.forEach { it.cancel() }
            } finally {
                scope.cancel()
            }
            if (linksWithServers.isEmpty()) {
                // The modern flow failed for every server: fall back once to
                // generic extraction / legacy play pages.
                val fallback = runCatching {
                    resolveTukiServerLinks(
                        html = html,
                        text = text,
                        config = config,
                        server = picked.first().json,
                        pageUrl = pageUrl,
                        limits = limits,
                        fallbackReferer = safeReferer,
                        tryModern = false,
                        allowFallback = true
                    )
                }.getOrDefault(emptyList())
                linksWithServers += fallback.map { it to null }
            }
        } else {
            val fallback = runCatching {
                resolveTukiServerLinks(
                    html = html,
                    text = text,
                    config = config,
                    server = null,
                    pageUrl = pageUrl,
                    limits = limits,
                    fallbackReferer = safeReferer,
                    tryModern = true,
                    allowFallback = true
                )
            }.getOrDefault(emptyList())
            linksWithServers += fallback.map { it to null }
        }

        return linksWithServers
            .filter { (link, _) -> link.url.startsWith("http", true) }
            .distinctBy { (link, _) -> link.url }
            .mapIndexed { index, (link, entry) ->
                val host = hostOf(link.url)
                val serverId = entry?.id ?: "tuki:link:$index:$host"
                val serverName = entry?.displayName ?: buildString {
                    append("Opción ${index + 1}")
                    if (host.isNotBlank()) append(" · ").append(host)
                }
                NativeStreamCandidate(
                    url = link.url,
                    referer = link.referer.ifBlank { safeReferer },
                    userAgent = link.userAgent.ifBlank { UA },
                    label = LABEL_DIRECT,
                    is4k = payloadIs4k || FourKGate.labelIndicates4k(link.url),
                    cookie = link.cookie,
                    exactHeaders = true,
                    serverId = serverId,
                    serverName = serverName
                )
            }
    }

    private suspend fun resolveTukiServerLinks(
        html: String,
        text: String,
        config: JSONObject?,
        server: JSONObject?,
        pageUrl: String,
        limits: PlaybackTuning.VideoLimits?,
        fallbackReferer: String,
        tryModern: Boolean,
        allowFallback: Boolean
    ): List<ResolvedLink> {
        // NOTE: the PELIX_CONFIG embeds the raw CDN master of the picked server
        // (stream_url / live). Extracting that URL with a generic regex used to
        // short-circuit the whole flow and hand ExoPlayer a link without the
        // Referer/Origin the CDN requires, so TukiPlay never played. The site's
        // own flow must run first and the generic extraction stays as the last
        // resort only.
        if (tryModern && config != null) {
            val token = config.optJSONObject("token")
            val base = runCatching {
                URI(pageUrl).let { "${it.scheme}://${it.host}" }
            }.getOrDefault("https://tukiplay.com")
            val originReferer = base + "/"
            val picked = server
            val extraDirect = listOfNotNull(
                picked?.optString("stream_url")?.trim()?.takeIf { it.startsWith("http", true) },
                picked?.optString("live")?.trim()?.takeIf { it.contains(".m3u8", true) }
            )

            // 1. The real flow of the site: token + server link -> POST
            //    /edge-data (sets PHPSESSID) -> clean-player page (fresh src /
            //    cleanUrl and the headers required by the CDN).
            val edgeResult = resolveTukiEdgeData(config, token, base, picked)
            if (edgeResult != null) {
                val (edge, session) = edgeResult
                val cleanPage = edge.optString("url").trim()
                val cleanHtml = if (cleanPage.startsWith("http", true)) {
                    get(cleanPage, originReferer, session.client)
                } else {
                    null
                }
                val links = buildTukiLinks(
                    cleanHtml = cleanHtml,
                    edge = edge,
                    cookie = session.cookie,
                    originReferer = originReferer,
                    extraDirect = extraDirect
                )
                if (links.isNotEmpty()) return links
            }

            // 2. /edge-data did not answer: read the clean-player page of the
            //    chosen server directly (the URL the page would redirect to).
            val directPlay = picked?.optString("play").orEmpty().trim()
            if (directPlay.startsWith("http", true)) {
                val cleanHtml = get(directPlay, originReferer, HttpClients.api)
                val links = buildTukiLinks(
                    cleanHtml = cleanHtml,
                    edge = null,
                    cookie = "",
                    originReferer = originReferer,
                    extraDirect = extraDirect
                )
                if (links.isNotEmpty()) return links
            }
        }
        if (!allowFallback) return emptyList()

        // 3. Last resort: a plain m3u8 in the payload or the legacy play pages.
        extractBestVariantFromText(text, pageUrl, limits)?.let {
            return listOf(ResolvedLink(it, fallbackReferer, UA))
        }
        if (config == null) return emptyList()
        return legacyTukiFallbackCandidates(html, config, pageUrl, limits)
            .map { ResolvedLink(it, fallbackReferer, UA) }
    }

    /** POST /edge-data and return its JSON plus the session cookie client. */
    private fun resolveTukiEdgeData(
        config: JSONObject,
        token: JSONObject?,
        base: String,
        pick: JSONObject?
    ): Pair<JSONObject, TukiSession>? {
        val validtime = token?.optString("validtime").orEmpty()
        val tokenValue = token?.optString("token").orEmpty()
        if (validtime.isBlank() || tokenValue.isBlank()) return null
        val edgePath = config.optString("edge").ifBlank { "/edge-data" }

        val link = pick?.optString("link").orEmpty().trim()
        if (link.isBlank()) return null

        return postEdge(base + edgePath, link, validtime, tokenValue)
    }

    /**
     * Pure builder of the TukiPlay playback candidates, in playback order:
     *  1. Proxy (cleanUrl from the clean player, or stream_url from /edge-data)
     *     with the PHPSESSID cookie set by /edge-data. This is the link the
     *     site's own player uses first (useProxyFirst).
     *  2. Fresh CDN master `src` from the clean-player data-config, carrying
     *     the Referer/Origin/User-Agent that data-config requires.
     *  3. Raw CDN master returned by /edge-data (cdn_url), then any extra
     *     direct master from PELIX_CONFIG (stream_url, live), with the same
     *     headers, as failover.
     */
    internal fun buildTukiLinks(
        cleanHtml: String?,
        edge: JSONObject?,
        cookie: String,
        originReferer: String,
        extraDirect: List<String> = emptyList()
    ): List<ResolvedLink> {
        val links = mutableListOf<ResolvedLink>()
        val cleanConfig = cleanHtml?.let { extractTukiDataConfig(it) }
        val headerObj = cleanConfig?.optJSONObject("headers")
        val directReferer = headerString(headerObj, "Referer", "referer", "Referrer")
            .ifBlank { originReferer }
        val directUa = headerString(
            headerObj,
            "User-Agent",
            "user-agent",
            "userAgent",
            "User_Agent"
        ).ifBlank { UA }
        val proxy = cleanConfig?.optString("cleanUrl").orEmpty().trim()
            .ifBlank { edge?.optString("stream").orEmpty().trim() }
        if (proxy.startsWith("http", true)) {
            links += ResolvedLink(normalizeUrl(proxy), originReferer, UA, cookie)
        }
        val src = cleanConfig?.optString("src").orEmpty().trim()
        if (src.startsWith("http", true)) {
            links += ResolvedLink(normalizeUrl(src), directReferer, directUa)
        }
        val directMasters = buildList {
            edge?.optString("cdn").orEmpty().trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            addAll(extraDirect)
        }
        for (raw in directMasters) {
            val url = normalizeUrl(raw)
            if (url.startsWith("http", true)) {
                links += ResolvedLink(url, directReferer, directUa)
            }
        }
        return links.distinctBy { it.url }
    }

    /**
     * Reads a header value from the clean-player `headers` object ignoring the
     * key case: some mirrors send `referer`/`user-agent` in lowercase, which
     * earlier made the native player use the fallback headers and get a 403
     * from the CDN.
     */
    private fun headerString(headers: JSONObject?, vararg keys: String): String {
        if (headers == null) return ""
        for (key in keys) {
            val value = headers.optString(key).trim()
            if (value.isNotBlank() && value != "null") return value
        }
        val wanted = keys.map { it.lowercase().replace("_", "-") }.toSet()
        val names = headers.keys()
        while (names.hasNext()) {
            val name = names.next()
            if (name.lowercase().replace("_", "-") in wanted) {
                val value = headers.optString(name).trim()
                if (value.isNotBlank() && value != "null") return value
            }
        }
        return ""
    }

    /** Parses `data-config="..."` (JSON encoded with HTML entities) of a clean-player page. */
    internal fun extractTukiDataConfig(html: String): JSONObject? {
        val raw = TUKI_DATA_CONFIG.find(html)?.groupValues?.getOrNull(1) ?: return null
        val decoded = raw
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("\\/", "/")
        return runCatching { JSONObject(decoded) }.getOrNull()
    }

    private fun String.isLatinoKey(): Boolean {
        val k = trim().lowercase()
        return k == "latino" || k == "lat" || k == "esmx" || k == "es-mx" || k == "mx" ||
            k == "es" || k == "esp" || k == "espanol"
    }

    private fun postEdge(
        edgeUrl: String,
        link: String,
        validtime: String,
        token: String
    ): Pair<JSONObject, TukiSession>? {
        // /edge-data sets a session cookie that the returned proxy stream
        // URL must carry. Keep the cookie-bearing client for the clean-player
        // page fetch and export the cookie for the native player.
        val cookieJar = InMemoryCookieJar()
        val cookieClient = HttpClients.api.newBuilder()
            .cookieJar(cookieJar)
            .build()
        return try {
            val body = okhttp3.FormBody.Builder()
                .add("streaming", link)
                .add("validtime", validtime)
                .add("token", token)
                .build()
            val origin = edgeUrl.substringBefore("/edge")
            val request = Request.Builder()
                .url(edgeUrl)
                .header("User-Agent", UA)
                .header("Referer", origin + "/")
                .header("Origin", origin)
                .header("Accept", "application/json,text/plain,*/*")
                .post(body)
                .build()
            cookieClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val raw = response.body?.string()?.trim().orEmpty()
                val json = runCatching { JSONObject(raw) }
                    .getOrNull()
                    ?.takeIf { it.optInt("codigo", -1) == 200 }
                    ?: return null
                // stream_url is the session-protected same-origin proxy,
                // cdn_url the raw CDN master and url the clean-player page
                // that exposes the fresh links plus their required headers.
                val out = JSONObject()
                out.put("stream", normalizeUrl(json.optString("stream_url")))
                out.put("cdn", normalizeUrl(json.optString("cdn_url")))
                out.put("url", normalizeUrl(json.optString("url")))
                out.put("referer", origin + "/")
                val session = TukiSession(cookieClient, cookieJar.headerFor(edgeUrl))
                out to session
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Every playable URL returned by /edge-data: first the same-origin proxy
     * (the one that carries the session cookie), then the raw CDN master.
     * Keeping both lets the native player switch when one of them stops
     * answering.
     */
    internal fun extractPlayableCandidates(edge: JSONObject): List<String> {
        val stream = edge.optString("stream").trim()
        val cdn = edge.optString("cdn").trim()
        return listOf(stream, cdn)
            .filter { it.startsWith("http", true) }
            .distinct()
    }

    private fun extractPlayable(edge: JSONObject): String? =
        extractPlayableCandidates(edge).firstOrNull()

    private fun legacyTukiFallbackCandidates(
        html: String,
        config: JSONObject,
        pageUrl: String,
        limits: PlaybackTuning.VideoLimits?
    ): List<String> {
        val playUrls = mutableListOf<String>()
        val langs = config.optJSONObject("langs") ?: config
        val keys = langs.keys()
        while (keys.hasNext()) {
            val lang = langs.optJSONObject(keys.next()) ?: continue
            collectPlayUrls(lang, playUrls)
        }
        val output = mutableListOf<String>()
        for (raw in playUrls.distinct()) {
            val url = resolveUrl(raw, pageUrl)
            if (!url.startsWith("http", true) || url.equals(pageUrl, true)) continue
            val child = get(url, pageUrl) ?: continue
            extractBestVariantFromText(child, url, limits)?.let { output += it }
        }
        return output.distinct()
    }

    private fun legacyTukiFallback(
        html: String,
        config: JSONObject,
        pageUrl: String,
        limits: PlaybackTuning.VideoLimits?
    ): String? = legacyTukiFallbackCandidates(html, config, pageUrl, limits).firstOrNull()

    private fun collectPlayUrls(node: JSONObject, output: MutableList<String>) {
        node.optJSONArray("servers")?.let { servers ->
            for (index in 0 until servers.length()) {
                val server = servers.optJSONObject(index) ?: continue
                val play = server.optString("play").trim()
                if (play.isNotBlank()) output += play
                server.optString("url").trim().takeIf { it.isNotBlank() }?.let { output += it }
            }
        }
        node.optJSONObject("server")?.let { collectPlayUrls(it, output) }
        node.optJSONArray("sources")?.let { sources ->
            for (index in 0 until sources.length()) {
                val source = sources.optJSONObject(index) ?: continue
                source.optString("file").trim().takeIf { it.isNotBlank() }?.let { output += it }
                source.optString("url").trim().takeIf { it.isNotBlank() }?.let { output += it }
            }
        }
    }

    private fun resolveVimeusFromHtml(
        html: String,
        pageUrl: String,
        limits: PlaybackTuning.VideoLimits?
    ): String? {
        val text = normalizeText(html)
        extractBestVariantFromText(text, pageUrl, limits)?.let { return it }
        val unpacked = unpackPacker(text)
        if (unpacked != null) {
            extractBestVariantFromText(unpacked, pageUrl, limits)?.let { return it }
        }
        val embedCandidates = Regex(
            """(?i)(?:embed_url|embed|url|src)\s*["']?\s*[:=]\s*["']([^"']+)["']"""
        ).findAll(text)
            .map { normalizeUrl(it.groupValues[1]) }
            .filter { it.startsWith("http", true) && !it.equals(pageUrl, true) }
            .distinct()
            .take(2)
            .toList()
        for (url in embedCandidates) {
            val child = get(url, pageUrl) ?: continue
            val raw = unpackPacker(child) ?: child
            extractBestVariantFromText(raw, url, limits)?.let { return it }
        }
        return null
    }

    /**
     * True when a master playlist keeps audio outside the video variants:
     * either it declares an audio media rendition with its own URI or its
     * `EXT-X-STREAM-INF` entries reference an `AUDIO` group. Those masters
     * must be played as a whole; opening one of their video variants directly
     * produces a silent picture.
     */
    internal fun hasSeparateAudio(master: String): Boolean {
        val mediaTypeAudio = Regex("""(?i)(?:^|[:,])TYPE\s*=\s*"?AUDIO"?\s*(?:,|$)""")
        val mediaUri = Regex("""(?i)(?:^|[:,])URI\s*=""")
        val audioGroup = Regex("""(?i)(?:^|[:,])AUDIO\s*=""")
        for (raw in master.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA:", true) ->
                    if (mediaTypeAudio.containsMatchIn(line) && mediaUri.containsMatchIn(line)) {
                        return true
                    }
                line.startsWith("#EXT-X-STREAM-INF", true) ->
                    if (audioGroup.containsMatchIn(line)) return true
            }
        }
        return false
    }

    internal data class Variant(
        val url: String,
        val bandwidth: Long,
        val width: Int,
        val height: Int
    )

    internal fun parseVariants(master: String, baseUrl: String): List<Variant> {
        val lines = master.lines().map { it.trim() }
        val variants = mutableListOf<Variant>()
        for (index in lines.indices) {
            val line = lines[index]
            if (!line.startsWith("#EXT-X-STREAM-INF", true)) continue
            val bandwidth = Regex("""(?i)(?:AVERAGE-)?BANDWIDTH=(\d+)""")
                .find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val resolution = Regex("""(?i)RESOLUTION=(\d+)x(\d+)""").find(line)
            val width = resolution?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val height = resolution?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
            var next = index + 1
            while (next < lines.size && lines[next].startsWith("#")) next++
            if (next >= lines.size) continue
            val raw = lines[next].trim().trim('"').trim('\'')
            if (raw.isBlank() || raw.startsWith("#")) continue
            val url = resolveUrl(raw, baseUrl)
            if (!url.startsWith("http", true)) continue
            variants.add(Variant(url, bandwidth, width, height))
        }
        return variants
    }

    /**
     * Device-aware variant choice. A variant fits when its resolution and
     * bandwidth are within [limits]; unknown values (0) are treated as fitting.
     */
    internal fun chooseVariant(
        variants: List<Variant>,
        limits: PlaybackTuning.VideoLimits?
    ): Variant? {
        if (variants.isEmpty()) return null
        // Highest resolution first, then highest bandwidth. A high-bitrate
        // 1080p rendition must never beat an offered 4K/1440p one.
        val highestQuality = compareBy<Variant>(
            { it.width.toLong() * it.height.toLong() },
            { it.bandwidth }
        )
        if (limits == null) {
            return variants.maxWithOrNull(highestQuality)
        }
        fun fits(v: Variant): Boolean {
            if (v.width > 0 && v.width > limits.maxWidth) return false
            if (v.height > 0 && v.height > limits.maxHeight) return false
            if (v.bandwidth > 0 && v.bandwidth > limits.maxBitrate) return false
            return true
        }
        val fitting = variants.filter(::fits)
        if (fitting.isNotEmpty()) {
            return fitting.maxWithOrNull(highestQuality)
        }
        // Nothing fits (for example a 4K-only master): pick the smallest
        // resolution first and then the lowest bitrate so the device has the
        // best chance to decode something.
        return variants.minWithOrNull(
            compareBy<Variant>(
                {
                    if (it.width > 0 && it.height > 0) {
                        it.width.toLong() * it.height
                    } else {
                        Long.MAX_VALUE
                    }
                },
                { it.bandwidth }
            )
        )
    }

    private fun parseMasterPlaylist(
        master: String,
        baseUrl: String,
        limits: PlaybackTuning.VideoLimits?
    ): String? = chooseVariant(parseVariants(master, baseUrl), limits)?.url

    private fun normalizeText(raw: String): String = raw
        .replace("\\/", "/")
        .replace("\\u0026", "&", true)
        .replace("\\u002f", "/", true)
        .replace("\\u002F", "/", true)
        .replace("\\u003a", ":", true)
        .replace("\\u003A", ":", true)
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&#39;", "'")
        .replace("\\n", "\n")
        .replace("\\r", "")

    private fun normalizeUrl(value: String): String = value.trim()
        .replace("\\/", "/")
        .replace("\\u0026", "&", true)
        .replace("\\u002f", "/", true)
        .replace("\\u002F", "/", true)
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .trim('"', '\'')

    private fun resolveUrl(raw: String, baseUrl: String): String {
        val value = normalizeUrl(raw)
        if (value.startsWith("http", true)) return value
        if (value.startsWith("//")) return "https:$value"
        return runCatching { URI(baseUrl).resolve(value).toString() }.getOrDefault(value)
    }

    private fun hostOf(url: String): String =
        runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")

    private fun unpackPacker(source: String): String? {
        val match = Regex(
            """eval\(function\(p,a,c,k,e,d\).*?\}\('(.*?)',(\d+),(\d+),'(.*?)'\.split\('\|'\)""",
            RegexOption.DOT_MATCHES_ALL
        ).find(source) ?: return null
        fun unescape(value: String): String = value
            .replace("\\'", "'")
            .replace("\\\\", "\\")
            .replace("\\n", "\n")
            .replace("\\/", "/")
        var payload = unescape(match.groupValues[1])
        val radix = match.groupValues[2].toIntOrNull() ?: 62
        val count = match.groupValues[3].toIntOrNull() ?: return null
        val words = unescape(match.groupValues[4]).split("|")
        fun encode(value: Int): String {
            if (value < radix) {
                return if (value > 35) (value + 29).toChar().toString()
                else value.toString(36)
            }
            return encode(value / radix) +
                (value % radix).let { if (it > 35) (it + 29).toChar().toString() else it.toString(36) }
        }
        for (index in 0 until count) {
            val word = words.getOrNull(index) ?: continue
            if (word.isEmpty()) continue
            payload = Regex("\\b${Regex.escape(encode(index))}\\b")
                .replace(payload) { word }
        }
        return payload
    }

    private fun get(
        url: String,
        referer: String,
        client: OkHttpClient = HttpClients.api
    ): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            .get()
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.bytes() ?: return null
            if (body.size > 4 * 1024 * 1024) return null
            body.toString(Charsets.UTF_8)
        }
    }

    /**
     * Minimal in-memory cookie jar so the TukiPlay /edge-data session cookie is
     * carried to the proxied stream URL (the same way the site's own browser
     * does it). No persistence; it simply survives the resolve call.
     */
    private class InMemoryCookieJar : CookieJar {
        private val store = HashMap<String, MutableList<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host
            synchronized(this) {
                val list = store.getOrPut(host) { mutableListOf() }
                list.clear()
                list.addAll(cookies)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            synchronized(this) {
                val host = url.host
                val candidates = store[host] ?: return emptyList()
                val now = System.currentTimeMillis()
                // Session cookies (no expiry) always survive; dated ones only
                // if still valid.
                return candidates.filter { it.expiresAt >= now }
            }
        }

        /** `name=value; name2=value2` header for the cookies stored for [url]. */
        fun headerFor(url: String): String {
            val parsed = runCatching { url.toHttpUrlOrNull() }.getOrNull() ?: return ""
            return loadForRequest(parsed).joinToString("; ") { "${it.name}=${it.value}" }
        }
    }
}
