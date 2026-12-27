package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Despacha las llamadas del puente JS a los conectores portados. */
object ConnectorHub {
  private const val SOURCE_MAGIS = "magis"
  /** Tiempo máximo que la búsqueda espera a los conectores secundarios. */
  private const val SEARCH_EXTRAS_BUDGET_MS = 7_000L
  /** Categorías de TV en vivo que no vienen de los catálogos empaquetados. */
  private val LIVE_SPECIAL_CATS = listOf("Magis", "TvPlus", "TV Mundial", "Addons TV")
  private const val XT_PREFIX = "xt|"
  private const val XT_LIVE_PREFIX = "xtlive|"

  /** Fuentes guardadas por el usuario (Xtream / M3U) leídas de SharedPreferences. */
  private fun storedSources(): List<JSONObject> {
    val out = ArrayList<JSONObject>()
    try {
      val arr = Store.sources()
      for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
    } catch (_: Throwable) {}
    return out
  }

  private fun activeSourceId(): String = try { Store.activeId() } catch (_: Throwable) { "" }

  /**
   * BloodersTvII: cada conector de NovaTV se puede activar/desactivar desde
   * Ajustes > Fuentes de video > NovaTV. El mapa viaja en `payload.connectors`
   * ({"magis":true,"moviezone":false,...}); si no viene, todo está activo.
   */
  private fun isEnabled(p: JSONObject?, id: String): Boolean {
    if (p == null) return true
    val map = p.optJSONObject("connectors") ?: return true
    return map.optBoolean(id, true)
  }

  private fun activeXtream(): List<JSONObject> {
    val id = activeSourceId()
    if (id.isEmpty()) return emptyList()
    return storedSources().filter { it.optString("type") == "xtream" && it.optString("id") == id }
  }

  private fun xtSource(sourceId: String): JSONObject? =
    storedSources().firstOrNull { it.optString("id") == sourceId && it.optString("type") == "xtream" }

  /** Categorías de TV en vivo que provienen de fuentes guardadas por el usuario. */
  private fun dynamicSourceCats(): List<String> {
    val out = ArrayList<String>()
    for (s in storedSources()) when (s.optString("type")) {
      "xtream" -> out.add("Xtream · " + s.optString("name", "Xtream").ifEmpty { "Xtream" })
      "m3u" -> out.add("M3U · " + s.optString("name", "M3U").ifEmpty { "M3U" })
    }
    return out
  }

  private fun xtReqs(source: JSONObject, kind: String, p: JSONObject? = null, limit: Int = 5000, offset: Int = 0): JSONObject {
    val req = JSONObject()
      .put("id", source.optString("id"))
      .put("server", source.optString("server", source.optString("url", "")))
      .put("username", source.optString("username", ""))
      .put("password", source.optString("password", ""))
      .put("kind", kind)
      .put("offset", offset)
      .put("limit", limit)
    if (p != null) {
      req.put("query", p.optString("query", p.optString("q", "")))
      req.put("refresh", p.optBoolean("refresh", false) && offset == 0)
    }
    return req
  }

  /** Convierte un ítem de Xtream al formato de tarjeta de NovaTV (ids con prefijo xt|). */
  private fun xtCard(it: JSONObject, sid: String, sname: String, kind: String, live: Boolean): JSONObject {
    val raw = it.optString("id")
    val name = it.optString("name", it.optString("title", "Sin título")).ifEmpty { "Sin título" }
    val cat = it.optString("categoryName", "")
    val poster = it.optString("poster", it.optString("logo", ""))
    val logo = it.optString("logo", it.optString("poster", ""))
    val card = JSONObject()
      .put("id", "$XT_PREFIX$sid|$kind|$raw")
      .put("title", name).put("name", name)
      .put("poster", poster).put("logo", logo)
      .put("kind", if (live) "live" else if (kind == "series") "series" else "movie")
      .put("source", "xtream").put("sourceName", "Xtream · $sname")
      .put("category", cat)
      .put("rating", it.optString("rating", "")).put("year", it.optString("year", ""))
      .put("overview", cat.ifEmpty { "Xtream · $sname" })
      .put("_search", "$name $sname $cat xtream".lowercase())
    if (live) {
      val group = cat.ifEmpty { "Xtream" }
      card.put("group", group).put("groups", JSONArray().put(group)).put("country", "")
        .put("url", "$XT_LIVE_PREFIX$sid|$raw|" + it.optString("ext", "m3u8").ifEmpty { "m3u8" })
        .put("stream_id", raw).put("stream_type", "live")
    } else if (kind == "series") {
      card.put("series_id", raw)
    } else {
      card.put("stream_id", raw).put("ext", it.optString("ext", "mp4").ifEmpty { "mp4" })
    }
    return card
  }

  /** Filas de catálogo de addons instalados, recortadas a [maxRows]. */
  private fun addonRows(p: JSONObject, maxRows: Int): JSONArray? {
    if (!isEnabled(p, "addon")) return null
    val all = try {
      AddonConnector.catalogRows(p.optBoolean("refresh", false) && p.optInt("page", 1) <= 1, 18, 30)
    } catch (_: Throwable) { null } ?: return null
    if (all.length() == 0) return null
    if (all.length() <= maxRows) return all
    val out = JSONArray()
    for (i in 0 until maxRows) out.put(all.opt(i))
    return out
  }

  /** Filas de las fuentes del usuario (Xtream/API activas + addons instalados) para cada sección. */
  private fun userRows(root: String, p: JSONObject, page: Int): JSONArray? {
    if (page > 1) return null
    return when (root) {
      "home" -> mergeRows(xtRows("vod", p, 10, 24), xtRows("series", p, 4, 24), apiRows(p, 8, 24), addonRows(p, 6))
      "movies" -> mergeRows(xtRows("vod", p, 10, 30), apiRows(p, 10, 30), addonRows(p, 8))
      "series" -> mergeRows(xtRows("series", p, 12, 30), apiRows(p, 10, 30), addonRows(p, 10))
      "anime", "kids" -> mergeRows(apiRows(p, 8, 24), addonRows(p, 10))
      else -> null
    }
  }

  /** Filas de catálogo Xtream (películas o series) de la fuente activa. */
  private fun xtRows(kind: String, p: JSONObject, maxRows: Int = 18, perRow: Int = 30): JSONArray? {
    if (!isEnabled(p, "xtream")) return null
    val out = JSONArray()
    for (s in activeXtream()) {
      val sid = s.optString("id")
      val sname = s.optString("name", "Xtream").ifEmpty { "Xtream" }
      val res = try { XtreamConnector.catalog(xtReqs(s, kind, p, 4000)) } catch (_: Throwable) { continue }
      val items = res.optJSONArray("items") ?: continue
      val grouped = LinkedHashMap<String, JSONArray>()
      for (i in 0 until items.length()) {
        val it = items.optJSONObject(i) ?: continue
        val cat = it.optString("categoryName", "").ifEmpty { "General" }
        grouped.getOrPut(cat) { JSONArray() }.put(xtCard(it, sid, sname, kind, false))
      }
      for ((cat, arr) in grouped) {
        if (out.length() >= maxRows) break
        val rowItems = JSONArray()
        for (i in 0 until minOf(arr.length(), perRow)) rowItems.put(arr.opt(i))
        val title = "Xtream · $sname · $cat"
        out.put(JSONObject().put("title", title).put("name", title).put("source", "xtream").put("items", rowItems))
      }
      if (out.length() >= maxRows) break
    }
    return if (out.length() == 0) null else out
  }

