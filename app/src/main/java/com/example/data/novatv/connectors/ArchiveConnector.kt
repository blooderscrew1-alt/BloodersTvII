package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject

/** Videoteca: películas de dominio público de Internet Archive (API abierta). */
object ArchiveConnector {
  private const val SEARCH = "https://archive.org/advancedsearch.php"
  private const val IMG = "https://archive.org/services/img/"
  private const val DOWNLOAD = "https://archive.org/download/"
  private const val EXCLUDE = " AND NOT subject:(sex OR erotic OR porn OR adult OR nudity) AND NOT title:(sex OR erotic OR porn OR nude)"

  private data class Row(val id: String, val title: String, val q: String)
  private val ROWS = listOf(
    Row("clasicos", "Clásicos del cine", "collection:(feature_films) AND mediatype:(movies) AND year:[1920 TO 1995]"),
    Row("espanol", "Cine en español", "collection:(feature_films) AND mediatype:(movies) AND language:(Spanish OR spa)"),
    Row("noir", "Cine negro", "collection:(Film_Noir) AND mediatype:(movies)"),
    Row("terror", "Terror y ciencia ficción", "collection:(SciFi_Horror) AND mediatype:(movies)"),
    Row("comedia", "Comedia clásica", "collection:(Comedy_Films) AND mediatype:(movies)"),
    Row("oeste", "Del oeste", "collection:(feature_films) AND mediatype:(movies) AND subject:(western)"),
    Row("mudo", "Cine mudo", "collection:(silent_films) AND mediatype:(movies)"),
    Row("dibujos", "Dibujos animados", "collection:(classic_cartoons) AND mediatype:(movies)")
  )

  private fun clean(v: Any?, max: Int = 500): String = (v?.toString() ?: "").replace(Regex("<[^>]*>"), " ")
    .replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("[\\u0000-\\u001f]+"), " ")
    .replace(Regex("\\s+"), " ").trim().take(max)

  private fun first(v: Any?): String = when (v) {
    is JSONArray -> v.optString(0, "")
    else -> v?.toString() ?: ""
  }

  private fun item(doc: JSONObject): JSONObject? {
    val id = doc.optString("identifier", "")
    if (id.isEmpty()) return null
    var title = clean(doc.opt("title"), 140).replace(Regex("\\s*\\((19|20)\\d{2}\\)\\s*$"), "")
    if (title.isEmpty()) title = id
    val genres = JSONArray()
    val subjects = first(doc.opt("subject")).lowercase()
    when {
      Regex("horror|terror|zombie|vampire").containsMatchIn(subjects) -> genres.put("Terror")
      Regex("sci-?fi|science fiction").containsMatchIn(subjects) -> genres.put("Ciencia ficción")
      Regex("comed").containsMatchIn(subjects) -> genres.put("Comedia")
      Regex("western|cowboy").containsMatchIn(subjects) -> genres.put("Del oeste")
      Regex("drama").containsMatchIn(subjects) -> genres.put("Drama")
    }
    val poster = IMG + java.net.URLEncoder.encode(id, "UTF-8")
    return JSONObject()
      .put("id", "vt:ia:$id")
      .put("contentId", id)
      .put("name", title)
      .put("title", title)
      .put("kind", "movie")
      .put("year", doc.optString("year", ""))
      .put("genres", genres)
      .put("overview", clean(doc.opt("description"), 600))
      .put("synopsis", clean(doc.opt("description"), 600))
      .put("poster", poster)
      .put("backdrop", poster)
      .put("source", "archive")
      .put("sourceId", "videoteca")
      .put("playable", true)
  }

  private fun searchRows(q: String, page: Int, rows: Int): JSONObject {
    val url = SEARCH + "?q=" + java.net.URLEncoder.encode(q + EXCLUDE, "UTF-8") +
      "&fl[]=identifier&fl[]=title&fl[]=year&fl[]=subject&fl[]=description" +
      "&sort[]=downloads+desc&rows=$rows&page=$page&output=json"
    val json = Http.json(url)
    val docs = json.optJSONObject("response")?.optJSONArray("docs") ?: JSONArray()
    val items = JSONArray()
    val seen = HashSet<String>()
    for (i in 0 until docs.length()) {
      val doc = docs.optJSONObject(i) ?: continue
      val it = item(doc) ?: continue
      val key = it.optString("name").lowercase().replace(Regex("[^a-z0-9]"), "") + "|" + it.optString("year")
      if (!seen.add(key)) continue
      items.put(it)
    }
    return JSONObject().put("items", items).put("total", json.optJSONObject("response")?.optInt("numFound", items.length()) ?: items.length())
  }

  fun home(p: JSONObject): JSONObject {
    val page = Math.max(1, p.optInt("page", 1))
    val rows = JSONArray()
    for (row in ROWS) {
      val data = try { searchRows(row.q, page, 24) } catch (_: Throwable) { continue }
      val items = data.optJSONArray("items") ?: JSONArray()
      if (items.length() > 0) rows.put(JSONObject().put("title", row.title).put("items", items))
    }
    return JSONObject().put("rows", rows).put("page", page)
  }

  fun search(p: JSONObject): JSONObject {
    val query = p.optString("query", p.optString("q", "")).trim()
    if (query.isEmpty()) return JSONObject().put("items", JSONArray())
    return searchRows("title:($query) OR subject:($query) AND mediatype:(movies)", Math.max(1, p.optInt("page", 1)), 60)
  }

  fun play(p: JSONObject): JSONObject {
    val id = p.optString("id", p.optString("contentId", "")).removePrefix("vt:ia:").trim()
    if (id.isEmpty()) throw IllegalArgumentException("Película no válida")
    val meta = Http.json("https://archive.org/metadata/${java.net.URLEncoder.encode(id, "UTF-8")}")
    val files = meta.optJSONArray("files") ?: JSONArray()
    val mp4 = ArrayList<Pair<Int, JSONObject>>()
    for (i in 0 until files.length()) {
      val f = files.optJSONObject(i) ?: continue
      val name = f.optString("name", "")
      if (!name.matches(Regex(".*\\.(mp4|m4v)$", RegexOption.IGNORE_CASE))) continue
      var h = f.optInt("height", 360)
      if (Regex("512kb", RegexOption.IGNORE_CASE).containsMatchIn(name)) h = 240
      mp4.add((if (h <= 720) h else 0) to f)
    }
    val picked = mp4.sortedWith(compareByDescending<Pair<Int, JSONObject>> { it.first }.thenByDescending { it.second.optLong("size", 0) })
      .firstOrNull()?.second ?: throw IllegalStateException("Esta película no tiene un MP4 reproducible")
    val url = DOWNLOAD + id + "/" + java.net.URLEncoder.encode(picked.optString("name"), "UTF-8").replace("%2F", "/")
    return JSONObject()
      .put("url", url)
      .put("headers", JSONObject().put("User-Agent", Http.UA))
      .put("isHls", false)
      .put("mime", "video/mp4")
      .put("title", p.optString("name", p.optString("title", id)))
      .put("source", "archive")
  }
}
