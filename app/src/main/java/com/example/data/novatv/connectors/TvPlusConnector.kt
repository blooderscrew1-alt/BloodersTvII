package com.example.data.novatv.connectors

import org.json.JSONObject

/** Resolución de señales TvPlus (puentes del sitio público). */
object TvPlusConnector {
  private const val BASE = "https://www.tvplusgratis.org"
  private val cache = HashMap<String, Pair<Long, JSONObject>>()
  private var bestBridge = "live"

  private fun findPlaylist(text: String): String =
    Regex("https?://[^\\s'\"<>`\\\\]*/playlist/[0-9]+/index\\.m3u8\\?token=[a-zA-Z0-9_-]+")
      .find(text)?.value ?: ""

  private fun findStream(text: String): String =
    Regex("https?://[^\\s'\"<>`\\\\]*/stream\\.php\\?[^\\s'\"<>`\\\\]+").find(text)?.value ?: ""

  private fun decode(s: String) = s.replace("\\x2F", "/").replace("\\/", "/")
    .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")

  private fun bridge(name: String, code: String, referer: String): JSONObject {
    val url = "$BASE/$name/core.php?canal=$code"
    val body = decode(Http.text(url, mapOf("User-Agent" to Http.UA, "Referer" to referer, "Accept" to "text/html,*/*"), 6000))
    val direct = findPlaylist(body)
    if (direct.isNotEmpty()) return JSONObject().put("url", direct).put("referer", url)
    val stream = findStream(body)
    if (stream.isEmpty()) throw IllegalStateException("sin stream.php en $name")
    val body2 = decode(Http.text(stream, mapOf("User-Agent" to Http.UA, "Referer" to referer), 6000))
    val pl = findPlaylist(body2)
    if (pl.isEmpty()) throw IllegalStateException("sin playlist en $name")
    return JSONObject().put("url", pl).put("referer", stream)
  }

  fun resolve(p: JSONObject): JSONObject {
    val code = p.optString("code", "").replace(Regex("^tvplus:", RegexOption.IGNORE_CASE), "").lowercase()
    if (code.isEmpty()) throw IllegalArgumentException("Código TvPlus requerido")
    val hit = cache[code]
    if (!p.optBoolean("force", false) && hit != null && System.currentTimeMillis() - hit.first < 25 * 60 * 1000L)
      return hit.second
    val page = "$BASE/$code-en-vivo.php"
    val bridges = listOf(bestBridge) + listOf("live", "live2", "live3", "live4").filter { it != bestBridge }
    var last: Throwable? = null
    for (b in bridges) {
      try {
        val r = bridge(b, code, page)
        bestBridge = b
        val token = Regex("token=([^&]+)").find(r.optString("url"))?.groupValues?.get(1)?.split("-")
          ?.mapNotNull { it.toLongOrNull() }?.find { it > 1_000_000_000L } ?: 0L
        val expires = if (token > 0) token * 1000 - 60000 else System.currentTimeMillis() + 25 * 60 * 1000L
        val result = JSONObject()
          .put("url", r.optString("url"))
          .put("headers", JSONObject().put("User-Agent", Http.UA).put("Referer", r.optString("referer")))
          .put("isHls", true)
          .put("mime", "application/x-mpegURL")
          .put("title", code)
          .put("source", "tvplus")
        cache[code] = expires to result
        return result
      } catch (e: Throwable) { last = e }
    }
    throw IllegalStateException("Señal TvPlus no disponible: ${last?.message ?: code}")
  }
}
