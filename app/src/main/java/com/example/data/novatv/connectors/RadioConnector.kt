package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject

/** Radio Browser: directorio público de emisoras, sin claves de API. */
object RadioConnector {
  private val MIRRORS = listOf("de1.api.radio-browser.info", "de2.api.radio-browser.info", "all.api.radio-browser.info")
  private const val CACHE_MS = 30 * 60 * 1000L
  private val cache = HashMap<String, Pair<Long, JSONArray>>()

  private fun getJson(path: String): Any {
    var last: Throwable? = null
    for (host in MIRRORS) {
      try {
        val raw = Http.text("https://$host$path", mapOf("User-Agent" to "NovaTV/1.0 (Android TV)", "Accept" to "application/json"), 12000).trim()
        if (raw.startsWith("[")) return JSONArray(raw)
        return JSONObject(raw)
      } catch (e: Throwable) { last = e }
    }
    throw last ?: IllegalStateException("Radio Browser no respondió")
  }

  fun stations(p: JSONObject): JSONObject {
    var country = p.optString("country", "AR").uppercase().replace(Regex("[^A-Z]"), "").take(2)
    if (country.isEmpty()) country = "AR"
    val language = p.optString("language", "").lowercase().replace(Regex("[^a-z ]"), "").take(30)
    val limit = Math.max(20, Math.min(500, p.optInt("limit", 300)))
    val key = "$country|$language|$limit"
    val hit = cache[key]
    val list = if (hit != null && System.currentTimeMillis() - hit.first < CACHE_MS) hit.second
    else {
      val path = "/json/stations/search?countrycode=$country&hidebroken=true&order=clickcount&reverse=true&limit=$limit" +
        if (language.isNotEmpty()) "&language=${java.net.URLEncoder.encode(language, "UTF-8")}" else ""
      val raw = getJson(path)
      val arr = if (raw is JSONArray) raw else (raw as JSONObject).optJSONArray("stations") ?: JSONArray()
      val out = JSONArray()
      val seen = HashSet<String>()
      for (i in 0 until arr.length()) {
        val s = arr.optJSONObject(i) ?: continue
        if (s.optInt("lastcheckok", 0) != 1) continue
        val url = s.optString("url_resolved", s.optString("url", "")).trim()
        val name = s.optString("name", "").replace(Regex("\\s+"), " ").trim()
        if (url.isEmpty() || name.isEmpty() || !url.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) continue
        val k = name.lowercase() + "|" + url
        if (!seen.add(k)) continue
        out.put(JSONObject()
          .put("id", s.optString("stationuuid", ""))
          .put("name", name)
          .put("stream", url)
          .put("url", url)
          .put("hls", s.optInt("hls", 0) == 1 || url.contains(".m3u8"))
          .put("logo", s.optString("favicon", ""))
          .put("tags", s.optString("tags", ""))
          .put("city", s.optString("state", ""))
          .put("language", s.optString("language", ""))
          .put("codec", s.optString("codec", ""))
          .put("bitrate", s.optInt("bitrate", 0))
          .put("clicks", s.optInt("clickcount", 0)))
      }
      cache[key] = System.currentTimeMillis() to out
      out
    }
    return JSONObject().put("stations", list).put("country", country).put("total", list.length())
  }

  fun click(p: JSONObject): JSONObject {
    val id = p.optString("id", "").replace(Regex("[^a-f0-9-]"), "")
    if (id.isEmpty()) return JSONObject().put("ok", false)
    return try { getJson("/json/url/$id"); JSONObject().put("ok", true) } catch (_: Throwable) { JSONObject().put("ok", false) }
  }

  fun play(p: JSONObject): JSONObject {
    val url = p.optString("url", p.optString("stream", "")).trim()
    if (url.isEmpty()) throw IllegalArgumentException("La emisora no tiene URL")
    return JSONObject()
      .put("url", url)
      .put("headers", JSONObject().put("User-Agent", "NovaTV/1.0 (Android TV)"))
      .put("isHls", url.contains(".m3u8"))
      .put("mime", if (url.contains(".m3u8")) "application/x-mpegURL" else "audio/mpeg")
      .put("isLive", true)
      .put("title", p.optString("name", ""))
      .put("logo", p.optString("logo", ""))
      .put("source", "radio")
  }
}
