package com.example.data.search

import com.example.data.model.VideoSourcePreference
import com.example.data.novatv.NovatvCard
import com.example.data.nsrplay.NsrMedia
import com.example.data.nsrplay.NsrMediaType
import com.example.data.nsrplay.watchKey
import com.example.data.tmdbembed.TmdbEmbedSource
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayType
import com.example.data.vimeus.VimeusMedia
import com.example.data.vimeus.VimeusType
import java.text.Normalizer

/** Cómo se abre una fuente concreta desde la ficha unificada. */
enum class UnifiedSourceKind { NSRPLAY, VIMEUS, UNLIMPLAY, EMBED, MAGIS }

/**
 * Una fuente concreta (NSRPlay, Vimeus, Unlimplay, FacilitoPlay, MovieMaster,
 * TukiPlay o Magis) en la que existe un título de la búsqueda unificada.
 */
data class UnifiedSource(
    /** Id del ajuste "Fuentes de video" (vimeus, unlimplay, tukiplay, novatv...). */
    val sourceId: String,
    val label: String,
    val kind: UnifiedSourceKind,
    val kindLabel: String,
    val title: String,
    val posterUrl: String?,
    val year: String?,
    val rating: Double?,
    val subtitle: String?,
    val overview: String?,
    val isWatched: Boolean,
    val isSeries: Boolean,
    val nsr: NsrMedia? = null,
    val vimeus: VimeusMedia? = null,
    val unlimplay: UnlimplayMedia? = null,
    val embed: TmdbEmbedSource? = null,
    val magis: NovatvCard? = null
)

/** Resultado único de la búsqueda: un título con todas las fuentes que lo tienen. */
data class UnifiedSearchItem(
    val key: String,
    val title: String,
    val isSeries: Boolean,
    val typeLabel: String,
    val posterUrl: String?,
    val year: String?,
    val rating: Double?,
    val subtitle: String?,
    val overview: String?,
    val isWatched: Boolean,
    /** Fuentes ordenadas según "Fuentes de video" en Ajustes (favoritos/visibilidad). */
    val sources: List<UnifiedSource>
)

object UnifiedSearch {

    private val DIACRITICS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val CANONICAL_ORDER = listOf(
        "nsr", "vimeus", "unlimplay", "facilitoplay", "moviemaster", "tukiplay", "novatv"
    )

    /** Title normalised for comparisons: no case, accents or punctuation. */
    fun normalizeTitle(raw: String): String {
        val decomposed = runCatching {
            Normalizer.normalize(raw, Normalizer.Form.NFD)
        }.getOrDefault(raw)
        return NON_ALNUM.replace(DIACRITICS.replace(decomposed, "").lowercase(), " ").trim()
    }

    /** "una película" y "una serie" con el mismo nombre son títulos distintos. */
    fun itemKey(title: String, isSeries: Boolean): String =
        normalizeTitle(title) + if (isSeries) "|series" else "|movie"

