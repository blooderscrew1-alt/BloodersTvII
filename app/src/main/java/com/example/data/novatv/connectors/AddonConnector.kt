package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject

/** Conectores Stremio manifest.json: catálogos, metadatos y streams. */
object AddonConnector {
  private val cache = HashMap<String, Pair<Long, JSONObject>>()
  private const val TTL = 15 * 60 * 1000L

  private fun baseFrom(raw: String): String {
    var s = raw.trim().replace(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
    if (s.contains("/manifest.json")) s = s.substringBefore("/manifest.json")
    return s.trimEnd('/')
  }

  private fun manifest(base: String, force: Boolean): JSONObject {
    val hit = cache[base]
    if (!force && hit != null && System.currentTimeMillis() - hit.first < TTL) return hit.second
    val raw = Http.text("$base/manifest.json", timeoutMs = 30000)
    val m = JSONObject(raw)
    cache[base] = System.currentTimeMillis() to m
    return m
  }

  fun install(p: JSONObject): JSONObject {
    val base = baseFrom(p.optString("url", ""))
    if (!base.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) throw IllegalArgumentException("URL de manifest.json no válida")
    val m = manifest(base, true)
    val types = JSONArray()
    val arr = m.optJSONArray("types") ?: JSONArray()
    for (i in 0 until arr.length()) types.put(arr.optString(i))
    return JSONObject()
      .put("addon", JSONObject()
        .put("id", m.optString("id", base))
        .put("name", m.optString("name", base))
        .put("version", m.optString("version", ""))
        .put("description", m.optString("description", ""))
        .put("baseUrl", base)
        .put("url", base)
        .put("types", types)
        .put("type", "addon"))
      .put("manifest", m)
  }

  fun catalog(p: JSONObject): JSONObject {
    val base = baseFrom(p.optString("baseUrl", p.optString("url", "")))
    val id = p.optString("id", "").ifEmpty { "org.stremio.cinemeta" }
    val type = p.optString("type", "movie")
    val catalogId = p.optString("catalogId", "").ifEmpty { id }
    val skip = Math.max(0, p.optInt("skip", 0))
    val m = try { manifest(base, false) } catch (_: Throwable) { JSONObject() }
    val extras = m.optJSONArray("catalogs")?.let { catalogs ->
      for (i in 0 until catalogs.length()) {
        val c = catalogs.optJSONObject(i) ?: continue
        if (c.optString("type", "") == type && (c.optString("id", "") == catalogId || catalogId.isEmpty()))
          return@let c.optJSONArray("extra") ?: JSONArray()
      }
      null
    } ?: JSONArray()
    var extraPath = ""
    val search = p.optString("search", "").trim()
    if (search.isNotEmpty()) extraPath = "/search=${java.net.URLEncoder.encode(search, "UTF-8")}"
    else for (i in 0 until extras.length()) {
      val e = extras.optJSONObject(i) ?: continue
      if (e.optString("name", "") == "skip") {
        extraPath = "/skip=$skip"; break
      }
    }
    val url = "$base/catalog/$type/$catalogId$extraPath.json"
    val data = Http.json(url, timeoutMs = 45000)
    val metas = data.optJSONArray("metas") ?: JSONArray()
    val items = JSONArray()
    for (i in 0 until metas.length()) {
      val meta = metas.optJSONObject(i) ?: continue
      items.put(toItem(meta, base, id, type))
    }
    return JSONObject().put("items", items).put("total", items.length()).put("hasMore", items.length() >= 20)
  }

  private fun toItem(meta: JSONObject, base: String, addonId: String, type: String): JSONObject {
    val id = meta.optString("id", "")
    return JSONObject()
      .put("id", "addon|${addonId.replace("|", "_")}|$type|$id")
      .put("contentId", id)
      .put("type", type)
      .put("name", meta.optString("name", ""))
      .put("title", meta.optString("name", ""))
      .put("kind", if (type == "series" || type == "tv") "series" else if (type == "tv") "tv" else "movie")
      .put("year", meta.optString("releaseInfo", ""))
      .put("score", meta.optString("imdbRating", ""))
      .put("overview", meta.optString("description", ""))
      .put("synopsis", meta.optString("description", ""))
      .put("poster", meta.optString("poster", ""))
      .put("backdrop", meta.optString("background", meta.optString("poster", "")))
      .put("genres", meta.optJSONArray("genres") ?: JSONArray())
      .put("source", "addon")
      .put("sourceId", addonId)
      .put("baseUrl", base)
      .put("mediaType", type)
  }

  fun meta(p: JSONObject): JSONObject {
    val base = baseFrom(p.optString("baseUrl", ""))
    val type = p.optString("type", "movie")
    val id = p.optString("id", "")
    val data = Http.json("$base/meta/$type/${java.net.URLEncoder.encode(id, "UTF-8")}.json", timeoutMs = 30000)
    val m = data.optJSONObject("meta") ?: data
    val item = toItem(m, base, p.optString("sourceId", "addon"), type)
    val videos = JSONArray()
    if (type == "series") {
      val list = m.optJSONArray("videos") ?: JSONArray()
      for (i in 0 until list.length()) {
        val v = list.optJSONObject(i) ?: continue
        videos.put(JSONObject()
          .put("id", v.optString("id", ""))
          .put("name", v.optString("title", "Episodio ${v.optInt("episode", i + 1)}"))
          .put("title", v.optString("title", ""))
          .put("season", v.optInt("season", 1))
          .put("episode", v.optInt("episode", i + 1))
          .put("poster", v.optString("thumbnail", ""))
          .put("kind", "episode")
          .put("source", "addon"))
      }
    }
    return JSONObject().put("item", item).put("itemMeta", m).put("episodes", videos)
  }

  fun stream(p: JSONObject): JSONObject {
    val base = baseFrom(p.optString("baseUrl", ""))
    val type = p.optString("mediaType", p.optString("type", "movie"))
    val id = p.optString("id", p.optString("contentId", ""))
    val videoId = p.optString("episodeId", "")
    val path = if (videoId.isNotEmpty()) "/$type/$id/$videoId" else "/$type/$id"
    val data = Http.json("$base/stream$path.json", timeoutMs = 45000)
    val streams = data.optJSONArray("streams") ?: JSONArray()
    val headers = JSONObject()
    var chosen = ""
    for (i in 0 until streams.length()) {
      val s = streams.optJSONObject(i) ?: continue
      val url = s.optString("url", "")
      if (url.startsWith("http://") || url.startsWith("https://")) { chosen = url; break }
      val yt = s.optString("ytId", "")
      if (yt.isNotEmpty() && chosen.isEmpty()) chosen = "https://www.youtube.com/watch?v=$yt"
      val infoHash = s.optString("infoHash", "")
      if (infoHash.isNotEmpty() && chosen.isEmpty()) {
        val sources = s.optJSONArray("sources")
        if (sources != null && sources.length() > 0) chosen = sources.optString(0)
      }
      val h = s.optJSONObject("headers")
      if (h != null && chosen.isNotEmpty()) for (k in h.keys()) headers.put(k, h.optString(k))
    }
    if (chosen.isEmpty()) throw IllegalStateException("El addon no devolvió un stream HTTP reproducible (puede ser torrent)")
    if (headers.length() == 0) headers.put("User-Agent", Http.UA)
    return JSONObject()
      .put("url", chosen)
      .put("headers", headers)
      .put("isHls", chosen.contains("m3u8"))
      .put("mime", if (chosen.contains("m3u8")) "application/x-mpegURL" else "video/mp4")
      .put("title", p.optString("name", p.optString("title", "")))
      .put("source", "addon")
  }

  // ---------------------------------------------------------------------------
  // Catálogos de addons como filas de Inicio / Catálogo (port de loadAddonCatalog)
  // ---------------------------------------------------------------------------
  private var rowsCacheAt = 0L
  private var rowsCache: JSONArray = JSONArray()

  /** Vacía catálogos en memoria (pruebas / recarga forzada). */
  fun clearCaches() {
    synchronized(this) {
      rowsCache = JSONArray(); rowsCacheAt = 0
      liveCache = JSONArray(); liveCacheAt = 0
    }
  }

  private fun usableCatalogs(m: JSONObject): List<JSONObject> {
    val out = ArrayList<JSONObject>()
    val raw = m.optJSONArray("catalogs") ?: return out
    for (i in 0 until raw.length()) {
      val c = raw.optJSONObject(i) ?: continue
      val type = c.optString("type", "")
      val cid = c.optString("id", "")
      if (type.isEmpty() || cid.isEmpty()) continue
      if (type == "tv" || type == "channel") continue
      if ((c.optJSONArray("extraRequired")?.length() ?: 0) > 0) continue
      var required = false
      val extra = c.optJSONArray("extra")
      if (extra != null) for (k in 0 until extra.length()) if (extra.optJSONObject(k)?.optBoolean("isRequired", false) == true) required = true
      if (required) continue
      out.add(c)
      if (out.size >= 18) break
    }
    return out
  }

  /** Filas de catálogo de todos los addons instalados; addons sólo-stream usan Cinemeta para navegar. */
  fun catalogRows(force: Boolean = false, maxRows: Int = 18, perRow: Int = 30): JSONArray {
    if (!force && System.currentTimeMillis() - rowsCacheAt < 5 * 60 * 1000L && rowsCache.length() > 0) return rowsCache
    val out = JSONArray()
    val addons = installed()
    for (a in addons) {
      if (out.length() >= maxRows) break
      val base = a.optString("baseUrl", "")
      val addonName = a.optString("name", "Addon").ifEmpty { "Addon" }
      val addonId = a.optString("id", base).ifEmpty { base }
      val m = try { manifest(base, false) } catch (_: Throwable) { continue }
      var cats = usableCatalogs(m)
      var host = base
      if (cats.isEmpty()) {
        // Addon de solo streams (estilo Stremio/Nuvio): navegar con catálogos públicos de Cinemeta.
        host = "https://v3-cinemeta.strem.io"
        cats = listOf(
          JSONObject().put("type", "movie").put("id", "top").put("name", "Películas populares"),
          JSONObject().put("type", "series").put("id", "top").put("name", "Series populares")
        )
      }
      for (c in cats) {
        if (out.length() >= maxRows) break
        val type = c.optString("type", "movie")
        val cid = c.optString("id", "")
        val data = try { Http.json("$host/catalog/$type/$cid.json", timeoutMs = 30000) } catch (_: Throwable) { continue }
        val metas = data.optJSONArray("metas") ?: continue
        val items = JSONArray()
        for (k in 0 until minOf(metas.length(), perRow)) {
          val meta = metas.optJSONObject(k) ?: continue
          if (meta.optString("name", "").isEmpty()) continue
          // baseUrl = addon real (resuelve streams); el catálogo puede venir de otro host (Cinemeta).
          items.put(toItem(meta, base, addonId, type).put("sourceName", "Addon · $addonName"))
        }
        if (items.length() == 0) continue
        val title = addonName + " · " + c.optString("name", if (type == "series") "Series" else "Películas").ifEmpty { type }
        out.put(JSONObject().put("title", title).put("name", title).put("source", "addon").put("items", items))
      }
    }
    if (out.length() > 0) synchronized(this) { rowsCache = out; rowsCacheAt = System.currentTimeMillis() }
    return out
  }

  /** Busca en los catálogos de addons ya cargados (sin red). */
  fun searchItems(query: String): JSONArray {
    val out = JSONArray()
    val q = query.trim().lowercase()
    if (q.isEmpty()) return out
    val rows = try { catalogRows() } catch (_: Throwable) { return out }
    val seen = HashSet<String>()
    for (i in 0 until rows.length()) {
      val items = rows.optJSONObject(i)?.optJSONArray("items") ?: continue
      for (k in 0 until items.length()) {
        val it = items.optJSONObject(k) ?: continue
        val name = it.optString("name", it.optString("title", ""))
        if (!name.lowercase().contains(q)) continue
        val id = it.optString("id", "")
        if (seen.add(id)) out.put(it)
      }
    }
    return out
  }

  // ---------------------------------------------------------------------------
  // TV en vivo de addons (catálogos con type "tv" / "channel")
  // ---------------------------------------------------------------------------
  private var liveCacheAt = 0L
  private var liveCache: JSONArray = JSONArray()

  fun installed(): List<JSONObject> {
    val out = LinkedHashMap<String, JSONObject>()
    fun add(a: JSONObject?) {
      if (a == null) return
      val base = baseFrom(a.optString("baseUrl", a.optString("url", "")))
      if (!base.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) return
      if (out.containsKey(base)) return
      out[base] = JSONObject().put("baseUrl", base)
        .put("name", a.optString("name", a.optString("addonName", "Addon")))
        .put("id", a.optString("addonId", a.optString("id", base)))
    }
    try {
      val src = Store.sources()
      for (i in 0 until src.length()) {
        val s = src.optJSONObject(i) ?: continue
        if (s.optString("type") == "addon") add(s)
      }
    } catch (_: Throwable) {}
    try {
      val ad = Store.addonSources()
      for (i in 0 until ad.length()) add(ad.optJSONObject(i))
    } catch (_: Throwable) {}
    return out.values.toList()
  }

  /** Canales `type: "tv"` de los addons instalados, como fila de TV en vivo. */
  fun liveChannels(p: JSONObject): JSONObject {
    val query = p.optString("query", p.optString("q", "")).trim().lowercase()
    val offset = Math.max(0, p.optInt("offset", 0))
    val limit = Math.max(10, Math.min(150, p.optInt("limit", 60)))
    val force = p.optBoolean("refresh", false)
    val addons = ArrayList<JSONObject>()
    val custom = p.optJSONArray("addons")
    if (custom != null) {
      for (i in 0 until custom.length()) custom.optJSONObject(i)?.let { addons.add(it) }
    } else addons.addAll(installed())
    val fresh = System.currentTimeMillis() - liveCacheAt < 5 * 60 * 1000L
    if (force || !fresh || (liveCache.length() == 0 && addons.isNotEmpty())) {
      val all = JSONArray()
      for (a in addons) {
        val base = baseFrom(a.optString("baseUrl", a.optString("url", "")))
        val addonName = a.optString("name", "Addon").ifEmpty { "Addon" }
        val m = try { manifest(base, false) } catch (_: Throwable) { continue }
        val cats = m.optJSONArray("catalogs") ?: continue
        for (c in 0 until cats.length()) {
          val cat = cats.optJSONObject(c) ?: continue
          val type = cat.optString("type", "").lowercase()
          val cid = cat.optString("id", "")
          if ((type != "tv" && type != "channel") || cid.isEmpty()) continue
          val catName = cat.optString("name", addonName).ifEmpty { addonName }
          val data = try { Http.json("$base/catalog/$type/$cid.json", timeoutMs = 30000) } catch (_: Throwable) { continue }
          val metas = data.optJSONArray("metas") ?: continue
          for (k in 0 until minOf(metas.length(), 200)) {
            val meta = metas.optJSONObject(k) ?: continue
            val id = meta.optString("id", "").trim()
            val name = meta.optString("name", "").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            all.put(JSONObject()
              .put("id", "addon_${addonName}_${type}_$id")
              .put("name", name).put("title", name)
              .put("logo", meta.optString("poster", meta.optString("logo", "")))
              .put("group", "Addon · $addonName").put("groups", JSONArray().put("Addon · $addonName"))
              .put("country", "").put("category", catName)
              .put("url", "addon:$base|$type|$id").put("source", "addon")
              .put("addonId", addonName)
              .put("_search", "$name $addonName $catName tv en vivo".lowercase()))
          }
        }
      }
      synchronized(this) { liveCache = all; liveCacheAt = System.currentTimeMillis() }
    }
    val source = synchronized(this) { liveCache }
    val sub = p.optString("subcategory", "").trim()
    val filtered = JSONArray()
    val catNames = LinkedHashSet<String>()
    val catCounts = LinkedHashMap<String, Int>()
    for (i in 0 until source.length()) {
      val ch = source.optJSONObject(i) ?: continue
      val cat = ch.optString("category", "").trim()
      if (cat.isNotEmpty()) {
        catNames.add(cat)
        catCounts[cat] = (catCounts[cat] ?: 0) + 1
      }
      if (sub.isNotEmpty() && !cat.equals(sub, true)) continue
      if (query.isEmpty() || ch.optString("_search").contains(query)) filtered.put(ch)
    }
    val categories = JSONArray()
    for (cat in catNames.sortedByDescending { catCounts[it] ?: 0 }) {
      categories.put(JSONObject().put("id", cat).put("name", cat).put("count", catCounts[cat] ?: 0))
    }
    val page = JSONArray()
    val end = Math.min(filtered.length(), offset + limit)
    for (i in offset until end) page.put(filtered.optJSONObject(i))
    return JSONObject().put("channels", page).put("total", filtered.length())
      .put("hasMore", end < filtered.length()).put("categories", categories)
      .put("countries", JSONArray()).put("source", "addon")
  }
}
