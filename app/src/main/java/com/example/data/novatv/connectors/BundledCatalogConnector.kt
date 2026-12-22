package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject

/**
 * Catálogos empaquetados heredados del proyecto de referencia. Son datos
 * estáticos (metadatos + URLs públicas de streams) incluidos en el APK, de modo
 * que la app tenga fuentes de video aunque las APIs externas no respondan.
 *
 * Fuentes:
 *  - data/catalog.js      → 28 películas abiertas con streamUrl reproducibles.
 *  - data/portal.js       → ~610 títulos del portal (metadatos + carátulas).
 *  - data/catalog-backup/ → ~30 listas IPTV con miles de canales y streamUrl.
 *  - tigre-argentina.m3u  → canales argentinos.
 */
object BundledCatalogConnector {
  private const val CATALOG = "www/data/catalog.json"
  private const val PORTAL = "www/data/portal.json"
  private const val BACKUP = "www/data/catalog-backup"
  private const val TIGRE_M3U = "www/data/catalog-backup/tigre-argentina.m3u"

  private var catalog: JSONArray? = null
  private var portal: JSONArray? = null
  private var iptv: JSONArray? = null

  private fun str(v: Any?): String = when (v) {
    null -> ""
    JSONObject.NULL -> ""
    else -> v.toString().trim()
  }

  private fun load(): Pair<JSONArray, JSONArray> {
    if (catalog != null && portal != null) return Pair(catalog!!, portal!!)
    val c = JSONObject(Assets.text(CATALOG)).optJSONArray("items") ?: JSONArray()
    val p = JSONObject(Assets.text(PORTAL)).optJSONArray("items") ?: JSONArray()
    catalog = normalize(c, "open")
    portal = normalize(p, "portal")
    return Pair(catalog!!, portal!!)
  }

  private fun normalize(src: JSONArray, source: String): JSONArray {
    val out = JSONArray()
    val seen = HashSet<String>()
    for (i in 0 until src.length()) {
      val it = src.optJSONObject(i) ?: continue
      val id = str(it.opt("id")).ifEmpty { continue.toString() }
      val title = str(it.opt("title")).ifEmpty { str(it.opt("name")) }
      if (title.isEmpty() || !seen.add(title.lowercase())) continue
      val cats = str(it.opt("category"))
      val kindRaw = str(it.opt("kind"))
      val type = str(it.opt("type"))
      val kind = when {
        kindRaw.contains("serie") || type == "series" || cats.contains("serie") -> "series"
        kindRaw.contains("anime") || cats.contains("anime") -> "anime"
        kindRaw.contains("infantil") || cats.contains("infantil") || cats.contains("kids") -> "kids"
        else -> "movie"
      }
      val direct = str(it.opt("streamUrl"))
      out.put(JSONObject()
        .put("id", "${source}_$id")
        .put("contentId", id)
        .put("name", title)
        .put("title", title)
        .put("kind", kind)
        .put("category", cats)
        .put("categories", JSONArray(cats.split(',').map { it.trim() }.filter { it.isNotEmpty() }))
        .put("row", str(it.opt("row")))
        .put("year", str(it.opt("year")))
        .put("score", str(it.opt("score")))
        .put("duration", str(it.opt("duration")))
        .put("genres", JSONArray(str(it.opt("genres")).split(',').map { it.trim() }.filter { it.isNotEmpty() }))
        .put("overview", str(it.opt("synopsis")))
        .put("synopsis", str(it.opt("synopsis")))
        .put("poster", str(it.opt("poster")))
        .put("backdrop", str(it.opt("backdrop")).ifEmpty { str(it.opt("landscape")) })
        .put("landscape", str(it.opt("landscape")))
        .put("directSource", direct)
        .put("source", source)
        .put("sourceId", source)
        .put("playable", direct.isNotEmpty()))
    }
    return out
  }

  private fun allItems(): JSONArray {
    val (c, p) = load()
    val out = JSONArray()
    for (i in 0 until c.length()) out.put(c.optJSONObject(i))
    for (i in 0 until p.length()) out.put(p.optJSONObject(i))
    return out
  }

  /** Filas para Inicio / Películas / Series / Anime / Infantil. */
  fun rows(root: String, page: Int): JSONObject {
    val all = allItems()
    val target = when (root.lowercase()) {
      "series", "serie" -> "series"
      "anime" -> "anime"
      "kids", "infantil" -> "kids"
      else -> "movie"
    }
    val groups = LinkedHashMap<String, JSONArray>()
    for (i in 0 until all.length()) {
      val it = all.optJSONObject(i) ?: continue
      if (target == "movie" && it.optString("kind") != "movie") continue
      if (target != "movie" && it.optString("kind") != target) continue
      val rowName = it.optString("row", "").ifEmpty {
        when (target) {
          "series" -> "Series destacadas"
          "anime" -> "Anime"
          "kids" -> "Infantil"
          else -> "Películas"
        }
      }
      groups.getOrPut(rowName) { JSONArray() }.put(it)
    }
    val rows = JSONArray()
    for ((name, items) in groups) {
      if (items.length() == 0) continue
      rows.put(JSONObject().put("title", name).put("items", items))
    }
    if (rows.length() == 0) throw IllegalStateException("No hay títulos empaquetados para $root")
    return JSONObject().put("ok", true).put("rows", rows).put("root", root).put("page", page)
  }

  fun search(query: String): JSONArray {
    val q = query.trim().lowercase()
    val out = JSONArray()
    if (q.length < 2) return out
    val all = allItems()
    for (i in 0 until all.length()) {
      val it = all.optJSONObject(i) ?: continue
      val hay = "${it.optString("name")} ${it.optString("category")} ${it.optString("overview")}".lowercase()
      if (hay.contains(q)) out.put(it)
      if (out.length() >= 200) break
    }
    return out
  }

