package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * TV en vivo: combina IPTV-Org y Free-TV (listas públicas) y permite además
 * listas M3U/M3U8 del usuario. Parseo local, caché en memoria y filtros.
 */
object IptvConnector {
  private val SOURCES = arrayOf(
    "iptv-org" to "https://iptv-org.github.io/iptv/index.m3u",
    "free-tv" to "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"
  )
  private const val CACHE_MS = 30 * 60 * 1000L
  private var cacheAt = 0L
  private var all = JSONArray()
  private val customCache = HashMap<String, Pair<Long, JSONArray>>()
  private val NON_STREAM = Regex("^https?://(?:www\\.|m\\.)?(?:youtube\\.com|youtu\\.be|twitch\\.tv|dailymotion\\.com|vimeo\\.com|facebook\\.com)/", RegexOption.IGNORE_CASE)
  private val LATAM = setOf("AR","BO","CL","CO","CR","CU","DO","EC","ES","GT","HN","MX","NI","PA","PE","PR","PY","SV","UY","VE")

  private fun attr(line: String, name: String): String {
    val needle = "$name=\""
    val i = line.indexOf(needle)
    if (i < 0) return ""
    val start = i + needle.length
    val end = line.indexOf('"', start)
    return if (end > start) line.substring(start, end).trim() else ""
  }

  private fun parse(text: String, source: String, out: JSONArray, seen: HashSet<String>): Int {
    var added = 0
    var cur: JSONObject? = null
    for (raw in text.lineSequence()) {
      val line = raw.trim()
      if (line.isEmpty()) continue
      if (line.startsWith("#EXTINF:")) {
        val comma = line.lastIndexOf(',')
        var name = if (comma >= 0) line.substring(comma + 1).trim() else attr(line, "tvg-name")
        name = name.replace(Regex("\\s*[ⓈⓉⓎⓋⒼ]\\s*$"), "").trim()
        val tvgCountry = attr(line, "tvg-country").uppercase()
        val tvgId = attr(line, "tvg-id")
        val country = if (tvgCountry.length == 2) tvgCountry
          else Regex("\\.([a-z]{2})(?:@|$)", RegexOption.IGNORE_CASE).find(tvgId)?.groupValues?.get(1)?.uppercase() ?: ""
        val group = attr(line, "group-title").ifEmpty { "General" }
        val ch = JSONObject()
          .put("id", if (source.startsWith("custom")) "$source-${out.length()}" else "$source-$name")
          .put("name", name.ifEmpty { "Canal IPTV" })
          .put("country", country)
          .put("group", group)
          .put("groups", JSONArray(group.split(';').map { it.trim() }.filter { it.isNotEmpty() }))
          .put("logo", attr(line, "tvg-logo"))
          .put("userAgent", attr(line, "http-user-agent"))
          .put("referrer", attr(line, "http-referrer"))
          .put("source", source)
          .put("url", "")
          .put("_search", "$name $group $country $source".lowercase())
        cur = ch
        continue
      }
      if (line.startsWith("#EXTVLCOPT:") && cur != null) {
        val opt = line.substringAfter(":").trim()
        if (opt.startsWith("http-user-agent=") && cur.optString("userAgent").isEmpty())
          cur.put("userAgent", opt.removePrefix("http-user-agent=").trim())
        else if (opt.startsWith("http-referrer=") && cur.optString("referrer").isEmpty())
          cur.put("referrer", opt.removePrefix("http-referrer=").trim())
        continue
      }
      if (line.startsWith('#')) continue
      val c = cur
      if (c != null && line.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) {
        val nm = c.optString("name", "")
        if (!Regex("\\[(?:geo-blocked|not 24/7)\\]", RegexOption.IGNORE_CASE).containsMatchIn(nm) &&
          !NON_STREAM.containsMatchIn(line) && !seen.contains(line)) {
          seen.add(line)
          c.put("url", line)
          out.put(c)
          added++
        }
        cur = null
      }
    }
    return added
  }

  private fun ensure(force: Boolean) {
    if (!force && System.currentTimeMillis() - cacheAt < CACHE_MS && all.length() > 0) return
    val merged = JSONArray()
    val seen = HashSet<String>()
    val counts = JSONObject()
    for ((id, url) in SOURCES) {
      val count = try { parse(Http.text(url, timeoutMs = 90000), id, merged, seen) } catch (_: Throwable) { 0 }
      counts.put(id, count)
    }
    all = merged
    cacheAt = System.currentTimeMillis()
  }