  /** Episodios de una serie Xtream (id xt|sid|series|rawId). */
  private fun xtEpisodes(sid: String, seriesId: String, season: Int): JSONObject {
    val s = xtSource(sid) ?: throw IllegalStateException("Servidor Xtream no encontrado")
    val req = xtReqs(s, "series").put("seriesId", seriesId)
    val info = XtreamConnector.seriesInfo(req)
    val sname = s.optString("name", "Xtream").ifEmpty { "Xtream" }
    val seasons = info.optJSONArray("seasons") ?: JSONArray()
    val all = JSONArray()
    val seasonList = JSONArray()
    for (i in 0 until seasons.length()) {
      val sea = seasons.optJSONObject(i) ?: continue
      val n = sea.optInt("season", i + 1)
      seasonList.put(JSONObject().put("season", n))
      val eps = sea.optJSONArray("episodes") ?: continue
      for (k in 0 until eps.length()) {
        val e = eps.optJSONObject(k) ?: continue
        val epId = e.optString("id", "")
        val title = e.optString("title", "").ifEmpty { "Episodio ${e.optInt("episode", k + 1)}" }
        val poster = e.optString("poster", e.optString("logo", ""))
        all.put(JSONObject()
          .put("id", "$XT_PREFIX$sid|episode|$epId")
          .put("stream_id", epId).put("streamId", epId).put("series_id", seriesId)
          .put("title", title).put("name", title)
          .put("episode", e.optInt("episode", k + 1)).put("season", e.optInt("season", n))
          .put("duration", e.optString("duration", ""))
          .put("poster", poster).put("logo", poster)
          .put("ext", e.optString("ext", "mp4").ifEmpty { "mp4" })
          .put("kind", "series").put("source", "xtream").put("sourceName", "Xtream · $sname"))
      }
    }
    val page = JSONArray()
    for (i in 0 until all.length()) {
      val e = all.optJSONObject(i) ?: continue
      if (e.optInt("season", 1) == season) page.put(e)
    }
    return JSONObject().put("seasons", seasonList).put("episodes", page)
  }

  // ------------------------------------------------------------------ API/JSON propia
  private fun apiSources(): List<JSONObject> = storedSources().filter {
    val t = it.optString("type").lowercase()
    t == "api" || t == "json"
  }

  private fun activeApi(): List<JSONObject> {
    val id = activeSourceId()
    if (id.isEmpty()) return emptyList()
    return apiSources().filter { it.optString("id") == id }
  }

  private fun apiRawItems(source: JSONObject, force: Boolean = false): JSONArray? {
    val url = source.optString("url", source.optString("server", "")).trim()
    if (url.isEmpty()) return null
    val res = CustomApiConnector.fetch(JSONObject().put("url", url)
      .put("token", source.optString("token", "")).put("refresh", force))
    return CustomApiConnector.extractList(res.opt("data"))
  }

  private fun isApiSeries(it: JSONObject): Boolean {
    val type = it.optString("type", it.optString("kind", "")).lowercase()
    if (type == "series" || type == "teleplay" || type.startsWith("serie")) return true
    if ((it.optJSONArray("episodes")?.length() ?: 0) > 0) return true
    if ((it.optJSONArray("seasons")?.length() ?: 0) > 0) return true
    return false
  }

  /** Convierte una entrada de la API/JSON del usuario en tarjeta NovaTV (mismo mapeo que loadJsonCatalog). */
  private fun apiCard(it: JSONObject, sid: String, sname: String, idx: Int): JSONObject? {
    val title = it.optString("title", it.optString("name", "")).trim()
    if (title.isEmpty()) return null
    val streamUrl = it.optString("streamUrl", it.optString("url", it.optString("stream_url",
      it.optString("link", it.optString("stream", ""))))).trim()
    val group = it.optString("category", it.optString("group", it.optString("row", "Catálogo JSON"))).ifEmpty { "Catálogo JSON" }
    val series = isApiSeries(it)
    val poster = it.optString("poster", it.optString("logo", it.optString("cover", it.optString("image", it.optString("landscape", "")))))
    val backdrop = it.optString("backdrop", it.optString("landscape", poster))
    val card = JSONObject()
      .put("id", "api|$sid|$idx")
      .put("title", title).put("name", title)
      .put("poster", poster).put("logo", poster).put("backdrop", backdrop)
      .put("kind", if (series) "series" else "movie")
      .put("source", "api").put("sourceName", "API · $sname")
      .put("category", group).put("group", group).put("groups", JSONArray().put(group))
      .put("overview", it.optString("synopsis", it.optString("description", it.optString("plot",
        it.optString("overview", "")))).ifEmpty { "Contenido de tu catálogo JSON." })
      .put("year", it.optString("year", it.optString("release_year", "")))
      .put("rating", it.optString("score", it.optString("rating", "")))
      .put("genres", it.optJSONArray("genres") ?: JSONArray().put(group))
      .put("director", it.optString("director", "")).put("actors", it.optString("actors", ""))
      .put("duration", it.optString("duration", ""))
      .put("_search", "$title $group $sname api".lowercase())
    if (streamUrl.isNotEmpty()) {
      card.put("streamUrl", streamUrl)
      if (!series) card.put("url", streamUrl)
    }
    return card
  }

  /** Filas de la fuente API/JSON activa, agrupadas por categoría. */
  private fun apiRows(p: JSONObject, maxRows: Int = 18, perRow: Int = 30): JSONArray? {
    if (!isEnabled(p, "api")) return null
    val out = JSONArray()
    val force = p.optBoolean("refresh", false)
    for (s in activeApi()) {
      val sid = s.optString("id")
      val sname = s.optString("name", "API").ifEmpty { "API" }
      val raw = try { apiRawItems(s, force) } catch (_: Throwable) { null } ?: continue
      val grouped = LinkedHashMap<String, JSONArray>()
      for (i in 0 until raw.length()) {
        val it = raw.optJSONObject(i) ?: continue
        val card = apiCard(it, sid, sname, i) ?: continue
        grouped.getOrPut(card.optString("category", "Catálogo JSON").ifEmpty { "Catálogo JSON" }) { JSONArray() }.put(card)
      }
      for ((g, arr) in grouped) {
        if (out.length() >= maxRows) break
        val rowItems = JSONArray()
        for (i in 0 until minOf(arr.length(), perRow)) rowItems.put(arr.opt(i))
        val title = "API · $sname · $g"
        out.put(JSONObject().put("title", title).put("name", title).put("source", "api").put("items", rowItems))
      }
      if (out.length() >= maxRows) break
    }
    return if (out.length() == 0) null else out
  }

