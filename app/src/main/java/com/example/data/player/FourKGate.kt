package com.example.data.player

import com.example.data.network.HttpClients
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Detects 4K streams before they are handed to the in-app decoder.
 *
 * Opening a 4K stream still closes the app on some TV boxes (RK3576 included),
 * so the players ask this helper first and offer to open the stream with an
 * external app instead. Detection combines:
 *
 *  - the markers published by IPTV lists in the channel/movie name, category
 *    or URL (`4K`, `UHD`, `2160p`, `3840x2160`...);
 *  - the `RESOLUTION` of every variant advertised by an HLS master playlist.
 *
 * A failed probe never blocks playback: the stream is then treated as
 * non-4K and follows the normal path.
 */
object FourKGate {

    private const val PROBE_TIMEOUT_SECONDS = 3L
    private const val MAX_PLAYLIST_BYTES = 256L * 1024L
    private const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** Tokens used by IPTV lists to label a 4K/8K variant. */
    private val LABEL_4K = Regex(
        """(?i)(?:^|[^a-z0-9])(?:4k|8k|uhd|uhd4k|2160p|4320p|3840x2160)(?:[^a-z0-9]|$)"""
    )

    /** `RESOLUTION=3840x2160` inside EXT-X-STREAM-INF. */
    private val RESOLUTION = Regex("""(?i)RESOLUTION=(\d+)x(\d+)""")

    private val probeClient by lazy {
        // Short timeouts: the probe sits between the tap and playback. If the
        // playlist cannot be read quickly, the stream is treated as non-4K.
        HttpClients.api.newBuilder()
            .connectTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(PROBE_TIMEOUT_SECONDS + 1, TimeUnit.SECONDS)
            .build()
    }

    /** True when any of the texts contains a 4K/UHD label as a whole token. */
    fun labelIndicates4k(vararg texts: String?): Boolean = texts.any { text ->
        !text.isNullOrBlank() && LABEL_4K.containsMatchIn(text)
    }

    /** True when an HLS playlist advertises at least one 4K rendition. */
    fun playlistAdvertises4k(playlist: String): Boolean {
        if (playlist.isBlank()) return false
        if (RESOLUTION.findAll(playlist).any { match ->
                val width = match.groupValues[1].toIntOrNull() ?: 0
                val height = match.groupValues[2].toIntOrNull() ?: 0
                PlaybackTuning.is4kVideo(width, height)
            }
        ) {
            return true
        }
        // Some CDNs omit RESOLUTION but name the variants (`/4k/`, `2160p`).
        // Only variant URIs of a master playlist are inspected: a media
        // playlist only lists segments, whose names say nothing reliable about
        // the stream resolution.
        if (!playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return false
        return playlist.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .any { labelIndicates4k(it) }
    }

    /**
     * True when a text embeds an HLS master playlist with a 4K variant, for
     * example the player config inlined in a provider page. Requires the
     * master tag so plain page text mentioning "4K" is ignored.
     */
    fun textAdvertises4k(payload: String): Boolean {
        if (payload.isBlank() || !payload.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            return false
        }
        return RESOLUTION.findAll(payload).any { match ->
            val width = match.groupValues[1].toIntOrNull() ?: 0
            val height = match.groupValues[2].toIntOrNull() ?: 0
            PlaybackTuning.is4kVideo(width, height)
        }
    }

    fun looksLikeHls(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (lower.contains("m3u8")) return true
        val path = lower.substringBefore('?').substringBefore('#')
        return path.endsWith(".m3u")
    }

    /**
     * Fetches the start of [url] (playlists are a few KB) and checks whether
     * it is an HLS playlist that offers a 4K rendition. Blocking: call from an
     * IO dispatcher. Returns false on any failure.
     */
    fun probeHlsAdvertises4k(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): Boolean {
        if (!looksLikeHls(url)) return false
        return try {
            val builder = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.apple.mpegurl,application/x-mpegURL,*/*")
            var userAgent = DEFAULT_UA
            val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
            for ((key, value) in headers) {
                if (key.isBlank() || value.isBlank()) continue
                when {
                    key.equals("User-Agent", ignoreCase = true) -> userAgent = value
                    key.equals("Accept", ignoreCase = true) -> Unit
                    key.equals("Referer", ignoreCase = true) ||
                        key.equals("Origin", ignoreCase = true) ||
                        key.equals("Cookie", ignoreCase = true) ||
                        key.equals("Authorization", ignoreCase = true) ->
                        builder.header(key, value)
                }
            }
            if (!host.isNullOrBlank()) {
                if (headers.keys.none { it.equals("Referer", ignoreCase = true) }) {
                    builder.header("Referer", "https://$host/")
                }
                if (headers.keys.none { it.equals("Origin", ignoreCase = true) }) {
                    builder.header("Origin", "https://$host")
                }
            }
            builder.header("User-Agent", userAgent)
            probeClient.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = response.peekBody(MAX_PLAYLIST_BYTES).string()
                if (!body.contains("#EXTM3U", ignoreCase = true)) return false
                playlistAdvertises4k(body)
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Full check for an IPTV/native stream: labels first (instant), then the
     * HLS playlist when the URL can be one.
     */
    fun is4kStream(
        url: String,
        title: String? = null,
        category: String? = null,
        headers: Map<String, String> = emptyMap()
    ): Boolean {
        if (labelIndicates4k(title, category, url)) return true
        return probeHlsAdvertises4k(url, headers)
    }
}
