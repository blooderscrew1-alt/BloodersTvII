package com.example.data.novatv

import android.content.Context
import com.example.data.novatv.connectors.AddonConnector
import com.example.data.novatv.connectors.Assets
import com.example.data.novatv.connectors.ConnectorHub
import com.example.data.novatv.connectors.Http
import com.example.data.novatv.connectors.MagisConnector
import com.example.data.novatv.connectors.MovieZoneConnector
import com.example.data.novatv.connectors.Store
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fachada de los conectores NovaTV portados a BloodersTvII.
 *
 * Todo el trabajo pesado (red, JSON) lo hacen los objetos de
 * `com.example.data.novatv.connectors`; esta fachada:
 *  - inicializa assets y preferencias de NovaTV,
 *  - inyecta el mapa de conectores activos en cada llamada a [ConnectorHub],
 *  - convierte las respuestas JSON a los modelos Kotlin de la app,
 *  - resuelve la reproducción (película / episodio / canal) a URL + cabeceras.
 */
object Novatv {

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cfgStore: NovatvConfigStore? = null

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (cfgStore == null) cfgStore = NovatvConfigStore(app)
        try {
            NovatvLiveFavorites.get(app)
        } catch (_: Throwable) {
        }
        try {
            Store.init(app)
        } catch (_: Throwable) {
        }
        try {
            Assets.init(app.assets)
        } catch (_: Throwable) {
        }
    }

    fun config(context: Context): NovatvConfigStore {
        val current = cfgStore
        if (current != null) return current
        init(context)
        return cfgStore ?: NovatvConfigStore(context.applicationContext)
    }

    fun configOrNull(): NovatvConfigStore? = cfgStore

    // ------------------------------------------------------------------ utils

    private fun str(v: Any?): String = when (v) {
        null -> ""
        JSONObject.NULL -> ""
        else -> v.toString().trim()
    }

    private fun basePayload(): JSONObject {
        val p = JSONObject()
        val cfg = cfgStore
        if (cfg != null) {
            try {
                p.put("connectors", cfg.connectorsJson())
            } catch (_: Throwable) {
            }
        }
        return p
    }

    // ------------------------------------------------------------------ mapeo

    private fun cardFrom(o: JSONObject): NovatvCard? {
        val id = str(o.opt("id")).ifEmpty { str(o.opt("contentId")) }
        val title = str(o.opt("title")).ifEmpty { str(o.opt("name")) }
        if (title.isEmpty()) return null
        val kindRaw = str(o.opt("kind")).lowercase()
        val typeRaw = str(o.opt("type")).lowercase()
        val kind = when {
            kindRaw == "live" || kindRaw == "canal" || kindRaw == "en vivo" -> "live"
            kindRaw == "anime" -> "anime"
            kindRaw == "kids" || kindRaw == "infantil" -> "kids"
            kindRaw == "series" || kindRaw == "serie" || kindRaw == "tv" ||
                typeRaw == "series" || typeRaw == "tv" -> "series"
            else -> "movie"
        }
        val poster = str(o.opt("poster")).ifEmpty { str(o.opt("logo")).ifEmpty { str(o.opt("landscape")) } }
        return NovatvCard(
            id = id.ifEmpty { "novatv_" + Integer.toHexString(title.lowercase().hashCode()) },
            title = title,
            poster = poster,
            kind = kind,
            source = str(o.opt("source")),
            sourceName = str(o.opt("sourceName")),
            category = str(o.opt("category")),
            year = str(o.opt("year")),
            rating = str(o.opt("rating")).ifEmpty { str(o.opt("score")) },
            overview = str(o.opt("overview")).ifEmpty { str(o.opt("synopsis")) },
            raw = o.toString()
        )
    }

    private fun parseRows(arr: JSONArray?): List<NovatvRow> {
        val out = ArrayList<NovatvRow>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val itemsArr = row.optJSONArray("items") ?: continue
            val items = ArrayList<NovatvCard>()
            val seen = HashSet<String>()
            for (k in 0 until itemsArr.length()) {
                val o = itemsArr.optJSONObject(k) ?: continue
                val card = cardFrom(o) ?: continue
                if (seen.add(card.id)) items.add(card)
            }
            if (items.isNotEmpty()) {
                val title = str(row.opt("title")).ifEmpty { str(row.opt("name")).ifEmpty { "Magis" } }
                out.add(NovatvRow(title = title, items = items))
            }
        }
        return out
    }

    private fun parseEpisodes(arr: JSONArray?): List<NovatvEpisode> {
        val out = ArrayList<NovatvEpisode>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = str(o.opt("title")).ifEmpty { str(o.opt("name")).ifEmpty { "Episodio ${i + 1}" } }
            val season = o.optInt("season", 1).let { if (it <= 0) 1 else it }
            val ep = o.optInt("episode", o.optInt("number", i + 1)).let { if (it <= 0) i + 1 else it }
            out.add(
                NovatvEpisode(
                    id = str(o.opt("id")).ifEmpty { "ep_${season}_$ep" },
                    title = title,
                    season = season,
                    episode = ep,
                    overview = str(o.opt("overview")).ifEmpty { str(o.opt("description")) },
                    raw = o.toString()
                )
            )
        }
        return out
    }

    private fun parseSeasons(arr: JSONArray?, eps: List<NovatvEpisode>): List<Int> {
        val set = sortedSetOf<Int>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                val n = if (o != null) o.optInt("season", o.optInt("number", 0)) else arr.optInt(i, 0)
                if (n > 0) set.add(n)
            }
        }
        for (e in eps) if (e.season > 0) set.add(e.season)
        if (set.isEmpty()) set.add(1)
        return set.toList()
    }

    private fun channelFrom(o: JSONObject): NovatvChannel = NovatvChannel(
        id = str(o.opt("id")).ifEmpty { str(o.opt("channelCode")).ifEmpty { str(o.opt("url")) } },
        name = str(o.opt("name")).ifEmpty { str(o.opt("title")).ifEmpty { "Canal" } },
        logo = str(o.opt("logo")).ifEmpty { str(o.opt("poster")) },
        group = str(o.opt("group")).ifEmpty { str(o.opt("category")) },
        url = str(o.opt("url")),
        source = str(o.opt("source")),
        raw = o.toString()
    )

    // ------------------------------------------------------------------ catálogo VOD

    /** Filas del catálogo VOD para una raíz: "movies", "series", "anime", "kids" o "home". */
    fun rows(root: String, page: Int = 1): List<NovatvRow> {
        val payload = basePayload()
            .put("root", root)
            .put("page", page)
        val res = ConnectorHub.call("home", payload)
        return parseRows(res.optJSONArray("rows"))
    }

    private fun cardsFromItems(arr: JSONArray?): List<NovatvCard> {
        if (arr == null) return emptyList()
        val out = ArrayList<NovatvCard>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val card = cardFrom(o) ?: continue
            if (seen.add(card.id)) out.add(card)
        }
        return out
    }

    private fun searchPayload(q: String): JSONObject = basePayload()
        .put("query", q)
        .put("value", q)
        .put("pageNum", 1)
        .put("page", 1)

    /**
     * Búsqueda rápida solo en Magis (sin esperar a MovieZone, Xtream, Archive
     * ni al resto de conectores NovaTV). La búsqueda unificada la usa para
     * mostrar los resultados de Magis en cuanto el portal responde.
     */
    fun searchMagis(query: String): List<NovatvCard> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        if (cfgStore?.isConnectorEnabled("magis") == false) return emptyList()
        val res = ConnectorHub.call("searchMagis", searchPayload(q))
        return cardsFromItems(res.optJSONArray("items"))
    }

    /** Precarga en segundo plano las semillas/sesión de Magis (no bloquea). */
    fun warmUp() {
        if (cfgStore?.isConnectorEnabled("magis") == false) return
        try { MagisConnector.warmUp() } catch (_: Throwable) {}
    }

    fun search(query: String): List<NovatvCard> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val res = ConnectorHub.call("search", searchPayload(q))
        return cardsFromItems(res.optJSONArray("items"))
    }

    fun detail(card: NovatvCard): NovatvDetail {
        val payload = try {
            JSONObject(card.raw)
        } catch (_: Throwable) {
            JSONObject()
        }
        payload.put("id", card.id).put("contentId", card.id)
        if (payload.optString("title").isEmpty()) payload.put("title", card.title)
        if (payload.optString("name").isEmpty()) payload.put("name", card.title)
        if (payload.optString("source").isEmpty()) payload.put("source", card.source)
        if (payload.optString("kind").isEmpty()) payload.put("kind", card.kind)
        if (!payload.has("season")) payload.put("season", 1)
        val cfg = cfgStore
        if (cfg != null) payload.put("connectors", cfg.connectorsJson())
        val res = ConnectorHub.call("detail", payload)
        val itemObj = res.optJSONObject("item")
        val merged = if (itemObj != null) {
            val base = cardFrom(itemObj) ?: card
            base.copy(
                id = card.id,
                source = base.source.ifEmpty { card.source },
                sourceName = base.sourceName.ifEmpty { card.sourceName },
                poster = base.poster.ifEmpty { card.poster },
                overview = base.overview.ifEmpty { card.overview },
                year = base.year.ifEmpty { card.year },
                rating = base.rating.ifEmpty { card.rating },
                kind = if (card.kind == "movie" && base.kind == "series" && str(itemObj.opt("kind")) == "movie") card.kind else
                    if (base.kind == "movie" && card.isSeriesLike) card.kind else base.kind,
                raw = itemObj.toString()
            )
        } else card
        val eps = parseEpisodes(res.optJSONArray("episodes"))
        val seasons = parseSeasons(res.optJSONArray("seasons"), eps)
        return NovatvDetail(
            item = merged,
            episodes = eps,
            seasons = seasons,
            rawItem = itemObj?.toString() ?: card.raw
        )
    }

    fun episodes(card: NovatvCard, season: Int): List<NovatvEpisode> {
        val payload = basePayload()
            .put("contentId", card.id)
            .put("id", card.id)
            .put("season", season)
            .put("source", card.source)
            .put("name", card.title)
        val res = ConnectorHub.call("catalogEpisodes", payload)
        return parseEpisodes(res.optJSONArray("episodes"))
    }

    // ------------------------------------------------------------------ reproducción VOD

    private fun headersOf(o: JSONObject?): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (o != null) {
            for (k in o.keys()) {
                val v = str(o.opt(k))
                if (v.isNotEmpty()) out[k] = v
            }
        }
        return out
    }

    /**
     * URLs de respaldo (`backupUrls`): cada CDN espejo trae su propia URL con
     * cabeceras firmadas distintas, por eso se conservan por candidato.
     */
    private fun backupsFrom(res: JSONObject): List<NovatvStreamBackup> {
        val arr = res.optJSONArray("backupUrls") ?: return emptyList()
        val out = ArrayList<NovatvStreamBackup>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val url: String
            val headers: LinkedHashMap<String, String>
            when (item) {
                is JSONObject -> {
                    url = str(item.opt("url"))
                    headers = headersOf(item.optJSONObject("headers"))
                }
                is String -> {
                    url = item.trim()
                    headers = LinkedHashMap()
                }
                else -> continue
            }
            if (url.isEmpty() || !seen.add(url)) continue
            out.add(NovatvStreamBackup(url = url, headers = headers))
        }
        return out
    }

    private fun streamFrom(res: JSONObject, fallbackTitle: String): NovatvStream {
        val streamObj = res.optJSONObject("stream") ?: res.optJSONObject("data") ?: res
        val url = str(streamObj.opt("url"))
            .ifEmpty { str(streamObj.opt("link")) }
            .ifEmpty { str(streamObj.opt("streamUrl")) }
            .ifEmpty { str(streamObj.opt("play_url")) }
        if (url.isEmpty()) {
            throw IllegalStateException(
                str(res.opt("error")).ifEmpty { "La fuente no devolvió un stream válido." }
            )
        }
        val headers = LinkedHashMap<String, String>()
        val h = streamObj.optJSONObject("headers") ?: res.optJSONObject("headers")
        if (h != null) {
            for (k in h.keys()) {
                val v = str(h.opt(k))
                if (v.isNotEmpty()) headers[k] = v
            }
        }
        val isHls = streamObj.optBoolean("isHls", false) || url.contains(".m3u8", ignoreCase = true)
        return NovatvStream(
            url = url,
            headers = headers,
            isHls = isHls,
            title = str(streamObj.opt("title")).ifEmpty { fallbackTitle },
            source = str(streamObj.opt("source")),
            backups = backupsFrom(res)
        )
    }

    private fun directStream(url: String, title: String, merged: JSONObject): NovatvStream {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = Http.UA
        val h = merged.optJSONObject("headers")
        if (h != null) {
            for (k in h.keys()) {
                val v = str(h.opt(k))
                if (v.isNotEmpty()) headers[k] = v
            }
        }
        return NovatvStream(
            url = url,
            headers = headers,
            isHls = url.contains(".m3u8", ignoreCase = true),
            title = title,
            source = str(merged.opt("source")),
            backups = backupsFrom(merged)
        )
    }

    private fun resolveXtream(merged: JSONObject, title: String): NovatvStream {
        val id = str(merged.opt("id"))
        var sid = ""
        if (id.startsWith("xt|")) {
            val parts = id.split("|")
            sid = parts.getOrElse(1) { "" }
        }
        val sources = try {
            Store.sources()
        } catch (_: Throwable) {
            JSONArray()
        }
        val active = try {
            Store.activeId()
        } catch (_: Throwable) {
            ""
        }
        var src: JSONObject? = null
        if (sid.isNotEmpty()) {
            for (i in 0 until sources.length()) {
                val s = sources.optJSONObject(i) ?: continue
                if (s.optString("type") == "xtream" && s.optString("id") == sid) {
                    src = s
                    break
                }
            }
        }
        if (src == null) {
            for (i in 0 until sources.length()) {
                val s = sources.optJSONObject(i) ?: continue
                if (s.optString("type") != "xtream") continue
                if (sid.isEmpty() || s.optString("id") == active) {
                    src = s
                    break
                }
            }
        }
        val source = src ?: throw IllegalStateException("Configura un servidor Xtream en Magis para reproducir este contenido.")
        val kindRaw = str(merged.opt("kind")).lowercase()
        var xtKind = "movie"
        if (kindRaw.contains("serie") || kindRaw == "series" || merged.optString("series_id").isNotEmpty() ||
            id.contains("|series|") || id.contains("|episode|")
        ) xtKind = "series"
        if (kindRaw == "en vivo" || kindRaw == "canal" || kindRaw == "live" || merged.optString("stream_type") == "live") xtKind = "live"
        val streamId = str(merged.opt("stream_id"))
            .ifEmpty { str(merged.opt("streamId")) }
            .ifEmpty { id }
        val res = ConnectorHub.call(
            "xtreamPlay",
            JSONObject()
                .put("server", source.optString("server", source.optString("url", "")))
                .put("username", source.optString("username", ""))
                .put("password", source.optString("password", ""))
                .put("kind", xtKind)
                .put("streamId", streamId)
                .put("ext", str(merged.opt("ext")).ifEmpty { str(merged.opt("container_extension")) })
                .put("directSource", str(merged.opt("directSource")).ifEmpty { str(merged.opt("direct_source")) })
                .put("name", title)
        )
        return streamFrom(res, title)
    }

    private fun resolveAddon(merged: JSONObject, title: String): NovatvStream {
        val baseUrl = str(merged.opt("baseUrl"))
        if (baseUrl.isEmpty()) throw IllegalStateException("No hay un addon instalado para reproducir este contenido.")
        val typeRaw = str(merged.opt("mediaType")).ifEmpty { str(merged.opt("type")) }.lowercase()
        val kindRaw = str(merged.opt("kind")).lowercase()
        val type = when {
            typeRaw == "series" || typeRaw == "tv" -> "series"
            typeRaw == "movie" -> "movie"
            kindRaw == "series" || kindRaw == "tv" -> "series"
            else -> "movie"
        }
        val metaId = str(merged.opt("contentId"))
            .ifEmpty { str(merged.opt("addonMetaId")) }
            .ifEmpty { str(merged.opt("imdb_id")) }
            .ifEmpty { str(merged.opt("id")) }
        val res = ConnectorHub.call(
            "addonStream",
            JSONObject()
                .put("baseUrl", baseUrl)
                .put("id", metaId)
                .put("type", type)
                .put("mediaType", type)
                .put("episodeId", str(merged.opt("episodeId")).ifEmpty { str(merged.opt("episode_id")) })
                .put("name", title)
        )
        return streamFrom(res, title)
    }

    private fun resolveMovieZone(merged: JSONObject, title: String): NovatvStream {
        var cid = str(merged.opt("contentId"))
        if (cid.startsWith("mz_")) cid = cid.removePrefix("mz_")
        if (cid.isEmpty()) cid = str(merged.opt("id")).removePrefix("mz_")
        val res = MovieZoneConnector.play(JSONObject(merged.toString()).put("contentId", cid).put("name", title))
        if (res.optString("url").isEmpty()) throw IllegalStateException("Este título no tiene un stream HTTP directo disponible.")
        return directStream(res.optString("url"), title, res)
    }

    /**
     * Resuelve una película ([episode] == null) o un episodio a una URL reproducible.
     * Réplica en Kotlin de `playItem` / `playEpisode` de la app NovaTV original.
     */
    fun resolvePlay(
        card: NovatvCard,
        episode: NovatvEpisode? = null,
        season: Int = 1,
        episodeNumber: Int = 1
    ): NovatvStream {
        val merged = try {
            JSONObject(card.raw)
        } catch (_: Throwable) {
            JSONObject()
        }
        if (merged.optString("id").isEmpty()) merged.put("id", card.id)
        if (episode != null) {
            val epObj = try {
                JSONObject(episode.raw)
            } catch (_: Throwable) {
                JSONObject()
            }
            for (k in epObj.keys()) {
                val v = epObj.opt(k)
                if (v != null && v != JSONObject.NULL && !(v is String && v.isEmpty())) merged.put(k, v)
            }
            if (merged.optInt("season", 0) <= 0) {
                merged.put("season", episode.season.takeIf { it > 0 } ?: season)
            }
            if (merged.optInt("episode", 0) <= 0) {
                merged.put("episode", episode.episode.takeIf { it > 0 } ?: episodeNumber)
            }
            if (merged.optString("episodeId").isEmpty() && merged.optString("episode_id").isEmpty()) {
                merged.put("episodeId", episode.id)
            }
            val baseTitle = card.title
            merged.put("title", baseTitle + " " + episode.label)
            merged.put("name", baseTitle + " " + episode.label)
        }
        val title = str(merged.opt("title")).ifEmpty { str(merged.opt("name")).ifEmpty { card.title } }
        val kind = str(merged.opt("kind")).lowercase()
        val url = str(merged.opt("url"))
            .ifEmpty { str(merged.opt("stream")) }
            .ifEmpty { str(merged.opt("link")) }
        val sourceType = str(merged.opt("sourceType"))
            .ifEmpty { str(merged.opt("source_type")) }
            .ifEmpty { str(merged.opt("source")) }
            .lowercase()
        val isRadio = kind == "radio" || merged.optBoolean("isRadio", false)
        val isTvPlus = merged.optBoolean("isTvPlus", false) || url.startsWith("tvplus:", ignoreCase = true)
        val isLiveKind = kind == "canal" || kind == "en vivo" ||
            merged.optBoolean("isLive", false) || merged.optBoolean("is_live", false)
        val isIptv = isLiveKind || (
            url.isNotEmpty() && (
                sourceType.contains("iptv") || sourceType == "m3u" ||
                    merged.has("group") || merged.optString("tvg_id").isNotEmpty()
                )
            )

        if (isRadio) {
            if (url.isEmpty()) throw IllegalStateException("Esta emisora no tiene stream disponible.")
            val res = ConnectorHub.call("radioPlay", JSONObject().put("url", url).put("name", title))
            return streamFrom(res, title)
        }
        if (isTvPlus) {
            val code = str(merged.opt("code")).ifEmpty { str(merged.opt("tvplusCode")) }
                .ifEmpty { url.removePrefix("tvplus:") }.ifEmpty { str(merged.opt("id")) }
            val res = ConnectorHub.call("tvplusResolve", JSONObject().put("code", code))
            return streamFrom(res, title)
        }
        if (isIptv && url.isNotEmpty()) {
            return try {
                val res = ConnectorHub.call(
                    "iptvOrgPlay",
                    JSONObject()
                        .put("url", url)
                        .put("name", title)
                        .put("userAgent", str(merged.opt("userAgent")).ifEmpty { str(merged.opt("ua")) })
                        .put("referrer", str(merged.opt("referrer")).ifEmpty { str(merged.opt("referer")) })
                        .put("source", sourceType.ifEmpty { "iptv" })
                )
                streamFrom(res, title)
            } catch (_: Throwable) {
                directStream(url, title, merged)
            }
        }
        if (sourceType == "xtream" || merged.has("stream_id") || merged.has("streamId")) {
            return resolveXtream(merged, title)
        }
        if (sourceType == "addon" || str(merged.opt("baseUrl")).isNotEmpty()) {
            return resolveAddon(merged, title)
        }
        if (sourceType == "moviezone" || str(merged.opt("id")).startsWith("mz_") || card.id.startsWith("mz_")) {
            return resolveMovieZone(merged, title)
        }
        if (sourceType == "videoteca" || str(merged.opt("videotecaId")).isNotEmpty()) {
            val vid = str(merged.opt("videotecaId")).ifEmpty { str(merged.opt("id")) }
            if (vid.isEmpty()) throw IllegalStateException("No se encontró el ID de videoteca.")
            val res = ConnectorHub.call("videotecaPlay", JSONObject().put("id", vid).put("name", title))
            return streamFrom(res, title)
        }
        if (url.isNotEmpty()) {
            return directStream(url, title, merged)
        }
        // Último recurso: videoteca (Magis/Videoteca/Archive por id).
        val id = str(merged.opt("id"))
        if (id.isEmpty()) throw IllegalStateException("No hay forma de reproducir este elemento todavía.")
        val res = ConnectorHub.call(
            "videotecaPlay",
            JSONObject()
                .put("id", id)
                .put("contentId", str(merged.opt("contentId")))
                .put("seriesContentId", str(merged.opt("seriesContentId")))
                .put("name", title)
                .put("season", merged.optInt("season", 0))
                .put("episode", merged.optInt("episode", 0))
        )
        return streamFrom(res, title)
    }

    // ------------------------------------------------------------------ TV en vivo

    /** Categorías de TV en vivo disponibles según los conectores activos. */
    fun liveCategories(): List<String> {
        val cfg = cfgStore
        val out = ArrayList<String>()
        if (cfg == null || cfg.isConnectorEnabled("magis")) out.add("Magis")
        if (cfg == null || cfg.isConnectorEnabled("tvplus")) out.add("TvPlus")
        if (cfg == null || cfg.isConnectorEnabled("iptv")) out.add("TV Mundial")
        if (cfg == null || cfg.isConnectorEnabled("addon")) out.add("Addons TV")
        if (cfg == null || cfg.isConnectorEnabled("xtream")) {
            val sources = userSources()
            for (s in sources) if (s.type == "xtream") out.add("Xtream · " + s.name.ifEmpty { "Xtream" })
            for (s in sources) if (s.type == "m3u") out.add("M3U · " + s.name.ifEmpty { "M3U" })
        }
        return out
    }

    /** Subcategorías (grupos/columnas) de una fuente de TV en vivo de NovaTV. */
    fun liveSubcategories(category: String): List<NovatvLiveSubcategory> {
        val cat = category.trim()
        if (cat.isEmpty()) return emptyList()
        val res = try {
            ConnectorHub.call("novatvLiveCategories", basePayload().put("category", cat))
        } catch (_: Throwable) {
            return emptyList()
        }
        val arr = res.optJSONArray("categories") ?: return emptyList()
        val out = ArrayList<NovatvLiveSubcategory>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = str(o.opt("id")).ifEmpty { str(o.opt("name")) }
            val name = str(o.opt("name")).ifEmpty { id }
            if (id.isEmpty() || name.isEmpty()) continue
            if (out.any { it.id == id }) continue
            out.add(NovatvLiveSubcategory(id = id, name = name))
        }
        return out
    }

    fun liveChannels(
        category: String,
        offset: Int = 0,
        limit: Int = 60,
        query: String = "",
        subcategoryId: String = ""
    ): Pair<List<NovatvChannel>, Boolean> {
        val cat = category.trim()
        val low = cat.lowercase()
        val sub = subcategoryId.trim()
        val payload = basePayload()
            .put("category", cat)
            .put("subcategory", sub)
            .put("offset", offset)
            .put("limit", limit)
            .put("query", query)
        when {
            low == "magis" -> {
                payload.put("country", "latam").put("source", "magis")
                if (sub.isNotEmpty()) payload.put("columnId", sub)
            }
            low == "tvplus" -> payload.put("source", "tvplus")
            low == "addons tv" -> payload.put("source", "addon")
            low == "tv mundial" -> payload.put("country", "ALL").put("source", "all")
        }
        val res = ConnectorHub.call("iptvOrgChannels", payload)
        val arr = res.optJSONArray("channels") ?: JSONArray()
        val out = ArrayList<NovatvChannel>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(channelFrom(o))
        }
        return out to res.optBoolean("hasMore", false)
    }

    /** Resuelve un canal de TV en vivo de NovaTV a URL + cabeceras. */
    fun resolveLive(channel: NovatvChannel): NovatvStream {
        val payload = try {
            JSONObject(channel.raw)
        } catch (_: Throwable) {
            JSONObject()
        }
        val url = channel.url.ifEmpty { str(payload.opt("url")) }
        val isTvPlus = channel.source == "tvplus" || url.startsWith("tvplus:", ignoreCase = true)
        val res = if (isTvPlus) {
            val code = str(payload.opt("code")).ifEmpty { str(payload.opt("tvplusCode")) }
                .ifEmpty { url.removePrefix("tvplus:") }
            ConnectorHub.call("tvplusResolve", JSONObject().put("code", code))
        } else {
            val cfg = cfgStore
            if (cfg != null) payload.put("connectors", cfg.connectorsJson())
            payload.put("url", url)
                .put("name", channel.name)
                .put("source", channel.source.ifEmpty { "iptv" })
                .put("userAgent", str(payload.opt("userAgent")).ifEmpty { str(payload.opt("ua")) })
                .put("referrer", str(payload.opt("referrer")).ifEmpty { str(payload.opt("referer")) })
            ConnectorHub.call("iptvOrgPlay", payload)
        }
        return streamFrom(res, channel.name)
    }

    // ------------------------------------------------------------------ fuentes del usuario

    fun userSources(): List<NovatvUserSource> {
        val active = try {
            Store.activeId()
        } catch (_: Throwable) {
            ""
        }
        val out = ArrayList<NovatvUserSource>()
        val arr = try {
            Store.sources()
        } catch (_: Throwable) {
            JSONArray()
        }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val type = str(o.opt("type")).lowercase()
            val id = str(o.opt("id"))
            val name = str(o.opt("name")).ifEmpty {
                when (type) {
                    "xtream" -> "Xtream"
                    "m3u" -> "M3U"
                    "api", "json" -> "API"
                    "addon" -> "Addon"
                    else -> "Fuente"
                }
            }
            val detail = when (type) {
                "xtream" -> str(o.opt("server")).ifEmpty { str(o.opt("url")) }
                "m3u", "api", "json" -> str(o.opt("url")).ifEmpty { str(o.opt("server")) }
                "addon" -> str(o.opt("baseUrl")).ifEmpty { str(o.opt("url")) }
                else -> str(o.opt("url"))
            }
            out.add(
                NovatvUserSource(
                    id = id,
                    type = type,
                    name = name,
                    detail = detail,
                    baseUrl = str(o.opt("baseUrl")).ifEmpty { str(o.opt("url")) },
                    isActive = id.isNotEmpty() && id == active
                )
            )
        }
        return out
    }

    @Synchronized
    private fun saveNewSource(source: JSONObject): NovatvUserSource {
        val sources = try {
            Store.sources()
        } catch (_: Throwable) {
            JSONArray()
        }
        val id = source.optString("id")
        var replaced = false
        val next = JSONArray()
        for (i in 0 until sources.length()) {
            val s = sources.optJSONObject(i) ?: continue
            if (s.optString("id") == id) {
                next.put(source)
                replaced = true
            } else {
                next.put(s)
            }
        }
        if (!replaced) next.put(source)
        Store.saveSources(next)
        val hasActive = try {
            Store.activeId().isNotEmpty()
        } catch (_: Throwable) {
            false
        }
        if (!hasActive) Store.setActiveId(id)
        try {
            AddonConnector.clearCaches()
        } catch (_: Throwable) {
        }
        invalidateCaches()
        return NovatvUserSource(
            id = id,
            type = str(source.opt("type")).lowercase(),
            name = str(source.opt("name")),
            detail = str(source.opt("server")).ifEmpty { str(source.opt("url")).ifEmpty { str(source.opt("baseUrl")) } },
            isActive = true
        )
    }

    @Synchronized
    fun addXtreamSource(name: String, server: String, username: String, password: String): NovatvUserSource {
        val cleanServer = Http.normalizeServer(server)
        if (cleanServer.isEmpty()) throw IllegalArgumentException("Servidor Xtream inválido.")
        if (username.isBlank() || password.isBlank()) throw IllegalArgumentException("Usuario y contraseña son obligatorios.")
        ConnectorHub.call(
            "xtreamLogin",
            JSONObject().put("server", cleanServer).put("username", username.trim()).put("password", password.trim())
        )
        val source = JSONObject()
            .put("id", "novatv_xt_${System.currentTimeMillis()}")
            .put("type", "xtream")
            .put("name", name.trim().ifEmpty { cleanServer })
            .put("server", cleanServer)
            .put("username", username.trim())
            .put("password", password.trim())
        return saveNewSource(source)
    }

    @Synchronized
    fun addM3uSource(name: String, url: String): NovatvUserSource {
        val clean = url.trim()
        if (!clean.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) {
            throw IllegalArgumentException("URL de lista M3U inválida.")
        }
        val source = JSONObject()
            .put("id", "novatv_m3u_${System.currentTimeMillis()}")
            .put("type", "m3u")
            .put("name", name.trim().ifEmpty { "M3U" })
            .put("url", clean)
        return saveNewSource(source)
    }

    @Synchronized
    fun addApiSource(name: String, url: String, token: String): NovatvUserSource {
        val clean = url.trim()
        if (!clean.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) {
            throw IllegalArgumentException("URL de API inválida.")
        }
        ConnectorHub.call("customApiFetch", JSONObject().put("url", clean).put("token", token.trim()))
        val source = JSONObject()
            .put("id", "novatv_api_${System.currentTimeMillis()}")
            .put("type", "api")
            .put("name", name.trim().ifEmpty { "API" })
            .put("url", clean)
            .put("token", token.trim())
        return saveNewSource(source)
    }

    @Synchronized
    fun addAddonSource(url: String): NovatvUserSource {
        val clean = url.trim()
        if (clean.isEmpty()) throw IllegalArgumentException("URL del addon inválida.")
        val res = ConnectorHub.call("addonInstall", JSONObject().put("url", clean))
        val addon = res.optJSONObject("addon") ?: throw IllegalStateException("El addon no devolvió un manifiesto válido.")
        addon.put("type", "addon")
        if (addon.optString("id").isEmpty()) addon.put("id", "novatv_addon_${System.currentTimeMillis()}")
        if (addon.optString("name").isEmpty()) addon.put("name", addon.optString("baseUrl", "Addon"))
        return saveNewSource(addon)
    }

    @Synchronized
    fun removeSource(id: String) {
        if (id.isEmpty()) return
        val sources = try {
            Store.sources()
        } catch (_: Throwable) {
            JSONArray()
        }
        val next = JSONArray()
        for (i in 0 until sources.length()) {
            val s = sources.optJSONObject(i) ?: continue
            if (s.optString("id") != id) next.put(s)
        }
        Store.saveSources(next)
        val active = try {
            Store.activeId()
        } catch (_: Throwable) {
            ""
        }
        if (active == id) Store.setActiveId("")
        val addons = try {
            Store.addonSources()
        } catch (_: Throwable) {
            JSONArray()
        }
        val nextAddons = JSONArray()
        for (i in 0 until addons.length()) {
            val a = addons.optJSONObject(i) ?: continue
            if (a.optString("id") != id && a.optString("baseUrl") != id) nextAddons.put(a)
        }
        Store.saveAddonSources(nextAddons)
        try {
            AddonConnector.clearCaches()
        } catch (_: Throwable) {
        }
        invalidateCaches()
    }

    @Synchronized
    fun setActiveSource(id: String) {
        try {
            Store.setActiveId(id)
        } catch (_: Throwable) {
        }
        invalidateCaches()
    }

    fun invalidateCaches() {
        try {
            NovatvCatalogCache.invalidate()
        } catch (_: Throwable) {
        }
    }
}