  private data class ApiEp(val season: Int, val card: JSONObject)

  /** Episodios embebidos de un título de API/JSON (episodes[] o seasons[].episodes[]). */
  private fun apiEpisodes(sid: String, idx: Int, season: Int): JSONObject {
    val s = apiSources().firstOrNull { it.optString("id") == sid } ?: throw IllegalStateException("Fuente API no encontrada")
    val raw = apiRawItems(s) ?: throw IllegalStateException("La API no devolvió una lista válida de títulos")
    val item = raw.optJSONObject(idx) ?: throw IllegalStateException("Título no encontrado en la API")
    val sname = s.optString("name", "API").ifEmpty { "API" }
    val eps = ArrayList<ApiEp>()
    fun addEp(e: JSONObject, defaultSeason: Int) {
      val order = eps.size
      val title = e.optString("title", e.optString("name", "")).ifEmpty { "Episodio ${order + 1}" }
      val epSeason = if (e.has("season")) e.optInt("season", defaultSeason) else defaultSeason
      val epNum = e.optInt("episode", e.optInt("number", e.optInt("episode_number", order + 1)))
      val poster = e.optString("poster", e.optString("logo", ""))
      val epUrl = e.optString("streamUrl", e.optString("url", e.optString("stream_url", e.optString("link", "")))).trim()
      val card = JSONObject()
        .put("id", "api|$sid|$idx|ep|$order")
        .put("title", title).put("name", title)
        .put("episode", epNum).put("season", epSeason)
        .put("poster", poster).put("logo", poster)
        .put("overview", e.optString("synopsis", e.optString("description", e.optString("overview", ""))))
        .put("duration", e.optString("duration", ""))
        .put("kind", "episode").put("source", "api").put("sourceName", "API · $sname")
      if (epUrl.isNotEmpty()) card.put("url", epUrl).put("streamUrl", epUrl)
      eps.add(ApiEp(epSeason, card))
    }
    val episodesArr = item.optJSONArray("episodes")
    if (episodesArr != null) {
      for (i in 0 until episodesArr.length()) episodesArr.optJSONObject(i)?.let { addEp(it, if (season > 0) season else 1) }
    } else {
      val seasonsArr = item.optJSONArray("seasons")
      if (seasonsArr != null) for (i in 0 until seasonsArr.length()) {
        val sea = seasonsArr.optJSONObject(i) ?: continue
        val n = sea.optInt("season", sea.optInt("number", i + 1))
        val list = sea.optJSONArray("episodes") ?: continue
        for (k in 0 until list.length()) list.optJSONObject(k)?.let { addEp(it, n) }
      }
    }
    val seasonList = JSONArray()
    val seenS = HashSet<Int>()
    for (e in eps) if (seenS.add(e.season)) seasonList.put(JSONObject().put("season", e.season))
    val want = if (season > 0) season else 1
    val page = JSONArray()
    for (e in eps) if (e.season == want) page.put(e.card)
    val outEps = if (page.length() > 0) page else JSONArray().also { a -> for (e in eps) a.put(e.card) }
    return JSONObject().put("seasons", seasonList).put("episodes", outEps)
  }

  // ------------------------------------------------------------------ Addons (detalle y episodios)
  private data class AddonRef(val addonId: String, val type: String, val rawId: String)

  private fun addonRef(id: String): AddonRef? {
    if (!id.startsWith("addon|")) return null
    val p = id.split("|", limit = 4)
    if (p.size < 4 || p[1].isEmpty() || p[2].isEmpty() || p[3].isEmpty()) return null
    return AddonRef(p[1], p[2], p[3])
  }

  private fun addonBaseUrl(addonId: String): String {
    val list = try { AddonConnector.installed() } catch (_: Throwable) { emptyList() }
    val hit = list.firstOrNull { it.optString("id") == addonId } ?: list.firstOrNull { it.optString("baseUrl") == addonId }
    return hit?.optString("baseUrl") ?: addonId
  }

  private fun addonEpisodes(ref: AddonRef, season: Int): JSONObject {
    val base = addonBaseUrl(ref.addonId)
    val m = AddonConnector.meta(JSONObject().put("baseUrl", base).put("type", ref.type)
      .put("id", ref.rawId).put("sourceId", ref.addonId).put("name", ref.rawId))
    val eps = m.optJSONArray("episodes") ?: JSONArray()
    val all = JSONArray()
    val seasonSet = sortedSetOf<Int>()
    for (i in 0 until eps.length()) {
      val v = eps.optJSONObject(i) ?: continue
      val s = v.optInt("season", 1)
      seasonSet.add(s)
      val vid = v.optString("id", "")
      val title = v.optString("title", "").ifEmpty { v.optString("name", "Episodio ${v.optInt("episode", i + 1)}") }
      all.put(JSONObject()
        .put("id", "addon|${ref.addonId}|${ref.type}|ep|$vid")
        .put("episodeId", vid).put("contentId", ref.rawId)
        .put("title", title).put("name", title)
        .put("season", s).put("episode", v.optInt("episode", i + 1))
        .put("poster", v.optString("poster", ""))
        .put("kind", "episode").put("source", "addon")
        .put("baseUrl", base))
    }
    val seasons = JSONArray()
    for (s in seasonSet) seasons.put(JSONObject().put("season", s))
    val want = if (season > 0) season else 1
    val page = JSONArray()
    for (i in 0 until all.length()) {
      val e = all.optJSONObject(i) ?: continue
      if (e.optInt("season", 1) == want) page.put(e)
    }
    val outEps = if (page.length() > 0) page else all
    return JSONObject().put("seasons", seasons).put("episodes", outEps)
  }

  /** Une filas de varias fuentes: agrupa por título y elimina ítems repetidos por id. */
  private fun mergeRows(vararg sources: JSONArray?): JSONArray {
    val out = JSONArray()
    val byTitle = HashMap<String, JSONObject>()
    val seenIds = HashSet<String>()
    for (src in sources) {
      if (src == null) continue
      for (i in 0 until src.length()) {
        val row = src.optJSONObject(i) ?: continue
        val title = row.optString("title", row.optString("name", "")).ifEmpty { "Contenido" }
        val items = row.optJSONArray("items") ?: row.optJSONArray("assetList") ?: continue
        val key = title.lowercase()
        var target = byTitle[key]
        val fresh = JSONArray()
        for (j in 0 until items.length()) {
          val it = items.optJSONObject(j) ?: continue
          val id = it.optString("id", it.optString("contentId", it.optString("name", "")))
          if (id.isNotEmpty() && !seenIds.add(id)) continue
          fresh.put(it)
        }
        if (fresh.length() == 0) continue
        if (target == null) {
          target = JSONObject().put("title", title).put("name", title).put("items", JSONArray())
          byTitle[key] = target
          out.put(target)
        }
        val list = target.optJSONArray("items")!!
        for (k in 0 until fresh.length()) list.put(fresh.optJSONObject(k))
      }
    }
    return out
  }

