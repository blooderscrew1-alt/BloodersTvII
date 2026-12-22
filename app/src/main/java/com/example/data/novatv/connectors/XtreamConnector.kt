package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Cliente Xtream Codes API (player_api.php): login, catálogos VOD/series/live
 * y construcción de URLs de reproducción. Credenciales siempre aportadas por
 * el usuario y guardadas sólo en SharedPreferences del dispositivo.
 */
object XtreamConnector {
  private const val CACHE_MS = 10 * 60 * 1000L
  private val cache = HashMap<String, Pair<Long, JSONObject>>()

  private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

  private fun apiUrl(server: String, user: String, pass: String, action: String? = null, extra: String = ""): String {
    val base = Http.normalizeServer(server)
    val q = StringBuilder("username=${enc(user)}&password=${enc(pass)}")
    if (action != null) q.append("&action=${enc(action)}")
    if (extra.isNotEmpty()) q.append("&$extra")
    return "$base/player_api.php?$q"
  }

  fun login(p: JSONObject): JSONObject {
    val server = Http.normalizeServer(p.optString("server", ""))
    val user = p.optString("username", "").trim()
    val pass = p.optString("password", "").trim()
    if (server.isEmpty() || user.isEmpty() || pass.isEmpty())
      throw IllegalArgumentException("Completa servidor, usuario y contraseña de Xtream")
    var data = Http.json(apiUrl(server, user, pass))
    val info = data.optJSONObject("user_info")
    if (info == null || info.optInt("auth", 0) == 0) {
      // Algunos paneles sólo responden con acción explícita.
      data = Http.json(apiUrl(server, user, pass, "get_live_categories"))
      if (!data.isArrayLike()) throw IllegalStateException("El servidor Xtream no devolvió un catálogo válido")
      return JSONObject().put("server", server).put("status", "Active").put("expDate", 0)
    }
    return JSONObject()
      .put("server", server)
      .put("status", info.optString("status", "Active"))
      .put("expDate", info.optLong("exp_date", 0))
      .put("activeCons", info.optInt("active_cons", 0))
      .put("maxConnections", info.optInt("max_connections", 1))
      .put("message", info.optString("message", ""))
  }

  private fun JSONObject.isArrayLike(): Boolean = this is JSONArray || optString("error").isEmpty()

  fun catalog(p: JSONObject): JSONObject {
    val server = Http.normalizeServer(p.optString("server", ""))
    val user = p.optString("username", "")
    val pass = p.optString("password", "")
    val kind = when (p.optString("kind", "vod").lowercase()) {
      "series", "serie", "tv" -> "series"
      "live", "tv", "canales" -> "live"
      else -> "vod"
    }
    val force = p.optBoolean("refresh", false)
    val key = "$server|$user|$kind"
    val hit = cache[key]
    var entry: JSONObject
    if (!force && hit != null && System.currentTimeMillis() - hit.first < CACHE_MS) {
      entry = hit.second
    } else {
      val catAction = if (kind == "vod") "get_vod_categories" else if (kind == "series") "get_series_categories" else "get_live_categories"
      val listAction = if (kind == "vod") "get_vod_streams" else if (kind == "series") "get_series" else "get_live_streams"
      val cats = try { Http.jsonArray(apiUrl(server, user, pass, catAction)) } catch (_: Throwable) { JSONArray() }
      val items = Http.jsonArray(apiUrl(server, user, pass, listAction))
      val categories = JSONArray()
      val names = HashMap<String, String>()
      for (i in 0 until cats.length()) {
        val c = cats.optJSONObject(i) ?: continue
        val id = c.optString("category_id", "")
        val name = c.optString("category_name", "Sin categoría")
        names[id] = name
        categories.put(JSONObject().put("id", id).put("name", name))
      }
      val norm = JSONArray()
      for (i in 0 until items.length()) {
        val it = items.optJSONObject(i) ?: continue
        val id = it.optString(if (kind == "vod") "stream_id" else if (kind == "series") "series_id" else "stream_id", "")
        if (id.isEmpty()) continue
        val cid = it.optString("category_id", "")
        val name = it.optString("name", "Sin título")
        norm.put(JSONObject()
          .put("id", id)
          .put("name", name)
          .put("title", name)
          .put("categoryId", cid)
          .put("categoryName", names[cid] ?: "")
          .put("logo", it.optString("stream_icon", it.optString("cover", "")))
          .put("poster", it.optString("stream_icon", it.optString("cover", "")))
          .put("ext", it.optString("container_extension", if (kind == "live") "m3u8" else "mp4").trimStart('.'))
          .put("directSource", it.optString("direct_source", it.optString("url", "")))
          .put("rating", it.optString("rating", ""))
          .put("year", it.optString("year", ""))
          .put("kind", if (kind == "series") "series" else if (kind == "live") "tv" else "movie")
          .put("source", "xtream")
          .put("sourceId", p.optString("id", "")))
      }
      entry = JSONObject().put("categories", categories).put("items", norm).put("total", norm.length())
      cache[key] = System.currentTimeMillis() to entry
    }

    val query = p.optString("query", "").trim().lowercase()
    val categoryId = p.optString("categoryId", "").trim()
    val offset = Math.max(0, p.optInt("offset", 0))
    val limit = Math.max(1, Math.min(500, p.optInt("limit", 200)))
    val all = entry.optJSONArray("items") ?: JSONArray()
    val filtered = JSONArray()
    for (i in 0 until all.length()) {
      val it = all.optJSONObject(i) ?: continue
      if (categoryId.isNotEmpty() && it.optString("categoryId", "") != categoryId) continue
      if (query.isNotEmpty() && !it.optString("name", "").lowercase().contains(query) &&
        !it.optString("categoryName", "").lowercase().contains(query)) continue
      filtered.put(it)
    }
    val page = JSONArray()
    val end = Math.min(filtered.length(), offset + limit)
    for (i in offset until end) page.put(filtered.optJSONObject(i))
    return JSONObject()
      .put("items", page)
      .put("categories", entry.optJSONArray("categories") ?: JSONArray())
      .put("total", filtered.length())
      .put("offset", offset)
      .put("limit", limit)
      .put("hasMore", end < filtered.length())
  }

