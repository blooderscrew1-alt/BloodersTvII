package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.GZIPInputStream
import java.io.ByteArrayInputStream

/** Consulta genérica a APIs/JSON del usuario (con token Bearer opcional). */
object CustomApiConnector {
  /**
   * Lista de títulos/canales dentro de la respuesta JSON. Mismas claves que
   * `extractApiArray` del proyecto original: items, data, results, movies,
   * series, channels, catalog, videos, list (o un objeto con `items`).
   */
  fun extractList(data: Any?): JSONArray? {
    if (data is JSONArray) return data
    if (data is JSONObject) {
      for (k in listOf("items", "data", "results", "movies", "series", "channels", "catalog", "videos", "list")) {
        when (val v = data.opt(k)) {
          is JSONArray -> if (v.length() > 0) return v
          is JSONObject -> {
            val inner = v.optJSONArray("items")
            if (inner != null && inner.length() > 0) return inner
          }
        }
      }
    }
    return null
  }

  private val cache = HashMap<String, Pair<Long, Any>>()
  private const val TTL = 10 * 60 * 1000L

  fun fetch(p: JSONObject): JSONObject {
    val url = p.optString("url", "").trim()
    if (!url.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) throw IllegalArgumentException("URL de API/JSON no válida")
    val token = p.optString("token", p.optString("apiKey", "")).trim()
    val key = "$url|$token"
    val hit = cache[key]
    if (!p.optBoolean("refresh", false) && hit != null && System.currentTimeMillis() - hit.first < TTL) {
      return JSONObject().put("data", hit.second).put("cached", true)
    }
    val headers = HashMap<String, String>()
    if (token.isNotEmpty()) {
      headers["Authorization"] = if (token.startsWith("Bearer ", true)) token else "Bearer $token"
      headers["X-API-Key"] = token.replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
    }
    val raw = Http.text(url, headers, 60000)
    val data: Any = when {
      raw.trimStart().startsWith("{") -> JSONObject(raw)
      raw.trimStart().startsWith("[") -> JSONArray(raw)
      else -> raw
    }
    cache[key] = System.currentTimeMillis() to data
    return JSONObject().put("data", data).put("cached", false)
  }
}
