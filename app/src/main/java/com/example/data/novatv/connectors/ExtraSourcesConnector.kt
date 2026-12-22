package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject

/**
 * Fuentes adicionales del proyecto de referencia: Tigre Argentina y el
 * mecanismo de fallback en vivo (TvPlus + Tigre + IPTV-Org AR), además de un
 * adaptador experimental para el portal Magis.
 *
 * Todo se resuelve desde el dispositivo; NovaTV no opera ningún servidor.
 */
object ExtraSourcesConnector {
  private const val TIGRE_LIST = "https://raw.githubusercontent.com/compunilla/Tigre/refs/heads/main/lista.txt"
  private const val AR_FALLBACK = "https://iptv-org.github.io/iptv/countries/ar.m3u"
  private const val TTL = 10 * 60 * 1000L

  private var cachedAt = 0L
  private var cachedChannels = JSONArray()

  private fun attr(line: String, name: String): String {
    val needle = "$name=\""
    val i = line.indexOf(needle)
    if (i < 0) return ""
    val start = i + needle.length
    val end = line.indexOf('"', start)
    return if (end > start) line.substring(start, end).trim() else ""
  }

  private fun parseM3u(text: String, source: String, out: JSONArray, seen: HashSet<String>) {
    var cur: JSONObject? = null
    for (raw in text.lineSequence()) {
      val line = raw.trim()
      if (line.isEmpty()) continue
      if (line.startsWith("#EXTINF:")) {
        val comma = line.lastIndexOf(',')
        val name = (if (comma >= 0) line.substring(comma + 1) else attr(line, "tvg-name"))
          .replace(Regex("\\s*[ⓈⓉⓎⓋⒼ]\\s*$"), "").trim().ifEmpty { "Canal $source" }
        cur = JSONObject()
          .put("id", "$source-${out.length()}-$name")
          .put("name", name)
          .put("country", "AR")
          .put("group", attr(line, "group-title").ifEmpty { "Argentina" })
          .put("logo", attr(line, "tvg-logo"))
          .put("userAgent", attr(line, "http-user-agent"))
          .put("referrer", attr(line, "http-referrer"))
          .put("source", source)
          .put("_search", "$name argentina $source".lowercase())
      } else if (line.startsWith("#EXTVLCOPT:") && cur != null) {
        val opt = line.substringAfter(":").trim()
        if (opt.startsWith("http-user-agent=")) cur.put("userAgent", opt.removePrefix("http-user-agent=").trim())
        else if (opt.startsWith("http-referrer=")) cur.put("referrer", opt.removePrefix("http-referrer=").trim())
      } else if (!line.startsWith('#') && cur != null && line.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) {
        if (!seen.contains(line)) {
          seen.add(line)
          cur.put("url", line)
          out.put(cur)
        }
        cur = null
      }
    }
  }

  private fun channels(force: Boolean): JSONArray {
    if (!force && System.currentTimeMillis() - cachedAt < TTL && cachedChannels.length() > 0) return cachedChannels
    val out = JSONArray()
    val seen = HashSet<String>()
    try { parseM3u(Http.text(TIGRE_LIST, timeoutMs = 60000), "tigre", out, seen) } catch (_: Throwable) {}
    if (out.length() == 0) {
      try { parseM3u(Http.text(AR_FALLBACK, timeoutMs = 60000), "iptv-ar", out, seen) } catch (_: Throwable) {}
    }
    if (out.length() == 0) throw IllegalStateException("No se pudo cargar la lista argentina (Tigre / IPTV-Org)")
    cachedChannels = out
    cachedAt = System.currentTimeMillis()
    return out
  }

  fun tigre(p: JSONObject): JSONObject {
    val all = channels(p.optBoolean("refresh", false))
    val query = p.optString("query", "").trim().lowercase()
    val offset = Math.max(0, p.optInt("offset", 0))
    val limit = Math.max(10, Math.min(150, p.optInt("limit", 80)))
    val filtered = JSONArray()
    for (i in 0 until all.length()) {
      val ch = all.optJSONObject(i) ?: continue
      if (query.isEmpty() || ch.optString("_search").contains(query)) filtered.put(ch)
    }
    val page = JSONArray()
    val end = Math.min(filtered.length(), offset + limit)
    for (i in offset until end) page.put(filtered.optJSONObject(i))
    return JSONObject()
      .put("channels", page)
      .put("total", filtered.length())
      .put("hasMore", end < filtered.length())
      .put("source", "tigre")
  }