    fun ratingOf(raw: String?): Double? =
        raw?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 }

    /**
     * Ids de fuentes visibles en el orden configurado en Ajustes. Las fuentes
     * activas que no estén en la lista guardada se añaden al final en el orden
     * canónico para no perder resultados.
     */
    fun orderedSourceIds(
        videoSources: List<VideoSourcePreference>,
        enabledIds: Set<String>
    ): List<String> {
        val configured = videoSources.map { it.id }
        val ordered = videoSources.filter { it.enabled && it.id in enabledIds }.map { it.id }
        val extras = CANONICAL_ORDER.filter { it in enabledIds && it !in configured }
        return ordered + extras
    }

    /**
     * Construye la lista unificada (un resultado por título) a partir de los
     * resultados de cada proveedor. El orden de [sourcesToUse] decide el orden
     * de las fuentes dentro de cada título y el orden de la lista (manda la
     * mejor fuente de cada título).
     */
    fun merge(sourcesToUse: List<UnifiedSource>): List<UnifiedSearchItem> {
        val grouped = LinkedHashMap<String, MutableList<UnifiedSource>>()
        for (source in sourcesToUse) {
            if (source.title.isBlank()) continue
            val key = itemKey(source.title, source.isSeries)
            grouped.getOrPut(key) { mutableListOf() }.add(source)
        }
        return grouped.map { (key, list) ->
            val primary = list.firstOrNull { !it.posterUrl.isNullOrBlank() && !it.year.isNullOrBlank() }
                ?: list.firstOrNull { !it.posterUrl.isNullOrBlank() }
                ?: list.first()
            UnifiedSearchItem(
                key = key,
                title = primary.title,
                isSeries = primary.isSeries,
                typeLabel = primary.kindLabel,
                posterUrl = primary.posterUrl?.takeIf { it.isNotBlank() },
                year = list.firstNotNullOfOrNull { s -> s.year?.takeIf { it.isNotBlank() } },
                rating = list.firstNotNullOfOrNull { it.rating },
                subtitle = list.firstNotNullOfOrNull { s -> s.subtitle?.takeIf { it.isNotBlank() } }
                    ?: primary.subtitle,
                overview = list.firstNotNullOfOrNull { s -> s.overview?.takeIf { it.isNotBlank() } }
                    ?: primary.overview,
                isWatched = list.any { it.isWatched },
                // One tile per source: two catalogue entries of the same
                // provider would collide in the LazyRow key (and in the tile
                // row, where they would look identical anyway).
                sources = list.distinctBy { it.sourceId }
            )
        }
    }

    /**
     * Puente entre los resultados ya filtrados de cada proveedor y la lista
     * unificada. Solo entran las fuentes activas y en el orden de Ajustes.
     */
    fun build(
        videoSources: List<VideoSourcePreference>,
        enabledIds: Set<String>,
        nsrEnabled: Boolean,
        nsrResults: List<NsrMedia>,
        vimeusResults: List<VimeusMedia>,
        unlimplayResults: List<UnlimplayMedia>,
        magisResults: List<NovatvCard>,
        watchedNsr: Set<String>,
        watchedVimeus: Set<String>,
        watchedUnlimplay: Set<String>
    ): List<UnifiedSearchItem> {
        val order = orderedSourceIds(videoSources, enabledIds)
        if (order.isEmpty()) return emptyList()
        val nsrByKey = if (nsrEnabled && "nsr" in order) nsrResults else emptyList()
        val out = ArrayList<UnifiedSource>()
        for (sourceId in order) {
            when (sourceId) {
                "nsr" -> out += nsrByKey.map { it.toUnified(watchedNsr.contains(it.watchKey())) }
                "vimeus" -> out += vimeusResults.map {
                    it.toUnified(isWatched = watchedVimeus.contains(it.watchKey()))
                }
                "unlimplay" -> out += unlimplayResults.map {
                    it.toUnified(isWatched = watchedUnlimplay.contains(it.watchKey()))
                }
                "facilitoplay" -> out += unlimplayResults.map {
                    TmdbEmbedSource.FACILITOPLAY.toUnified(it)
                }
                "moviemaster" -> out += unlimplayResults.map {
                    TmdbEmbedSource.MOVIEMASTER.toUnified(it)
                }
                "tukiplay" -> out += unlimplayResults.map {
                    TmdbEmbedSource.TUKIPLAY.toUnified(it)
                }
                "novatv" -> out += magisResults.map { it.toUnified() }
            }
        }
        return merge(out)
    }

    private fun NsrMedia.toUnified(isWatched: Boolean): UnifiedSource {
        val series = type == NsrMediaType.SERIES
        val kindLabel = if (series) "Serie" else "Película"
        val ratingValue = ratingOf(rating)
        return UnifiedSource(
            sourceId = "nsr",
            label = "NSRPlay",
            kind = UnifiedSourceKind.NSRPLAY,
            kindLabel = kindLabel,
            title = title,
            posterUrl = posterOrNull,
            year = year?.takeIf { it.isNotBlank() },
            rating = ratingValue,
            subtitle = listOfNotNull(
                year?.takeIf { it.isNotBlank() },
                ratingValue?.let { "★ %.1f".format(it) }
            ).joinToString(" · ").ifBlank { null },
            overview = synopsis?.takeIf { it.isNotBlank() },
            isWatched = isWatched,
            isSeries = series,
            nsr = this
        )
    }

    private fun VimeusMedia.toUnified(isWatched: Boolean): UnifiedSource {
        val kindLabel = when (type) {
            VimeusType.MOVIE -> "Película"
            VimeusType.SERIES -> "Serie"
            VimeusType.ANIME -> "Anime"
        }
        return UnifiedSource(
            sourceId = "vimeus",
            label = "Vimeus",
            kind = UnifiedSourceKind.VIMEUS,
            kindLabel = kindLabel,
            title = title,
            posterUrl = posterUrl,
            year = year?.takeIf { it.isNotBlank() },
            rating = null,
            subtitle = listOfNotNull(
                year?.takeIf { it.isNotBlank() },
                totalSeasons.takeIf { it > 0 }?.let { "$it temp." }
            ).joinToString(" · ").ifBlank { null },
            overview = synopsis?.takeIf { it.isNotBlank() },
            isWatched = isWatched,
            isSeries = type != VimeusType.MOVIE,
            vimeus = this
        )
    }

    private fun UnlimplayMedia.toUnified(isWatched: Boolean): UnifiedSource {
        val kindLabel = when (type) {
            UnlimplayType.MOVIE -> "Película"
            UnlimplayType.SERIES -> "Serie"
            UnlimplayType.ANIME -> "Anime"
        }
        return UnifiedSource(
            sourceId = "unlimplay",
            label = "Unlimplay",
            kind = UnifiedSourceKind.UNLIMPLAY,
            kindLabel = kindLabel,
            title = title,
            posterUrl = posterUrl,
            year = year?.takeIf { it.isNotBlank() },
            rating = rating,
            subtitle = listOfNotNull(
                year?.takeIf { it.isNotBlank() },
                rating?.let { "★ %.1f".format(it) }
            ).joinToString(" · ").ifBlank { null },
            overview = overview?.takeIf { it.isNotBlank() },
            isWatched = isWatched,
            isSeries = type != UnlimplayType.MOVIE,
            unlimplay = this
        )
    }

    private fun TmdbEmbedSource.toUnified(media: UnlimplayMedia): UnifiedSource {
        val kindLabel = when (media.type) {
            UnlimplayType.MOVIE -> "Película"
            UnlimplayType.SERIES -> "Serie"
            UnlimplayType.ANIME -> "Anime"
        }
        return UnifiedSource(
            sourceId = id,
            label = label,
            kind = UnifiedSourceKind.EMBED,
            kindLabel = kindLabel,
            title = media.title,
            posterUrl = media.posterUrl,
            year = media.year?.takeIf { it.isNotBlank() },
            rating = media.rating,
            subtitle = listOfNotNull(
                media.year?.takeIf { it.isNotBlank() },
                media.rating?.let { "★ %.1f".format(it) }
            ).joinToString(" · ").ifBlank { null },
            overview = media.overview?.takeIf { it.isNotBlank() },
            isWatched = false,
            isSeries = media.type != UnlimplayType.MOVIE,
            unlimplay = media,
            embed = this
        )
    }

    private fun NovatvCard.toUnified(): UnifiedSource {
        val kindLabel = kindLabel
        val ratingValue = ratingOf(rating)
        return UnifiedSource(
            sourceId = "novatv",
            label = "Magis",
            kind = UnifiedSourceKind.MAGIS,
            kindLabel = kindLabel,
            title = title,
            posterUrl = poster.takeIf { it.isNotBlank() },
            year = year.takeIf { it.isNotBlank() },
            rating = ratingValue,
            subtitle = listOfNotNull(
                year.takeIf { it.isNotBlank() },
                ratingValue?.let { "★ %.1f".format(it) }
            ).joinToString(" · ").ifBlank { null },
            overview = overview.takeIf { it.isNotBlank() },
            isWatched = false,
            isSeries = kindLabel != "Película",
            magis = this
        )
    }
}