  /** Une listas de ítems eliminando repetidos por id. */
  private fun mergeItems(vararg sources: JSONArray?): JSONArray {
    val out = JSONArray()
    val seen = HashSet<String>()
    for (src in sources) {
      if (src == null) continue
      for (i in 0 until src.length()) {
        val it = src.optJSONObject(i) ?: continue
        val id = it.optString("id", it.optString("contentId", it.optString("name", "")))
        if (id.isNotEmpty() && !seen.add(id)) continue
        out.put(it)
      }
    }
    return out
  }

  private fun magisRows(root: String, page: Int, p: JSONObject? = null): JSONArray? = try {
    if (!isEnabled(p, "magis")) null else MagisConnector.rows(root, page).optJSONArray("rows")
  } catch (_: Throwable) { null }

  private fun isPortalId(id: String): Boolean = id.startsWith("portal_")

  private fun magisSearchItems(query: String, page: Int, payload: JSONObject?): JSONArray? =
    if (!isEnabled(payload, "magis")) null else try {
      MagisConnector.search(query, page).optJSONArray("items")
    } catch (_: Throwable) { null }

  /** Búsqueda en la fuente Xtream activa (películas y series). */
  private fun xtreamSearchItems(payload: JSONObject): JSONArray {
    var items = JSONArray()
    for (s in activeXtream()) {
      val sid = s.optString("id")
      val sname = s.optString("name", "Xtream").ifEmpty { "Xtream" }
      for (k in listOf("vod", "series")) {
        try {
          val res = XtreamConnector.catalog(xtReqs(s, k, payload, 30))
          val arr = res.optJSONArray("items") ?: continue
          val cards = JSONArray()
          for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { cards.put(xtCard(it, sid, sname, k, false)) }
          items = mergeItems(items, cards)
        } catch (_: Throwable) {}
      }
    }
    return items
  }

  /** Búsqueda en la fuente API/JSON activa. */
  private fun apiSearchItems(query: String): JSONArray {
    var items = JSONArray()
    for (s in activeApi()) {
      val sid = s.optString("id")
      val sname = s.optString("name", "API").ifEmpty { "API" }
      try {
        val raw = apiRawItems(s) ?: continue
        val cards = JSONArray()
        for (i in 0 until raw.length()) {
          val card = raw.optJSONObject(i)?.let { apiCard(it, sid, sname, i) } ?: continue
          if (card.optString("_search").contains(query.trim().lowercase())) cards.put(card)
        }
        items = mergeItems(items, cards)
      } catch (_: Throwable) {}
    }
    return items
  }