  /** Fallback en vivo: prueba TvPlus y devuelve el stream IPTV/Tigre si falla. */
  fun liveFallback(p: JSONObject): JSONObject {
    val code = p.optString("code", "").trim()
    if (code.isNotEmpty()) {
      try { return TvPlusConnector.resolve(JSONObject().put("code", code)).put("ok", true) } catch (_: Throwable) {}
    }
    val url = p.optString("url", "").trim()
    if (url.isEmpty()) throw IllegalStateException("El canal no tiene URL y TvPlus no respondió")
    return IptvConnector.play(p)
  }

  /** Lista CHANNELS de service/tvplus.js: canales de deportes en vivo de TvPlus. */
  private val TVPLUS_CHANNELS = listOf(
    "DSports / DirecTV Sports" to "directvsports", "DSports 2" to "directvsports2",
    "DSports +" to "directvsportsplus", "ESPN" to "espn", "ESPN 2" to "espn2",
    "ESPN 3" to "espn3", "ESPN 4" to "espn4", "ESPN 5" to "espn5", "ESPN 6" to "espn6",
    "ESPN 7" to "espn7", "ESPN Premium" to "espnpremiumlat", "ESPN México" to "espnmexico",
    "ESPN 2 México" to "espn2mexico", "ESPN 3 México" to "espn3mexico", "ESPN 4 México" to "espn4mexico",
    "ESPN 5 México" to "espn5mexico", "TyC Sports" to "tycsports", "TUDN" to "tudn",
    "Sky Sports La Liga" to "skysportslaliga", "Movistar Liga de Campeones" to "movistarligadecampeones",
    "Fox Sports" to "foxsports", "Liga 1" to "liga1", "Liga 1 Max" to "liga1max",
    "Azteca Deportes" to "aztecadeportes", "Bein Sports Xtra" to "beinsportsxtra"
  )

  /** Canales de TvPlus como fila de TV en vivo (se reproducen con `tvplus:<code>`). */
  fun tvplusChannels(p: JSONObject): JSONObject {
    val query = p.optString("query", p.optString("q", "")).trim().lowercase()
    val offset = Math.max(0, p.optInt("offset", 0))
    val limit = Math.max(10, Math.min(150, p.optInt("limit", 60)))
    val filtered = TVPLUS_CHANNELS.filter { (name, code) ->
      query.isEmpty() || name.lowercase().contains(query) || code.contains(query)
    }
    val page = JSONArray()
    val end = Math.min(filtered.size, offset + limit)
    for (i in offset until end) {
      val (name, code) = filtered[i]
      page.put(JSONObject()
        .put("id", "tvplus_$code").put("name", name).put("title", name)
        .put("logo", "").put("group", "TvPlus").put("groups", JSONArray().put("TvPlus"))
        .put("country", "").put("url", "tvplus:$code").put("source", "tvplus")
        .put("_search", "$name tvplus deportes".lowercase()))
    }
    return JSONObject()
      .put("channels", page).put("total", filtered.size).put("hasMore", end < filtered.size)
      .put("categories", JSONArray()).put("countries", JSONArray()).put("source", "tvplus")
  }

  /**
   * Magis: adaptador experimental. El portal original usa un protocolo privado
   * con cabeceras firmadas; aquí sólo resolvemos URLs HTTP(S) públicas que el
   * usuario aporta o que el portal expone sin firma.
   */
  fun magis(p: JSONObject): JSONObject {
    val code = p.optString("code", "").trim()
    val url = p.optString("url", "").trim()
    if (url.isEmpty() && code.isEmpty()) throw IllegalArgumentException("Ingresa una URL o código Magis")
    val target = if (url.isNotEmpty()) url else "https://edastu.udigkkrc.com/live/$code"
    if (!target.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE)))
      throw IllegalArgumentException("URL Magis no válida")
    val raw = try { Http.text(target, timeoutMs = 20000) } catch (e: Throwable) {
      throw IllegalStateException("Magis no respondió: ${e.message}")
    }
    val match = Regex("https?://[^\\s'\"<>`\\\\]+\\.m3u8[^\\s'\"<>`\\\\]*").find(raw)
      ?: throw IllegalStateException("El portal Magis no expuso un stream HLS público")
    val stream = match.value.replace("\\/", "/").replace("\\x2F", "/").replace("&amp;", "&")
    return JSONObject()
      .put("url", stream)
      .put("headers", JSONObject().put("User-Agent", Http.UA).put("Referer", target))
      .put("isHls", true)
      .put("mime", "application/x-mpegURL")
      .put("title", p.optString("name", code))
      .put("source", "magis")
  }
}
