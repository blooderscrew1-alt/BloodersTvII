package com.example.data.model

import java.util.UUID

enum class ItemType {
    LIVE,
    MOVIE,
    SERIES,
    ADULT
}

/**
 * Alternative URL for the same stream (mirror CDN). Connectors that hand out
 * signed URLs (NovaTV/Magis) issue one token per CDN, so each candidate keeps
 * its own headers. The player walks this list when the primary URL fails.
 */
data class StreamCandidate(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /** Optional readable server name shown by the in-app server selector. */
    val label: String = ""
)

data class PlaylistItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val category: String = "General",
    val channelNumber: Int? = null,
    val type: ItemType = ItemType.LIVE,
    val groupTitle: String? = null,
    val tvgId: String? = null,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val overview: String? = null,
    val durationMs: Long = 0L,
    val sourceId: String = "default",
    val isHidden: Boolean = false,
    val originalCategory: String? = null,
    /**
     * Type the entry had before the editor moved it to the adult section
     * (`ItemType.ADULT` overwrites `type`). It keeps live channels and
     * movies/series apart inside the adult tab.
     */
    val originalType: ItemType? = null,
    /**
     * True when the playlist entry was an HTML `<iframe src="...">` embed
     * instead of a direct stream. These must be opened by [PlayerWebActivity]
     * in iframe mode, never by ExoPlayer.
     */
    val isEmbed: Boolean = false,
    /**
     * Extra HTTP headers required by the source (Referer, Origin, Cookie...).
     * Used when a connector (NovaTV, addons, Xtream) resolves a stream that
     * only answers to a specific host/user agent.
     */
    val headers: Map<String, String> = emptyMap(),
    /** Mirror URLs (with their own headers) tried in order when [streamUrl] fails. */
    val backupStreams: List<StreamCandidate> = emptyList()
) {
    /**
     * Content kind of an adult entry. Older versions did not persist
     * [originalType], so their live channels and VOD titles are told apart
     * from the stream shape instead:
     *  - a known duration or a movie path/extension is on-demand video;
     *  - series names/categories stay series;
     *  - anything else (live paths, `.ts`, embeds) is a live transmission.
     */
    val contentKind: ItemType
        get() {
            if (originalType != null) return originalType
            if (type != ItemType.ADULT) return type
            val url = streamUrl.lowercase()
            val nameAndCategory = "${name.lowercase()} ${category.lowercase()}"
            return when {
                durationMs > 0L -> ItemType.MOVIE
                url.contains("/movie/") || url.contains("/vod/") ||
                    url.endsWith(".mp4") || url.endsWith(".mkv") ||
                    url.endsWith(".avi") || url.endsWith(".webm") -> ItemType.MOVIE
                nameAndCategory.contains("serie") ||
                    nameAndCategory.contains("temporada") ||
                    SERIES_EPISODE_REGEX.containsMatchIn(name) -> ItemType.SERIES
                else -> ItemType.LIVE
            }
        }

    /** True for live transmissions, including adult channels locked as ADULT. */
    val isLiveContent: Boolean
        get() = contentKind == ItemType.LIVE

    /**
     * URL that has to be opened in the web player, or null for native streams.
     * Old playlists persisted the raw `<iframe ...>` tag as streamUrl, so the
     * src is also extracted here to keep them playable after the update.
     */
    val embedPlaybackUrl: String?
        get() {
            val raw = streamUrl.trim()
            if (isEmbed) return raw.takeIf { it.isNotBlank() }
            if (!raw.contains("<iframe", ignoreCase = true)) return null
            return IFRAME_SRC_REGEX.find(raw)
                ?.groupValues?.getOrNull(1)
                ?.replace("&amp;", "&")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }

    private companion object {
        val IFRAME_SRC_REGEX = Regex(
            """\bsrc\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val SERIES_EPISODE_REGEX = Regex(
            """(?:\bs\d{1,2}\s*[-_. ]?\s*e\d{1,3}\b|\b\d{1,2}x\d{1,3}\b|\b(?:temporada|cap[ií]tulo|episodio)\s*\d+)""",
            RegexOption.IGNORE_CASE
        )
    }
}

enum class SourceType {
    M3U_URL,
    M3U_TEXT,
    XTREAM,
    LOCAL,
    DEMO
}

data class PlaylistSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: SourceType,
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val selectedCategories: Set<String> = emptySet(),
    val totalChannels: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    /** Hidden lists stay saved but are excluded from every content screen. */
    val isHidden: Boolean = false
)

data class CategoryInfo(
    val name: String,
    val itemCount: Int,
    val isSelected: Boolean = true,
    val isLocked: Boolean = false
)

data class WatchHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val itemId: String,
    val title: String,
    val streamUrl: String,
    val posterUrl: String? = null,
    val category: String = "",
    val type: ItemType = ItemType.MOVIE,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastWatchedTimestamp: Long = System.currentTimeMillis(),
    /** Needed so a cold-start resume still opens the WebView, not ExoPlayer. */
    val isEmbed: Boolean = false
) {
    val progressPercent: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

enum class ThemeAccent(val label: String, val primaryHex: Long, val surfaceHex: Long) {
    NEON_LIME("Neon Lime (Original)", 0xFFCCFF00, 0xFF0D151D),
    CYBER_CYAN("Cyber Cyan", 0xFF00E5FF, 0xFF0A131A),
    RUBY_RED("Ruby Red", 0xFFFF2A6D, 0xFF180A10),
    AMBER_GOLD("Amber Gold", 0xFFFFB300, 0xFF141108),
    MIDNIGHT_AMOLED("Midnight AMOLED", 0xFFCCFF00, 0xFF000000)
}

enum class BufferMode(val label: String, val description: String, val minBufferMs: Int, val maxBufferMs: Int, val playbackBufferMs: Int) {
    SMOOTH_LOW_SPEED(
        "Baja Velocidad (Ultra Fluido)",
        "Mayor almacenamiento en caché previo para conexiones lentas o inestables",
        20_000,
        60_000,
        1_200
    ),
    STANDARD(
        "Equilibrado (Recomendado)",
        "Arranque rápido y estabilidad de buffer estándar",
        15_000,
        35_000,
        800
    ),
    FAST_ZAPPING(
        "Zapping Rápido",
        "Prioriza cambio instantáneo de canales con menor buffering",
        8_000,
        20_000,
        400
    )
}