  /**
   * Conectores secundarios de la búsqueda (empaquetado, MovieZone, Xtream, API
   * y addons) en paralelo. Si alguno tarda más que el presupuesto se devuelve
   * lo que ya respondió, sin bloquear la búsqueda.
   */
  private fun searchExtrasParallel(payload: JSONObject, query: String): JSONArray {
    val tasks = ArrayList<() -> JSONArray?>()
    if (isEnabled(payload, "bundled")) tasks += {
      try { BundledCatalogConnector.search(query) } catch (_: Throwable) { null }
    }
    if (isEnabled(payload, "moviezone")) tasks += {
      try { MovieZoneConnector.search(payload).optJSONArray("items") } catch (_: Throwable) { null }
    }
    if (isEnabled(payload, "xtream")) tasks += { xtreamSearchItems(payload) }
    if (isEnabled(payload, "api")) tasks += { apiSearchItems(query) }
    if (isEnabled(payload, "addon")) tasks += {
      try { AddonConnector.searchItems(query) } catch (_: Throwable) { null }
    }
    if (tasks.isEmpty()) return JSONArray()
    var out = JSONArray()
    val pool = Executors.newFixedThreadPool(minOf(tasks.size, 5)) { r ->
      Thread(r, "novatv-search").apply { isDaemon = true }
    }
    try {
      val futures = tasks.map { task -> pool.submit(Callable { task() }) }
      val deadline = System.currentTimeMillis() + SEARCH_EXTRAS_BUDGET_MS
      for (f in futures) {
        val left = deadline - System.currentTimeMillis()
        val res = try {
          if (left <= 0) null else f.get(left, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) { null }
        out = mergeItems(out, res)
      }
    } finally {
      pool.shutdownNow()
    }
    return out
  }

  fun call(method: String, payload: JSONObject): JSONObject {
    val out = when (method) {
      "ping" -> JSONObject().put("ok", true).put("app", "NovaTV").put("version", "1.0.0").put("platform", "Android TV")

      // ------------------------------------------------------------------ Inicio
      "home" -> {
        val root = payload.optString("root", "home").lowercase()
        val page = payload.optInt("page", 1)
        // 1) Portal Magis en vivo (catálogo real, portable del conector original).
        val magis = magisRows(if (root == "home") "featured" else root, page, payload)
        // 2) Catálogo empaquetado (siempre disponible, sin red), deduplicado con Magis.
        val bundled = if (!isEnabled(payload, "bundled")) null else try {
          BundledCatalogConnector.rows(if (root == "home") "movies" else root, page).optJSONArray("rows")
        } catch (_: Throwable) { null }
        // 2b) Fuentes del usuario con prioridad: Xtream/API activas + catálogos de addons instalados.
        var rows = mergeRows(userRows(if (root == "home") "home" else root, payload, page), magis, bundled)
        if (root == "home" && rows.length() < 3) {
          // 3) Más filas reales de Magis para la portada.
          rows = mergeRows(rows, magisRows("movies", page, payload), magisRows("series", page, payload))
        }
        // 4) Complementar con fuentes en vivo (MovieZone / Internet Archive) si hace falta.
        if (rows.length() == 0 && isEnabled(payload, "moviezone")) {
          try {
            val mz = MovieZoneConnector.home(JSONObject().put("root", if (root == "home") "movies" else root).put("page", page))
            rows = mergeRows(rows, mz.optJSONArray("rows"))
          } catch (_: Throwable) {}
        }
        if (rows.length() == 0 && (root == "home" || root == "movies") && isEnabled(payload, "archive")) {
          try {
            val vt = ArchiveConnector.home(JSONObject().put("page", page))
            rows = mergeRows(rows, vt.optJSONArray("rows"))
          } catch (_: Throwable) {}
        }
        // Con NovaTV el catálogo VOD siempre debe poder caer a MovieZone/Videoteca
        // aunque el usuario haya desactivado Magis y el catálogo empaquetado.
        if (rows.length() == 0 && isEnabled(payload, "archive")) {
          try {
            val vt = ArchiveConnector.home(JSONObject().put("page", page))
            rows = mergeRows(rows, vt.optJSONArray("rows"))
          } catch (_: Throwable) {}
        }
        if (rows.length() == 0 && isEnabled(payload, "moviezone")) {
          try {
            val mz = MovieZoneConnector.home(JSONObject().put("root", if (root == "home") "movies" else root).put("page", page))
            rows = mergeRows(rows, mz.optJSONArray("rows"))
          } catch (_: Throwable) {}
        }
        if (rows.length() == 0) throw IllegalStateException("No se pudo cargar el catálogo. Revisa tu conexión a internet.")
        // La portada no necesita decenas de filas: limitamos para que la TV renderice ágil.
        val homeRows = if (root == "home" && rows.length() > 18) {
          val limited = JSONArray()
          for (i in 0 until 18) limited.put(rows.optJSONObject(i))
          limited
        } else rows
        JSONObject().put("ok", true).put("rows", homeRows).put("root", root)
      }

      // ------------------------------------------------------------------ Catálogo
      "catalogPage" -> {
        val root = payload.optString("root", "movies")
        val page = payload.optInt("page", 1)
        val magis = magisRows(root, page, payload)
        val bundled = if (!isEnabled(payload, "bundled")) null else try {
          BundledCatalogConnector.rows(root, page).optJSONArray("rows")
        } catch (_: Throwable) { null }
        var rows = mergeRows(userRows(root, payload, page), magis, bundled)
        if (rows.length() == 0 && isEnabled(payload, "moviezone")) {
          try { rows = mergeRows(rows, MovieZoneConnector.home(payload).optJSONArray("rows")) } catch (_: Throwable) {}
        }
        if (rows.length() == 0 && isEnabled(payload, "archive")) {
          try { rows = mergeRows(rows, ArchiveConnector.home(payload).optJSONArray("rows")) } catch (_: Throwable) {}
        }
        if (rows.length() == 0) throw IllegalStateException("No se pudo cargar el catálogo de $root")
        JSONObject().put("ok", true).put("rows", rows).put("root", root).put("page", page)
      }

      // ------------------------------------------------------------------ Búsqueda
      "search" -> {
        val query = payload.optString("query", payload.optString("value", ""))
        val page = payload.optInt("pageNum", payload.optInt("page", 1))
        val magis = magisSearchItems(query, page, payload)
        // El resto de conectores se consulta en paralelo y con un presupuesto
        // común: antes se encadenaban y la respuesta quedaba retenida por el
        // más lento (MovieZone, Xtream, Archive...). Magis ya viene de la caché
        // de la búsqueda rápida.
        val extras = searchExtrasParallel(payload, query)
        var items = mergeItems(magis, extras)
        if (items.length() < 5 && isEnabled(payload, "archive")) {
          try { items = mergeItems(items, ArchiveConnector.search(payload).optJSONArray("items")) } catch (_: Throwable) {}
        }
        JSONObject().put("ok", true).put("items", items)
      }

      // Búsqueda rápida solo en Magis: la búsqueda unificada la usa para pintar
      // resultados sin esperar al resto de conectores NovaTV.
      "searchMagis" -> {
        val query = payload.optString("query", payload.optString("value", ""))
        val page = payload.optInt("pageNum", payload.optInt("page", 1))
        JSONObject().put("ok", true).put("items", magisSearchItems(query, page, payload) ?: JSONArray())
      }

      // ------------------------------------------------------------------ Detalle
      "detail" -> {
        val id = payload.optString("contentId", payload.optString("id", ""))
        if (id.startsWith("api|")) {
          // API/JSON propia: título con episodios embebidos opcionales.
          val parts = id.split("|")
          val sid = parts.getOrElse(1) { "" }
          val idx = parts.getOrElse(2) { "-1" }.toIntOrNull() ?: -1
          val s = apiSources().firstOrNull { it.optString("id") == sid }
          val raw = try { s?.let { apiRawItems(it) } } catch (_: Throwable) { null }
          val entry = raw?.optJSONObject(idx)
          val sname = s?.optString("name", "API")?.ifEmpty { "API" } ?: "API"
          val item = if (entry != null) apiCard(entry, sid, sname, idx) ?: JSONObject() else JSONObject()
          item.put("id", id).put("source", "api").put("sourceName", "API · $sname")
            .put("title", item.optString("title", payload.optString("title", payload.optString("name", ""))))
            .put("name", item.optString("name", payload.optString("name", payload.optString("title", ""))))
          val out = JSONObject().put("ok", true).put("item", item).put("episodes", JSONArray())
          if (isApiSeries(entry ?: JSONObject())) {
            try {
              val eps = apiEpisodes(sid, idx, payload.optInt("season", 1))
              out.put("episodes", eps.optJSONArray("episodes") ?: JSONArray())
              out.put("seasons", eps.optJSONArray("seasons") ?: JSONArray())
            } catch (_: Throwable) {}
          }
          return out
        }
        if (id.startsWith("addon|")) {
          // Addon Stremio: metadatos + episodios (videos) del addon instalado.
          val ref = addonRef(id)
          if (ref != null) {
            val base = addonBaseUrl(ref.addonId)
            val out = JSONObject().put("ok", true).put("episodes", JSONArray())
            try {
              val m = AddonConnector.meta(JSONObject().put("baseUrl", base).put("type", ref.type)
                .put("id", ref.rawId).put("sourceId", ref.addonId).put("name", payload.optString("name", "")))
              val item = m.optJSONObject("item") ?: JSONObject()
              item.put("id", id).put("contentId", ref.rawId).put("baseUrl", base)
                .put("kind", if (ref.type == "movie") "movie" else "series")
                .put("source", "addon")
                .put("sourceName", item.optString("sourceName", "Addon"))
              out.put("item", item)
              val eps = addonEpisodes(ref, payload.optInt("season", 1))
              out.put("episodes", eps.optJSONArray("episodes") ?: JSONArray())
              out.put("seasons", eps.optJSONArray("seasons") ?: JSONArray())
              return out
            } catch (_: Throwable) {}
            val fallback = JSONObject(payload.toString()).put("id", id).put("contentId", ref.rawId)
              .put("baseUrl", base).put("source", "addon")
              .put("kind", if (ref.type == "movie") "movie" else "series").put("type", ref.type)
            return JSONObject().put("ok", true).put("item", fallback).put("episodes", JSONArray())
          }
        }
        if (id.startsWith(XT_PREFIX)) {
          // Xtream: serie o película de una fuente guardada por el usuario.
          val parts = id.removePrefix(XT_PREFIX).split("|", limit = 3)
          val sid = parts.getOrElse(0) { "" }
          val kind = parts.getOrElse(1) { "vod" }
          val raw = parts.getOrElse(2) { "" }
          val s = xtSource(sid)
          val sname = s?.optString("name", "Xtream")?.ifEmpty { "Xtream" } ?: "Xtream"
          val item = JSONObject(payload.toString())
            .put("id", id).put("contentId", id)
            .put("title", payload.optString("title", payload.optString("name", "")))
            .put("name", payload.optString("name", payload.optString("title", "")))
            .put("kind", if (kind == "series") "series" else "movie")
            .put("source", "xtream").put("sourceName", "Xtream · $sname")
          val out = JSONObject().put("ok", true).put("item", item).put("episodes", JSONArray())
          if (kind == "series" && raw.isNotEmpty()) {
            try {
              val eps = xtEpisodes(sid, raw, payload.optInt("season", 1))
              out.put("episodes", eps.optJSONArray("episodes") ?: JSONArray())
              out.put("seasons", eps.optJSONArray("seasons") ?: JSONArray())
            } catch (_: Throwable) {}
          }
          return out
        }
        val bundled = try { BundledCatalogConnector.detail(id) } catch (_: Throwable) { null }
        if (bundled != null && (isPortalId(id) || bundled.optString("source") == "portal")) {
          val outItem = JSONObject(bundled.toString())
          try {
            val raw = id.removePrefix("portal_")
            val preferSeries = bundled.optString("kind") != "movie"
            val m = MagisConnector.detail(raw, preferSeries)
            val mi = m.optJSONObject("item")
            if (mi != null) {
              // Conservamos los campos estables del catálogo empaquetado y refrescamos los del portal.
              for (k in listOf("contentId", "type", "programType", "isSeries", "portal", "playable", "alias", "director", "actors", "duration", "genres", "score", "rating", "year", "overview", "synopsis", "poster", "landscape", "backdrop")) {
                val v = mi.opt(k)
                if (v != null && v != JSONObject.NULL && (v !is String || v.isNotEmpty())) outItem.put(k, v)
              }
            }
            for (k in listOf("episodes", "seasons")) {
              val arr = m.optJSONArray(k)
              if (arr != null && arr.length() > 0) outItem.put(k, arr)
            }
            outItem.put("id", id).put("contentId", id.removePrefix("portal_")).put("source", "magis").put("sourceId", "portal")
          } catch (_: Throwable) {}
          return JSONObject().put("ok", true).put("item", outItem).put("episodes", outItem.optJSONArray("episodes") ?: JSONArray())
        }
        if (bundled != null) {
          JSONObject().put("ok", true).put("item", bundled).put("episodes", JSONArray())
        } else if (isPortalId(id) || payload.optString("source", "").equals("magis", true) || payload.optString("source", "").equals("portal", true)) {
          // Título descubierto en vivo desde el portal (no está en el catálogo empaquetado).
          val raw = id.removePrefix("portal_").trim()
          val m = MagisConnector.detail(raw, payload.optBoolean("preferSeries", false))
          val item = m.optJSONObject("item") ?: JSONObject().put("id", id).put("title", id)
          item.put("id", id).put("contentId", raw).put("source", "magis").put("sourceId", "portal")
          JSONObject().put("ok", true).put("item", item).put("episodes", m.optJSONArray("episodes") ?: JSONArray())
        } else {
          val src = payload.optString("source", "")
          when {
            src == "moviezone" -> MovieZoneConnector.detail(payload).put("ok", true)
            src == "archive" -> JSONObject().put("ok", true)
              .put("item", JSONObject().put("id", id)
                .put("name", payload.optString("name", "")).put("poster", payload.optString("poster", ""))
                .put("overview", payload.optString("overview", "")).put("source", "archive"))
            id.startsWith("mz_") -> MovieZoneConnector.detail(payload).put("ok", true)
            id.startsWith("vt:") -> JSONObject().put("ok", true).put("item", payload).put("episodes", JSONArray())
            else -> MovieZoneConnector.detail(payload).put("ok", true)
          }
        }
      }

      // ------------------------------------------------------------------ Episodios
      "catalogEpisodes" -> {
        val id = payload.optString("contentId", payload.optString("id", ""))
        if (id.startsWith("api|")) {
          val parts = id.split("|")
          apiEpisodes(parts.getOrElse(1) { "" }, parts.getOrElse(2) { "-1" }.toIntOrNull() ?: -1, payload.optInt("season", 1)).put("ok", true)
        } else if (id.startsWith("addon|")) {
          val ref = addonRef(id)
          if (ref == null) JSONObject().put("ok", true).put("episodes", JSONArray())
          else addonEpisodes(ref, payload.optInt("season", 1)).put("ok", true)
        } else if (id.startsWith(XT_PREFIX)) {
          val parts = id.removePrefix(XT_PREFIX).split("|", limit = 3)
          val sid = parts.getOrElse(0) { "" }
          val raw = parts.getOrElse(2) { "" }
          val eps = xtEpisodes(sid, raw, payload.optInt("season", 1))
          eps.put("ok", true)
        } else if (isPortalId(id)) {
          try {
            MagisConnector.episodes(id, payload.optInt("season", 1))
          } catch (e: Throwable) {
            try { MovieZoneConnector.episodes(payload).put("ok", true) } catch (_: Throwable) { throw e }
          }
        } else MovieZoneConnector.episodes(payload).put("ok", true)
      }

      "videotecaHome" -> ArchiveConnector.home(payload).put("ok", true)
      "videotecaSearch" -> ArchiveConnector.search(payload).put("ok", true)

      // ------------------------------------------------------------------ Reproducción
      "videotecaPlay" -> {
        val id = payload.optString("id", payload.optString("contentId", ""))
        if (MagisConnector.isPortalId(id)) {
          try {
            MagisConnector.resolveVod(payload)
          } catch (e: Throwable) {
            try { BundledCatalogConnector.play(payload).put("ok", true) } catch (_: Throwable) { throw e }
          }
        } else try {
          BundledCatalogConnector.play(payload).put("ok", true)
        } catch (_: Throwable) { ArchiveConnector.play(payload).put("ok", true) }
      }

      // ------------------------------------------------------------------ Magis directo
      "magisHome" -> MagisConnector.rows(payload.optString("root", "movies"), payload.optInt("page", 1))
      "magisSearch" -> MagisConnector.search(payload.optString("query", payload.optString("value", "")), payload.optInt("page", payload.optInt("pageNum", 1)))
      "magisDetail" -> MagisConnector.detail(payload.optString("contentId", payload.optString("id", "")).removePrefix("portal_"), payload.optBoolean("preferSeries", false))
      "magisEpisodes" -> MagisConnector.episodes(payload.optString("contentId", payload.optString("id", "")), payload.optInt("season", 1))
      "magisPlay" -> if (payload.optString("channelCode", "").isNotEmpty()) {
        MagisConnector.resolveLive(payload.optString("channelCode"))
      } else MagisConnector.resolveVod(payload)
      "magisLiveChannels" -> MagisConnector.liveChannels(payload)
      "magisLivePlay" -> MagisConnector.resolveLive(payload.optString("channelCode", payload.optString("code", "")))
      "magisStatus" -> MagisConnector.status()
      "magisReset" -> { MagisConnector.reset(); JSONObject().put("ok", true) }

      "bundledRows" -> BundledCatalogConnector.rows(payload.optString("root", "home"), payload.optInt("page", 1))
      "bundledSearch" -> JSONObject().put("ok", true).put("items", BundledCatalogConnector.search(payload.optString("query", "")))
      "bundledPlay" -> BundledCatalogConnector.play(payload).put("ok", true)

      // ------------------------------------------------------------------ TV en vivo
      "iptvBundled" -> BundledCatalogConnector.iptv(payload)
      // Subcategorías (grupos/columnas) de TV en vivo de cada fuente NovaTV.
      "novatvLiveCategories" -> {
        val p = payload
        val category = p.optString("category", "").trim()
        val low = category.lowercase()
        val cats = JSONArray()
        fun addCat(id: String, name: String) {
          val n = name.trim()
          if (n.isEmpty()) return
          val i = id.trim().ifEmpty { n }
          for (k in 0 until cats.length()) if (cats.optJSONObject(k)?.optString("id") == i) return
          cats.put(JSONObject().put("id", i).put("name", n))
        }
        try {
          when {
            low == "magis" -> {
              if (isEnabled(p, "magis")) {
                val arr = MagisConnector.liveCategories()
                for (i in 0 until arr.length()) {
                  val o = arr.optJSONObject(i) ?: continue
                  addCat(o.optString("id"), o.optString("name"))
                }
              }
            }
            low == "tvplus" -> {}
            low == "addons tv" -> {
              if (isEnabled(p, "addon")) {
                val res = AddonConnector.liveChannels(JSONObject(p.toString()).put("limit", 10))
                val arr = res.optJSONArray("categories") ?: JSONArray()
                for (i in 0 until arr.length()) {
                  val o = arr.optJSONObject(i) ?: continue
                  addCat(o.optString("id"), o.optString("name"))
                }
              }
            }
            low.startsWith("xtream \u00b7 ") -> {
              if (isEnabled(p, "xtream")) {
                val sname = category.substring("xtream \u00b7 ".length).trim()
                val src = storedSources().firstOrNull {
                  it.optString("type") == "xtream" &&
                    it.optString("name", "Xtream").ifEmpty { "Xtream" }.equals(sname, true)
                }
                if (src != null) {
                  val res = XtreamConnector.catalog(xtReqs(src, "live", JSONObject().put("limit", 1)))
                  val arr = res.optJSONArray("categories") ?: JSONArray()
                  for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    addCat(o.optString("id"), o.optString("name"))
                  }
                }
              }
            }
            low.startsWith("m3u \u00b7 ") -> {
              if (isEnabled(p, "xtream")) {
                val sname = category.substring("m3u \u00b7 ".length).trim()
                val src = storedSources().firstOrNull {
                  it.optString("type") == "m3u" &&
                    it.optString("name", "M3U").ifEmpty { "M3U" }.equals(sname, true)
                }
                val url = src?.optString("url", src.optString("server", ""))?.trim().orEmpty()
                if (url.isNotEmpty()) {
                  val res = IptvConnector.custom(JSONObject()
                    .put("url", url).put("offset", 0).put("limit", 10))
                  val arr = res.optJSONArray("categories") ?: JSONArray()
                  for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    addCat(o.optString("id"), o.optString("name"))
                  }
                }
              }
            }
            low == "tv mundial" || p.optString("source").equals("all", true) || p.optString("source").equals("iptv-org", true) -> {
              if (isEnabled(p, "iptv")) {
                val p2 = JSONObject(p.toString())
                p2.put("category", "all").put("country", "ALL")
                p2.put("source", if (p.optString("source").equals("free-tv", true)) "free-tv" else "all")
                p2.put("offset", 0).put("limit", 10)
                val res = IptvConnector.channels(p2)
                val arr = res.optJSONArray("categories") ?: JSONArray()
                for (i in 0 until arr.length()) {
                  val o = arr.optJSONObject(i) ?: continue
                  addCat(o.optString("id", o.optString("name")), o.optString("name"))
                }
              }
            }
          }
        } catch (_: Throwable) {}
        JSONObject().put("categories", cats)
      }
      "iptvOrgChannels" -> {
        val p = payload
        val category = p.optString("category", "").trim().lowercase()
        val country = p.optString("country", "").trim().lowercase()
        val source = p.optString("source", "").trim().lowercase()
        // Categorías especiales de TV en vivo (las del live-fallback original + Magis + fuentes guardadas).
        fun special(res: JSONObject, withSourceCats: Boolean = false): JSONObject {
          val cats = JSONArray()
          for (name in LIVE_SPECIAL_CATS) cats.put(JSONObject().put("name", name))
          if (withSourceCats) for (name in dynamicSourceCats()) cats.put(JSONObject().put("name", name))
          res.put("categories", cats)
          return res
        }
        val dynCats = dynamicSourceCats()
        // Canales en vivo de un servidor Xtream guardado: "Xtream · <nombre>"
        fun xtLiveChannels(sname: String): JSONObject {
          val src = storedSources().firstOrNull {
            it.optString("type") == "xtream" && it.optString("name", "Xtream").ifEmpty { "Xtream" }.lowercase() == sname.lowercase()
          } ?: return JSONObject().put("channels", JSONArray()).put("total", 0).put("hasMore", false)
          val offset = Math.max(0, p.optInt("offset", 0))
          val limit = Math.max(10, Math.min(150, p.optInt("limit", 60)))
          val req = xtReqs(src, "live", p, limit, offset)
          val sub = p.optString("subcategory", "").trim()
          if (sub.isNotEmpty()) req.put("categoryId", sub)
          val res = XtreamConnector.catalog(req)
          val arr = res.optJSONArray("items") ?: JSONArray()
          val page = JSONArray()
          val sid = src.optString("id")
          val name = src.optString("name", "Xtream").ifEmpty { "Xtream" }
          for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { page.put(xtCard(it, sid, name, "live", true)) }
          return JSONObject().put("channels", page).put("total", res.optInt("total", page.length()))
            .put("hasMore", res.optBoolean("hasMore", false)).put("source", "xtream")
        }
        // Canales de una lista M3U guardada por el usuario: "M3U · <nombre>"
        fun m3uSavedChannels(sname: String): JSONObject {
          val src = storedSources().firstOrNull {
            it.optString("type") == "m3u" && it.optString("name", "M3U").ifEmpty { "M3U" }.lowercase() == sname.lowercase()
          } ?: return JSONObject().put("channels", JSONArray()).put("total", 0).put("hasMore", false)
          val url = src.optString("url", src.optString("server", "")).trim()
          if (url.isEmpty()) return JSONObject().put("channels", JSONArray()).put("total", 0).put("hasMore", false)
          val res = IptvConnector.custom(JSONObject(p.toString()).put("url", url))
          val arr = res.optJSONArray("channels") ?: JSONArray()
          for (i in 0 until arr.length()) arr.optJSONObject(i)?.put("source", "custom")?.put("sourceName", "M3U · $sname")
          res.put("source", "m3u")
          return res
        }
        when {
          category == "magis" || country == "latam" || source == "magis" ->
            special(MagisConnector.liveChannels(p))
          category == "tvplus" || source == "tvplus" ->
            special(ExtraSourcesConnector.tvplusChannels(p))
          category == "addons tv" || source == "addon" ->
            special(AddonConnector.liveChannels(p), true)
          category.startsWith("xtream · ") ->
            special(xtLiveChannels(category.removePrefix("xtream · ")), true)
          category.startsWith("m3u · ") ->
            special(m3uSavedChannels(category.removePrefix("m3u · ")), true)
          category == "tv mundial" || source == "iptv-org" || source == "free-tv" -> {
            // IPTV-Org + Free-TV en directo (la misma lista que service/iptv-org.js).
            val res = try {
              val p2 = JSONObject(p.toString())
              val sub = p.optString("subcategory", "").trim()
              p2.put("category", if (sub.isEmpty()) "all" else sub)
              p2.put("country", if (country.isEmpty() || country == "latam") "ALL" else country.uppercase())
              p2.put("source", if (source == "free-tv") "free-tv" else "all")
              IptvConnector.channels(p2)
            } catch (_: Throwable) {
              JSONObject().put("channels", JSONArray()).put("total", 0).put("hasMore", false)
                .put("countries", JSONArray()).put("source", "iptv-org")
            }
            res.put("ok", true)
            special(res, true)
          }
          else -> {
            var base: JSONObject? = try { BundledCatalogConnector.iptv(p) } catch (_: Throwable) { null }
            if (base == null) {
              // Lista empaquetada no disponible: usar directamente los canales Magis.
              special(MagisConnector.liveChannels(p))
            } else {
              if (p.optInt("offset", 0) <= 0) {
                val cats = JSONArray()
                for (name in LIVE_SPECIAL_CATS) cats.put(JSONObject().put("name", name))
                for (name in dynCats) cats.put(JSONObject().put("name", name))
                val old = base.optJSONArray("categories") ?: JSONArray()
                for (i in 0 until old.length()) {
                  val c = old.optJSONObject(i) ?: continue
                  if (LIVE_SPECIAL_CATS.none { it.equals(c.optString("name"), true) } &&
                    dynCats.none { it.equals(c.optString("name"), true) }) cats.put(c)
                }
                base.put("categories", cats)
              }
              base
            }
          }
        }
      }
      "iptvCustomChannels" -> IptvConnector.custom(payload).put("ok", true)
      "fetchM3u" -> IptvConnector.fetchM3u(payload).put("ok", true)
      "iptvOrgPlay", "fetchM3uPlay", "bundledIptvPlay" -> {
        val url = payload.optString("url", "").trim()
        if (url.startsWith("magis:", true)) MagisConnector.resolveLive(url)
        else if (url.startsWith(XT_LIVE_PREFIX, true)) {
          // Canal en vivo de un servidor Xtream guardado: xtlive|<sourceId>|<streamId>|<ext>
          val parts = url.substring(XT_LIVE_PREFIX.length).split("|")
          val sid = parts.getOrElse(0) { "" }
          val s = xtSource(sid) ?: throw IllegalStateException("Servidor Xtream no encontrado")
          XtreamConnector.play(xtReqs(s, "live").put("streamId", parts.getOrElse(1) { "" })
            .put("ext", parts.getOrElse(2) { "m3u8" }.ifEmpty { "m3u8" })
            .put("name", payload.optString("name", ""))).put("ok", true)
        }
        else if (url.startsWith("addon:", true)) {
          // Canal de TV en vivo de un addon: addon:<baseUrl>|<type>|<id>
          val parts = url.removePrefix("addon:").split("|", limit = 3)
          if (parts.size < 3) throw IllegalArgumentException("Canal de addon inválido")
          AddonConnector.stream(JSONObject()
            .put("baseUrl", parts[0]).put("mediaType", parts[1]).put("id", parts[2])
            .put("name", payload.optString("name", ""))).put("ok", true)
        }
        else if (payload.optString("source") == "api" && url.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) {
          // Stream directo de un título/episodio de API/JSON propia.
          val isHls = Regex("\\.m3u8(?:[?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)
          JSONObject().put("url", url).put("headers", JSONObject()).put("isHls", isHls)
            .put("mime", if (isHls) "application/x-mpegURL" else "video/mp4")
            .put("title", payload.optString("name", "")).put("source", "api").put("ok", true)
        }
        else IptvConnector.play(payload).put("ok", true)
      }

      // ------------------------------------------------------------------ Resto de fuentes
      "xtreamLogin" -> XtreamConnector.login(payload).put("ok", true)
      "xtreamCatalog" -> XtreamConnector.catalog(payload).put("ok", true)
      "xtreamSeriesInfo" -> XtreamConnector.seriesInfo(payload).put("ok", true)
      "xtreamPlay" -> XtreamConnector.play(payload).put("ok", true)
      "tvplusResolve" -> TvPlusConnector.resolve(payload).put("ok", true)
      "tigreArgentina" -> ExtraSourcesConnector.tigre(payload).put("ok", true)
      "liveFallback" -> ExtraSourcesConnector.liveFallback(payload).put("ok", true)
      "magisResolve" -> {
        val code = payload.optString("channelCode", payload.optString("code", "")).trim()
        val content = payload.optString("contentId", "").trim()
        if (payload.optString("url", "").trim().startsWith("magis:", true)) {
          MagisConnector.resolveLive(payload.optString("url").trim())
        } else if (code.isNotEmpty() && (payload.has("url").not() || payload.optString("url").trim().isEmpty())) {
          MagisConnector.resolveLive(code)
        } else if (content.isNotEmpty() || isPortalId(payload.optString("id", ""))) {
          MagisConnector.resolveVod(payload)
        } else ExtraSourcesConnector.magis(payload).put("ok", true)
      }
      "radioStations" -> RadioConnector.stations(payload).put("ok", true)
      "radioClick" -> RadioConnector.click(payload).put("ok", true)
      "radioPlay" -> RadioConnector.play(payload).put("ok", true)
      "customApiFetch" -> CustomApiConnector.fetch(payload).put("ok", true)
      "addonInstall" -> AddonConnector.install(payload).put("ok", true)
      "addonCatalog" -> AddonConnector.catalog(payload).put("ok", true)
      "addonMeta" -> AddonConnector.meta(payload).put("ok", true)
      "addonStream" -> AddonConnector.stream(payload).put("ok", true)
      else -> throw IllegalArgumentException("Método desconocido: $method")
    }
    if (!out.has("ok")) out.put("ok", true)
    return out
  }
}
