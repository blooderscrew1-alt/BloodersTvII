package com.example.data.novatv

/** Tarjeta de NovaTV (película, serie, anime, infantil o canal). */
data class NovatvCard(
    val id: String,
    val title: String,
    val poster: String = "",
    val kind: String = "movie",
    val source: String = "",
    val sourceName: String = "",
    val category: String = "",
    val year: String = "",
    val rating: String = "",
    val overview: String = "",
    val raw: String = "{}"
) {
    val isSeriesLike: Boolean
        get() = kind == "series" || kind == "anime" || kind == "kids"

    val kindLabel: String
        get() = when (kind) {
            "series" -> "Serie"
            "anime" -> "Anime"
            "kids" -> "Infantil"
            "live" -> "En vivo"
            else -> "Película"
        }
}

data class NovatvEpisode(
    val id: String,
    val title: String,
    val season: Int = 1,
    val episode: Int = 1,
    val overview: String = "",
    val raw: String = "{}"
) {
    val label: String
        get() = if (season > 0) "T${season}E$episode" else "Ep$episode"
}

data class NovatvDetail(
    val item: NovatvCard,
    val episodes: List<NovatvEpisode> = emptyList(),
    val seasons: List<Int> = emptyList(),
    val rawItem: String = "{}"
)

/** URL alternativa (otro CDN) con sus propias cabeceras firmadas. */
data class NovatvStreamBackup(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

/** Resultado de resolver un título/episodio a una URL reproducible. */
data class NovatvStream(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val title: String = "",
    val source: String = "",
    val backups: List<NovatvStreamBackup> = emptyList()
)

data class NovatvRow(
    val title: String,
    val items: List<NovatvCard>
)

data class NovatvChannel(
    val id: String,
    val name: String,
    val logo: String = "",
    val group: String = "",
    val url: String = "",
    val source: String = "",
    val raw: String = "{}"
)

/** Subcategoría (columna/grupo) de una fuente de TV en vivo de NovaTV. */
data class NovatvLiveSubcategory(
    val id: String,
    val name: String
)

/** Fuente guardada por el usuario (Xtream, M3U, API/JSON o addon de Stremio). */
data class NovatvUserSource(
    val id: String,
    val type: String,
    val name: String,
    val detail: String = "",
    val baseUrl: String = "",
    val isActive: Boolean = false
) {
    val typeLabel: String
        get() = when (type) {
            "xtream" -> "Xtream"
            "m3u" -> "M3U"
            "api", "json" -> "API / JSON"
            "addon" -> "Addon"
            else -> type
        }
}

data class NovatvCatalogUiState(
    val rows: List<NovatvRow> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val loadedAt: Long = 0L
)
