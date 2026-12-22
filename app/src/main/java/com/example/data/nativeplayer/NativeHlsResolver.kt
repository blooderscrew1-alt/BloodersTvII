package com.example.data.nativeplayer

import com.example.data.network.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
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
        """(?s)(?:window\.)?PELIX_CONFIG\s*=\s*(\{.*?\})\s*;"""
    )

    fun supports(url: String): Boolean {
        val host = hostOf(url)
        val path = runCatching { URI(url).path.orEmpty() }.getOrDefault("")
        return host.endsWith("tukiplay.com") && path.startsWith("/embed/") ||
            host.endsWith("vimeus.com") ||
            host.endsWith("vimeus.net")
    }

    suspend fun resolve(pageUrl: String): String? = withContext(Dispatchers.IO) {
        try {
            val html = get(pageUrl, pageUrl) ?: return@withContext null
            val host = hostOf(pageUrl)
            when {
                host.endsWith("vimeus.com") || host.endsWith("vimeus.net") ->
                    resolveVimeusFromHtml(html, pageUrl)
                host.endsWith("tukiplay.com") ->
                    resolveTukiFromHtml(html, pageUrl)
                else -> resolveFromHtml(html, pageUrl, pageUrl)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Direct playback for the additional TMDB embed sources. Every provider
     * first tries generic HLS extraction; TukiPlay additionally understands
     * its PELIX_CONFIG server list. A null result means the caller should use
     * the embed player.
     */
    suspend fun resolveTmdbEmbed(
        pageUrl: String,
        referer: String
    ): DirectStream? = withContext(Dispatchers.IO) {
        try {
            val html = get(pageUrl, referer) ?: return@withContext null
            val host = hostOf(pageUrl)
            val stream = when {
                host.endsWith("tukiplay.com") ->
                    resolveTukiFromHtml(html, pageUrl) ?: resolveFromHtml(html, pageUrl, referer)
                host.endsWith("vimeus.com") || host.endsWith("vimeus.net") ->
                    resolveVimeusFromHtml(html, pageUrl)
                else -> resolveFromHtml(html, pageUrl, referer)
            }
            stream?.let { DirectStream(it, referer, UA) }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Extracts a playable HLS URL from an embed page, a JSON config, or a
     * master playlist. Master playlists are reduced to their best variant.
     */
    fun extractBestVariantFromText(payload: String, baseUrl: String): String? {
        if (payload.isBlank()) return null
        val text = normalizeText(payload)
        if (text.contains("#EXT-X-STREAM-INF", true) || text.contains("#EXTM3U", true)) {
            parseMasterPlaylist(text, baseUrl)?.let { return it }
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

    private fun resolveFromHtml(html: String, baseUrl: String, referer: String): String? {
        val text = normalizeText(html)
        extractBestVariantFromText(text, baseUrl)?.let { return it }
        // Some providers return an intermediate player page that renders the
        // stream config only after a second request.
        for (url in intermediateUrls(text, baseUrl)) {
            val child = get(url, referer) ?: continue
            extractBestVariantFromText(child, url)?.let { return it }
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

    private fun resolveTukiFromHtml(html: String, pageUrl: String): String? {
        val text = normalizeText(html)
        extractBestVariantFromText(text, pageUrl)?.let { return it }
        val configJson = PELIX_CONFIG.find(text)?.groupValues?.getOrNull(1)
            ?: return null
        val config = runCatching { JSONObject(configJson) }.getOrNull() ?: return null
        // TukiPlay's Clean Player (PelixPlay) no longer exposes the stream
        // directly. It resolves servers through a form POST to /edge-data
        // that needs: the base64 server `link`, the page token/validtime and
        // the session cookie that the POST sets (the returned proxy stream
        // must carry it). Reproduce exactly what pelixplay.js does.
        val token = config.optJSONObject("token")
        val base = runCatching {
            URI(pageUrl).let {
                "${it.scheme}://${it.host}"
            }
        }.getOrDefault("https://tukiplay.com")
        val playerConfig = resolveTukiEdgeData(config, token, base)
        return if (playerConfig != null) {
            extractPlayable(playerConfig)
        } else {
            legacyTukiFallback(html, config, pageUrl)
        }
    }

    /** New PelixPlay flow: POST /edge-data and return the proxied/direct stream. */
    private fun resolveTukiEdgeData(
        config: JSONObject,
        token: JSONObject?,
        base: String
    ): JSONObject? {
        val validtime = token?.optString("validtime").orEmpty()
        val tokenValue = token?.optString("token").orEmpty()
        if (validtime.isBlank() || tokenValue.isBlank()) return null
        val edgePath = config.optString("edge").ifBlank { "/edge-data" }

        val langs = config.optJSONObject("langs") ?: return null
        val pick = pickTukiServer(langs) ?: return null
        val link = pick.optString("link").trim()
        if (link.isBlank()) return null

        return postEdge(base + edgePath, link, validtime, tokenValue)
    }

    /**
     * Chooses the server PelixPlay would: prefer Latino/ES and the most
     * popular live servers; Vimeos is a last resort because even the site
     * only uses it when nothing else loads.
     */
    private fun pickTukiServer(langs: JSONObject): JSONObject? {
        val codes = mutableListOf<String>()
        val all = langs.keys()
        while (all.hasNext()) codes.add(all.next())
        val ordered = codes.sortedBy { if (it.isLatinoKey()) 0 else 1 }

        tailrec fun tryLang(rest: List<String>): JSONObject? {
            if (rest.isEmpty()) return null
            val lang = langs.optJSONObject(rest.first()) ?: return tryLang(rest.drop(1))
            val server = bestTukiServer(lang)
            if (server != null) return server
            return tryLang(rest.drop(1))
        }
        return tryLang(ordered)
    }

    private fun String.isLatinoKey(): Boolean {
        val k = lowercase()
        return k == "latino" || k == "lat" || k == "esmx" || k == "es-mx" || k == "mx" ||
            k == "es" || k == "esp" || k == "espanol"
    }

    private fun bestTukiServer(lang: JSONObject): JSONObject? {
        val servers = lang.optJSONArray("servers") ?: return null
        val live = mutableListOf<Pair<Long, JSONObject>>()
        val ready = mutableListOf<Pair<Long, JSONObject>>()
        for (index in 0 until servers.length()) {
            val server = servers.optJSONObject(index) ?: continue
            if (server.optString("link").isBlank()) continue
            val name = server.optString("server").lowercase()
            val score = server.optLong("popular", 0L) + server.optLong("picks", 0L) * 1_000_000L
            val entry = score to server
            if (name == "vimeos" || name.contains("vimeos")) ready.add(entry)
            else live.add(entry)
        }
        val preferred = if (live.isNotEmpty()) live else ready
        return preferred.maxWithOrNull(Comparator.comparingLong { it.first })?.second
    }

    private fun postEdge(edgeUrl: String, link: String, validtime: String, token: String): JSONObject? {
        // /edge-data sets a session cookie that the returned proxy stream
        // URL must carry. Use a cookie-bearing client for both requests.
        val cookieClient = HttpClients.api.newBuilder()
            .cookieJar(InMemoryCookieJar())
            .build()
        return try {
            val body = okhttp3.FormBody.Builder()
                .add("streaming", link)
                .add("validtime", validtime)
                .add("token", token)
                .build()
            val request = Request.Builder()
                .url(edgeUrl)
                .header("User-Agent", UA)
                .header("Referer", edgeUrl.substringBefore("/edge"))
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
                // The proxy URL (stream_url) is the reliable, same-origin one;
                // cdn_url is the raw CDN. Offer both when available.
                val out = JSONObject()
                out.put("stream", normalizeUrl(json.optString("stream_url")))
                out.put("cdn", normalizeUrl(json.optString("cdn_url")))
                out.put("referer", edgeUrl.substringBefore("/edge") + "/")
                // Warm the proxy with the cookie so ExoPlayer gets a live
                // session instead of a 403 on its own first request.
                val stream = out.optString("stream")
                if (stream.startsWith("http", true)) {
                    warmProxy(cookieClient, stream, out.optString("referer"))
                }
                out
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun warmProxy(client: OkHttpClient, url: String, referer: String) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", referer)
                .header("Accept", "*/*")
                .get()
                .build()
            client.newCall(req).execute().use { /* session warmed */ }
        } catch (_: Throwable) {
        }
    }

    private fun extractPlayable(edge: JSONObject): String? {
        val stream = edge.optString("stream").trim()
        val cdn = edge.optString("cdn").trim()
        // Prefer the same-origin proxy; fall back to the raw CDN master.
        return stream.takeIf { it.startsWith("http", true) } ?: cdn.takeIf { it.startsWith("http", true) }
    }

    private fun legacyTukiFallback(html: String, config: JSONObject, pageUrl: String): String? {
        val playUrls = mutableListOf<String>()
        val langs = config.optJSONObject("langs") ?: config
        val keys = langs.keys()
        while (keys.hasNext()) {
            val lang = langs.optJSONObject(keys.next()) ?: continue
            collectPlayUrls(lang, playUrls)
        }
        for (raw in playUrls.distinct()) {
            val url = resolveUrl(raw, pageUrl)
            if (!url.startsWith("http", true) || url.equals(pageUrl, true)) continue
            val child = get(url, pageUrl) ?: continue
            extractBestVariantFromText(child, url)?.let { return it }
        }
        return null
    }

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

    private fun resolveVimeusFromHtml(html: String, pageUrl: String): String? {
        val text = normalizeText(html)
        extractBestVariantFromText(text, pageUrl)?.let { return it }
        val unpacked = unpackPacker(text)
        if (unpacked != null) {
            extractBestVariantFromText(unpacked, pageUrl)?.let { return it }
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
            extractBestVariantFromText(raw, url)?.let { return it }
        }
        return null
    }

    private fun parseMasterPlaylist(master: String, baseUrl: String): String? {
        val lines = master.lines().map { it.trim() }
        var best: String? = null
        var bestScore = Long.MIN_VALUE
        for (index in lines.indices) {
            val line = lines[index]
            if (!line.startsWith("#EXT-X-STREAM-INF", true)) continue
            val bandwidth = Regex("""(?i)(?:AVERAGE-)?BANDWIDTH=(\d+)""")
                .find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val resolution = Regex("""(?i)RESOLUTION=(\d+)x(\d+)""").find(line)
            val pixels = resolution?.let {
                (it.groupValues[1].toLongOrNull() ?: 0L) * (it.groupValues[2].toLongOrNull() ?: 0L)
            } ?: 0L
            var next = index + 1
            while (next < lines.size && lines[next].startsWith("#")) next++
            if (next >= lines.size) continue
            val raw = lines[next].trim().trim('"').trim('\'')
            if (raw.isBlank() || raw.startsWith("#")) continue
            val url = resolveUrl(raw, baseUrl)
            if (!url.startsWith("http", true)) continue
            val score = bandwidth + pixels / 1_000L
            if (score > bestScore) {
                bestScore = score
                best = url
            }
        }
        return best
    }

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

    private fun get(url: String, referer: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            .get()
            .build()
        return HttpClients.api.newCall(request).execute().use { response ->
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
    }
}