  fun channels(p: JSONObject): JSONObject {
    val force = p.optBoolean("refresh", false)
    try { ensure(force) } catch (e: Throwable) { throw e }
    val query = p.optString("query", p.optString("q", "")).trim().lowercase()
    val country = p.optString("country", "ALL").uppercase()
    val category = p.optString("category", "ALL").lowercase()
    val source = p.optString("source", "ALL").lowercase()
    val offset = Math.max(0, p.optInt("offset", 0))
    val limit = Math.max(10, Math.min(150, p.optInt("limit", 60)))
    val filtered = JSONArray()
    for (i in 0 until all.length()) {
      val ch = all.optJSONObject(i) ?: continue
      if (source != "all" && ch.optString("source", "") != source) continue
      val cc = ch.optString("country", "")
      if (country == "LATAM") { if (cc !in LATAM) continue }
      else if (country != "ALL" && cc != country) continue
      if (category != "all") {
        val groups = ch.optJSONArray("groups") ?: JSONArray()
        var match = false
        for (g in 0 until groups.length()) if (groups.optString(g).lowercase() == category) { match = true; break }
        if (!match) continue
      }
      if (query.isNotEmpty() && !ch.optString("_search").contains(query)) continue
      filtered.put(ch)
    }
    val page = JSONArray()
    val end = Math.min(filtered.length(), offset + limit)
    for (i in offset until end) page.put(filtered.optJSONObject(i))
    val categories = JSONObject()
    val countries = JSONObject()
    for (i in 0 until all.length()) {
      val ch = all.optJSONObject(i) ?: continue
      val g = ch.optString("group")
      categories.put(g, categories.optInt(g, 0) + 1)
      val c = ch.optString("country")
      if (c.isNotEmpty()) countries.put(c, countries.optInt(c, 0) + 1)
    }
    fun top(obj: JSONObject): JSONArray {
      val keys = obj.keys().asSequence().toList().sortedByDescending { obj.optInt(it) }.take(35)
      val arr = JSONArray()
      keys.forEach { arr.put(JSONObject().put("name", it).put("count", obj.optInt(it))) }
      return arr
    }
    return JSONObject()
      .put("channels", page)
      .put("total", filtered.length())
      .put("totalAll", all.length())
      .put("offset", offset)
      .put("hasMore", end < filtered.length())
      .put("categories", top(categories))
      .put("countries", top(countries))
      .put("updatedAt", cacheAt)
  }

  fun fetchM3u(p: JSONObject): JSONObject {
    val url = p.optString("url", "").trim()
    if (!url.matches(Regex("^https?://.*", RegexOption.IGNORE_CASE))) throw IllegalArgumentException("URL M3U no válida")
    val hit = customCache[url]
    val arr = if (hit != null && System.currentTimeMillis() - hit.first < CACHE_MS) hit.second
    else {
      val out = JSONArray()
      val count = parse(Http.text(url, timeoutMs = 90000), "custom", out, HashSet())
      customCache[url] = System.currentTimeMillis() to out
      if (count == 0 && out.length() == 0) throw IllegalStateException("La lista M3U no contiene canales reproducibles")
      out
    }
    return JSONObject().put("channels", arr).put("total", arr.length())
  }

  fun custom(p: JSONObject): JSONObject {
    val url = p.optString("url", "").trim()
    val parsed = fetchM3u(JSONObject().put("url", url))
    val arr = parsed.optJSONArray("channels") ?: JSONArray()
    val query = p.optString("query", "").trim().lowercase()
    val sub = p.optString("subcategory", "").trim().lowercase()
    val offset = Math.max(0, p.optInt("offset", 0))
    val limit = Math.max(10, Math.min(150, p.optInt("limit", 60)))
    val filtered = JSONArray()
    val catCounts = LinkedHashMap<String, Int>()
    for (i in 0 until arr.length()) {
      val ch = arr.optJSONObject(i) ?: continue
      val group = ch.optString("group", "").trim().ifEmpty { "General" }
      catCounts[group] = (catCounts[group] ?: 0) + 1
      if (sub.isNotEmpty() && !group.lowercase().equals(sub, true)) {
        val groups = ch.optJSONArray("groups") ?: JSONArray()
        var match = false
        for (g in 0 until groups.length()) if (groups.optString(g).trim().lowercase().equals(sub, true)) { match = true; break }
        if (!match) continue
      }
      if (query.isEmpty() || ch.optString("_search").contains(query)) filtered.put(ch)
    }
    val categories = JSONArray()
    for (g in catCounts.keys.sortedByDescending { catCounts[it] ?: 0 }.take(60)) {
      categories.put(JSONObject().put("id", g).put("name", g).put("count", catCounts[g] ?: 0))
    }
    val page = JSONArray()
    val end = Math.min(filtered.length(), offset + limit)
    for (i in offset until end) page.put(filtered.optJSONObject(i))
    return JSONObject().put("channels", page).put("total", filtered.length())
      .put("hasMore", end < filtered.length()).put("categories", categories)
  }

  fun play(p: JSONObject): JSONObject {
    var url = p.optString("url", "").trim()
    if (url.isEmpty()) throw IllegalArgumentException("El canal no tiene URL de stream")
    if (url.startsWith("tvplus:")) {
      url = TvPlusConnector.resolve(JSONObject().put("code", url.removePrefix("tvplus:"))) .optString("url", url)
    }
    val headers = JSONObject()
    val ua = p.optString("userAgent", "")
    if (ua.isNotEmpty()) headers.put("User-Agent", ua)
    val ref = p.optString("referrer", "")
    if (ref.isNotEmpty()) {
      headers.put("Referer", ref)
      try {
        val host = java.net.URL(ref)
        headers.put("Origin", "${host.protocol}://${host.host}")
      } catch (_: Throwable) {}
    }
    val isHls = Regex("\\.m3u8(?:[?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)
    return JSONObject()
      .put("url", url)
      .put("headers", headers)
      .put("mime", if (isHls) "application/x-mpegURL" else "video/mp2t")
      .put("isHls", isHls)
      .put("isLive", true)
      .put("title", p.optString("name", ""))
      .put("source", p.optString("source", "iptv"))
  }
}