  fun detail(contentId: String): JSONObject? {
    val all = allItems()
    for (i in 0 until all.length()) {
      val it = all.optJSONObject(i) ?: continue
      if (it.optString("id") == contentId || it.optString("contentId") == contentId) return it
    }
    return null
  }

  /** Reproduce un título empaquetado: URL directa o resolución por Archive.org. */
  fun play(p: JSONObject): JSONObject {
    val direct = p.optString("directSource", "").trim()
    if (direct.startsWith("http")) return playUrl(direct, p.optString("name", ""))
    val title = p.optString("name", p.optString("title", "")).trim()
    if (title.isNotEmpty()) {
      try {
        val found = ArchiveConnector.search(JSONObject().put("query", title))
          .optJSONArray("items") ?: JSONArray()
        if (found.length() > 0) {
          val stream = ArchiveConnector.play(found.optJSONObject(0) ?: JSONObject())
          return stream.put("title", title).put("source", "archive")
        }
      } catch (_: Throwable) {}
    }
    throw IllegalStateException("Este título del catálogo no tiene un stream directo disponible")
  }

  private fun playUrl(url: String, title: String): JSONObject {
    val isHls = Regex("\\.m3u8(?:[?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)
    return JSONObject()
      .put("url", url)
      .put("headers", JSONObject().put("User-Agent", Http.UA))
      .put("isHls", isHls)
      .put("mime", if (isHls) "application/x-mpegURL" else "video/mp4")
      .put("title", title)
      .put("source", "bundled")
  }

  /** Canales IPTV empaquetados (catálogos de respaldo + Tigre). */
  fun iptv(p: JSONObject): JSONObject {
    if (iptv == null) {
      val out = JSONArray()
      val seen = HashSet<String>()
      for (file in Assets.list(BACKUP)) {
        if (!file.endsWith(".json")) continue
        try {
          val data = JSONObject(Assets.text("$BACKUP/$file"))
          val channels = data.optJSONArray("channels") ?: JSONArray()
          for (i in 0 until channels.length()) {
            val ch = channels.optJSONObject(i) ?: continue
            val url = str(ch.opt("streamUrl"))
            if (url.isEmpty() || !seen.add(url)) continue
            val name = str(ch.opt("name")).ifEmpty { "Canal ${seen.size}" }
            out.put(JSONObject()
              .put("id", str(ch.opt("channelCode")).ifEmpty { "fb_${out.length()}" })
              .put("name", name)
              .put("logo", str(ch.opt("logo")))
              .put("group", str(ch.opt("category")).ifEmpty { "General" })
              .put("groups", JSONArray(listOf(str(ch.opt("category")).ifEmpty { "General" })))
              .put("country", "")
              .put("url", url)
              .put("source", file.removeSuffix(".json"))
              .put("_search", "$name ${str(ch.opt("category"))}".lowercase()))
          }
        } catch (_: Throwable) {}
      }
      parseTigre(out, seen)
      iptv = out
    }
    val all = iptv!!
    val query = p.optString("query", p.optString("q", "")).trim().lowercase()
    val group = p.optString("category", "").trim().lowercase().ifEmpty { "all" }
    val offset = Math.max(0, p.optInt("offset", 0))
    val limit = Math.max(10, Math.min(150, p.optInt("limit", 60)))
    val filtered = JSONArray()
    for (i in 0 until all.length()) {
      val ch = all.optJSONObject(i) ?: continue
      if (query.isNotEmpty() && !ch.optString("_search").contains(query)) continue
      if (group != "all" && ch.optString("group").lowercase() != group) continue
      filtered.put(ch)
    }
    val page = JSONArray()
    val end = Math.min(filtered.length(), offset + limit)
    for (i in offset until end) page.put(filtered.optJSONObject(i))
    val cats = LinkedHashMap<String, Int>()
    for (i in 0 until all.length()) {
      val g = all.optJSONObject(i)?.optString("group", "General") ?: continue
      cats[g] = (cats[g] ?: 0) + 1
    }
    val categories = JSONArray()
    cats.entries.sortedByDescending { it.value }.take(40).forEach {
      categories.put(JSONObject().put("name", it.key).put("count", it.value))
    }
    return JSONObject()
      .put("ok", true)
      .put("channels", page)
      .put("total", filtered.length())
      .put("totalAll", all.length())
      .put("hasMore", end < filtered.length())
      .put("categories", categories)
      .put("countries", JSONArray())
      .put("source", "bundled")
  }

  private fun parseTigre(out: JSONArray, seen: HashSet<String>) {
    try {
      var cur: JSONObject? = null
      for (raw in Assets.text(TIGRE_M3U).lineSequence()) {
        val line = raw.trim()
        if (line.startsWith("#EXTINF:")) {
          val comma = line.lastIndexOf(',')
          val name = (if (comma >= 0) line.substring(comma + 1) else "Canal Tigre").trim()
          val m = Regex("group-title=\"([^\"]*)\"").find(line)
          cur = JSONObject()
            .put("id", "tigre_${out.length()}")
            .put("name", name)
            .put("logo", Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: "")
            .put("group", m?.groupValues?.get(1) ?: "Argentina")
            .put("country", "AR")
            .put("source", "tigre")
        } else if (!line.startsWith('#') && cur != null && line.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) {
          if (seen.add(line)) {
            cur.put("url", line)
            cur.put("_search", "${cur.optString("name")} ${cur.optString("group")} argentina".lowercase())
            out.put(cur)
          }
          cur = null
        }
      }
    } catch (_: Throwable) {}
  }
}
