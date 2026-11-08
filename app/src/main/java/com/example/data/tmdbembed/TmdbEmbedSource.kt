package com.example.data.tmdbembed

import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayType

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
}
