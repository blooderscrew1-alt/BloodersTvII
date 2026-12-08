package com.example.data.tmdbembed

import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayType
import java.net.URI

/**
 * TMDB-id based iframe providers. They expose a simple movie/series endpoint
 * and use the same metadata that the app already gets from TMDB.
 */
enum class TmdbEmbedSource(
    val id: String,
    val label: String,
    val baseUrl: String
) {
    FACILITOPLAY("facilitoplay", "FACILITOPLAY", "https://facilitoplay.com"),
    MOVIEMASTER("moviemaster", "MOVIEMASTER", "https://api.moviemaster.lat"),
    TUKIPLAY("tukiplay", "TUKIPLAY", "https://tukiplay.com");

    fun embedUrl(media: UnlimplayMedia, season: Int = 1, episode: Int = 1): String =
        when (this) {
            MOVIEMASTER -> when (media.type) {
                UnlimplayType.MOVIE ->
                    "$baseUrl/e/movie/${media.id}?autoplay=1"
                UnlimplayType.ANIME, UnlimplayType.SERIES ->
                    "$baseUrl/e/tv/${media.id}/$season/$episode?autoplay=1"
            }
            FACILITOPLAY -> when (media.type) {
                UnlimplayType.MOVIE -> "$baseUrl/e/pelicula/${media.id}"
                UnlimplayType.ANIME -> "$baseUrl/e/anime/${media.id}/$season/$episode"
                UnlimplayType.SERIES -> "$baseUrl/e/serie/${media.id}/$season/$episode"
            }
            TUKIPLAY -> when (media.type) {
                UnlimplayType.MOVIE -> "$baseUrl/embed/movie/${media.id}"
                UnlimplayType.ANIME,
                UnlimplayType.SERIES -> "$baseUrl/embed/tv/${media.id}/$season/$episode"
            }
        }

    fun watchKey(media: UnlimplayMedia, season: Int, episode: Int): String =
        "$id:${media.type.path}:${media.id}:$season:$episode"

    companion object {
        /**
         * Recognises an embed URL even when playback was started from a deep
         * link, a history entry or the WebView player instead of the detail
         * screen. This keeps the per-provider native/embed setting effective
         * on every playback entry point.
         */
        fun fromEmbedUrl(url: String): TmdbEmbedSource? {
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            val host = uri.host.orEmpty().lowercase()
            val path = uri.path.orEmpty()
            return when {
                host.endsWith("facilitoplay.com") && path.startsWith("/e/") -> FACILITOPLAY
                host.endsWith("api.moviemaster.lat") && path.startsWith("/e/") -> MOVIEMASTER
                host.endsWith("moviemaster.lat") && path.startsWith("/e/") -> MOVIEMASTER
                host.endsWith("tukiplay.com") && path.startsWith("/embed/") -> TUKIPLAY
                else -> null
            }
        }
    }
}