  fun seriesInfo(p: JSONObject): JSONObject {
    val server = Http.normalizeServer(p.optString("server", ""))
    val data = Http.json(apiUrl(server, p.optString("username", ""), p.optString("password", ""),
      "get_series_info", "series_id=${enc(p.optString("seriesId", ""))}"))
    val seasons = JSONArray()
    val src = data.optJSONObject("seasons") ?: JSONObject()
    val eps = data.optJSONObject("episodes") ?: JSONObject()
    for (key in src.keys()) {
      val arr = eps.optJSONArray(key) ?: JSONArray()
      val seasonsEpisodes = JSONArray()
      for (i in 0 until arr.length()) {
        val e = arr.optJSONObject(i) ?: continue
        seasonsEpisodes.put(JSONObject()
          .put("id", e.optString("id", ""))
          .put("title", e.optString("title", "Episodio ${e.optInt("episode_num", i + 1)}"))
          .put("episode", e.optInt("episode_num", i + 1))
          .put("season", key.toIntOrNull() ?: 1)
          .put("poster", e.optString("movie_image", ""))
          .put("logo", e.optString("movie_image", ""))
          .put("ext", e.optString("container_extension", "mp4"))
          .put("duration", e.optString("duration", ""))
          .put("kind", "episode")
          .put("source", "xtream")
          .put("sourceId", p.optString("id", "")))
      }
      seasons.put(JSONObject().put("season", key.toIntOrNull() ?: 1).put("episodes", seasonsEpisodes))
    }
    val info = data.optJSONObject("info") ?: JSONObject()
    return JSONObject()
      .put("title", info.optString("name", info.optString("title", "")))
      .put("overview", info.optString("plot", ""))
      .put("poster", info.optString("cover", ""))
      .put("year", info.optString("year", ""))
      .put("seasons", seasons)
  }

  fun play(p: JSONObject): JSONObject {
    val server = Http.normalizeServer(p.optString("server", ""))
    val user = p.optString("username", "")
    val pass = p.optString("password", "")
    val kind = p.optString("kind", "vod").lowercase()
    val id = p.optString("streamId", "")
    val ext = p.optString("ext", if (kind == "live") "m3u8" else "mp4").trimStart('.')
    val direct = p.optString("directSource", "").trim()
    val url = if (direct.startsWith("http://") || direct.startsWith("https://")) {
      direct
    } else if (kind == "live") {
      "$server/live/${enc(user)}/${enc(pass)}/$id.m3u8"
    } else {
      val path = if (kind == "series") "series" else "movie"
      "$server/streaming/$path/${enc(id)}/${enc(ext)}/${enc(user)}/${enc(pass)}"
    }
    return JSONObject()
      .put("url", url)
      .put("headers", JSONObject().put("User-Agent", Http.UA))
      .put("mime", if (url.contains(".m3u8", true)) "application/x-mpegURL" else "video/mp4")
      .put("isHls", url.contains(".m3u8", true))
      .put("title", p.optString("name", p.optString("title", "")))
      .put("source", "xtream")
  }
}
