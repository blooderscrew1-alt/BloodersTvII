package com.example.data.nativeplayer

import com.example.data.network.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
}
