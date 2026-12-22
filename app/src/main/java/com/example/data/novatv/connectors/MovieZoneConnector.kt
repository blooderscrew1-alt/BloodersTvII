package com.example.data.novatv.connectors

import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/**
 * Catálogo MovieZone (lamovie.org): WP REST listing + búsqueda + detalle.
 * Es un adaptador cliente: NO aloja ni redistribuye ningún contenido.
 */
object MovieZoneConnector {
  private const val API = "https://lamovie.org/wp-api/v1"
  private const val UPLOADS = "https://lamovie.org/wp-content/uploads"
  private val cache = Collections.synchronizedMap(HashMap<String, Pair<Long, Any>>())
  private const val TTL = 10 * 60 * 1000L

  private fun cached(key: String): Any? {
    val hit = cache[key] ?: return null
    return if (System.currentTimeMillis() - hit.first < TTL) hit.second else null
  }
  private fun remember(key: String, value: Any) { cache[key] = System.currentTimeMillis() to value }

  private fun img(path: String): String {
    val s = path.trim()
    return when {
      s.isEmpty() -> ""
      s.startsWith("http") -> s
      s.startsWith("/") -> UPLOADS + s
      else -> "$UPLOADS/$s"
    }
  }

  private fun toItem(post: JSONObject, row: String, catOverride: String = ""): JSONObject? {
    val id = post.optString("_id", "")
    if (id.isEmpty()) return null
    val type = post.optString("type", "")
    val isSeries = type in setOf("tvshows", "animes", "novels", "wwe")
    val images = post.optJSONObject("images")
    val imageArray = post.optJSONArray("images")
    var poster = ""
    var backdrop = ""
    if (images != null) {
      poster = img(images.optString("poster", ""))
      backdrop = img(images.optString("backdrop", ""))
    } else if (imageArray != null && imageArray.length() > 0) {
      val first = imageArray.optJSONObject(0)
      if (first != null) {
        poster = img(first.optString("poster", ""))
        backdrop = img(first.optString("backdrop", ""))
      }
    }
    if (poster.isEmpty()) {
      val galleries = post.optJSONArray("galleries")
      if (galleries != null && galleries.length() > 0) {
        val line = galleries.optString(0).lineSequence().firstOrNull()?.trim() ?: ""
        if (line.isNotEmpty()) poster = if (line.startsWith("http")) line else "https://image.tmdb.org/t/p/w500$line"
      }
    }
    if (backdrop.isEmpty()) backdrop = poster
    val title = post.optString("title", post.optString("original_title", ""))
    var year = post.optString("release_date", "").take(4)
    if (year.length != 4 || year.toIntOrNull() == null) {
      year = Regex("\\((\\d{4})\\)").find(title)?.groupValues?.get(1) ?: ""
    }
    val genres = JSONArray()
    if (type == "animes") { genres.put("Anime"); genres.put("Animación") }
    if (type == "novels") { genres.put("Telenovela"); genres.put("Novela") }
    val subject = post.optString("overview", "")
    return JSONObject()
      .put("id", "mz_${type}_$id")
      .put("contentId", id)
      .put("name", title)
      .put("title", title)
      .put("kind", if (isSeries) "series" else "movie")
      .put("category", catOverride.ifEmpty { if (type == "animes") "anime" else if (type == "novels") "novela" else if (isSeries) "serie" else "pelicula" })
      .put("year", year)
      .put("score", post.optString("rating", post.optString("community_rating", "")))
      .put("duration", if (post.has("runtime")) "${post.optString("runtime")} min" else "")
      .put("genres", genres)
      .put("overview", subject)
      .put("synopsis", subject)
      .put("poster", poster)
      .put("backdrop", backdrop)
      .put("landscape", backdrop)
      .put("row", row)
      .put("source", "moviezone")
      .put("sourceId", "moviezone")
  }

  private fun listing(endpoint: String, row: String, category: String): JSONArray {
    cached(endpoint)?.let { return it as JSONArray }
    val json = Http.json(endpoint)
    val posts = json.optJSONObject("data")?.optJSONArray("posts") ?: JSONArray()
    val out = JSONArray()
    for (i in 0 until posts.length()) {
      val item = toItem(posts.optJSONObject(i) ?: continue, row, category) ?: continue
      out.put(item)
    }
    remember(endpoint, out)
    return out
  }

  private fun listUrl(postType: String, page: Int, orderBy: String = "ID", perPage: Int = 30): String {
    return "$API/listing/movies?page=$page&orderBy=$orderBy&order=desc&postType=$postType&postsPerPage=$perPage"
  }

  fun home(p: JSONObject): JSONObject {
    val root = p.optString("root", "movies").lowercase()
    val page = Math.max(1, p.optInt("page", 1))
    val specs: List<Triple<String, String, String>> = when (root) {
      "series", "serie" -> listOf(
        Triple(listUrl("tvshows", page), "Estrenos de series", "serie"),
        Triple(listUrl("tvshows", page, "views"), "Lo más visto", "serie"),
        Triple(listUrl("tvshows", page, "rating"), "Mejor valoradas", "serie"),
        Triple(listUrl("novels", 1, "ID", 50), "Telenovelas y dramas", "novela"))
      "anime" -> listOf(
        Triple(listUrl("animes", page), "Anime reciente", "anime"),
        Triple(listUrl("animes", page, "views"), "Anime popular", "anime"),
        Triple(listUrl("animes", page, "rating"), "Mejor valorado", "anime"))
      "kids", "infantil" -> listOf(
        Triple("$API/search?q=animacion&postType=movies", "Animación y familia", "infantil"),
        Triple("$API/search?q=disney&postType=movies", "Clásicos Disney", "infantil"),
        Triple("$API/search?q=pixar&postType=movies", "Mundo Pixar", "infantil"),
        Triple(listUrl("animes", 2, "views"), "Series animadas", "infantil"))
      else -> listOf(
        Triple(listUrl("movies", page), "Estrenos", "pelicula"),
        Triple(listUrl("movies", page, "views"), "Películas populares", "pelicula"),
        Triple(listUrl("movies", page, "rating"), "Mejor valoradas", "pelicula"),
        Triple(listUrl("movies", page + 1), "Recién agregadas", "pelicula"))
    }
    val rows = JSONArray()
    for (spec in specs) {
      val items = try { listing(spec.first, spec.second, spec.third) } catch (_: Throwable) { JSONArray() }
      if (items.length() > 0) rows.put(JSONObject().put("title", spec.second).put("items", items))
    }
    return JSONObject().put("rows", rows).put("root", root).put("page", page)
  }

  fun search(p: JSONObject): JSONObject {
    val q = p.optString("query", p.optString("q", "")).trim()
    if (q.length < 2) return JSONObject().put("items", JSONArray())
    val url = "$API/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&postType=all"
    val posts = try { Http.json(url).optJSONObject("data")?.optJSONArray("posts") ?: JSONArray() } catch (_: Throwable) { JSONArray() }
    val items = JSONArray()
    for (i in 0 until posts.length()) {
      toItem(posts.optJSONObject(i) ?: continue, "Resultados")?.let { items.put(it) }
    }
    return JSONObject().put("items", items).put("query", q)
  }

  fun detail(p: JSONObject): JSONObject {
    val id = p.optString("contentId", p.optString("id", "")).removePrefix("mz_")
    // Busca en el caché de listados; si no está, consulta el endpoint de ficha.
    var item: JSONObject? = null
    synchronized(cache) {
      for (value in cache.values) {
        val arr = value.second as? JSONArray ?: continue
        for (i in 0 until arr.length()) {
          val candidate = arr.optJSONObject(i) ?: continue
          if (candidate.optString("contentId", "") == id) { item = candidate; break }
        }
        if (item != null) break
      }
    }
    if (item == null) {
      val data = Http.json("$API/post/$id")
      val post = data.optJSONObject("data")?.optJSONObject("post") ?: data.optJSONObject("post") ?: data
      item = toItem(post, "Detalle")
    }
    return JSONObject().put("item", item ?: JSONObject()).put("episodes", episodes(JSONObject().put("contentId", id).put("season", 1)).optJSONArray("episodes") ?: JSONArray())
  }

  fun episodes(p: JSONObject): JSONObject {
    val id = p.optString("contentId", p.optString("id", "")).removePrefix("mz_")
    val season = Math.max(1, p.optInt("season", 1))
    val eps = JSONArray()
    val data = try { Http.json("$API/seasons/$id") } catch (_: Throwable) { JSONObject() }
    val seasons = data.optJSONArray("data") ?: data.optJSONArray("seasons") ?: JSONArray()
    for (s in 0 until seasons.length()) {
      val sObj = seasons.optJSONObject(s) ?: continue
      val seasonNumber = sObj.optInt("season", s + 1)
      if (seasonNumber != season) continue
      val list = sObj.optJSONArray("episodes") ?: sObj.optJSONArray("episodes_data") ?: JSONArray()
      for (i in 0 until list.length()) {
        val e = list.optJSONObject(i) ?: continue
        eps.put(JSONObject()
          .put("id", "mz_${id}_S${season}E${e.optInt("episode", i + 1)}")
          .put("contentId", id)
          .put("season", season)
          .put("episode", e.optInt("episode", i + 1))
          .put("name", "T${season}E${e.optInt("episode", i + 1)} — ${e.optString("title", "Episodio ${i + 1}")}")
          .put("title", e.optString("title", "Episodio ${i + 1}"))
          .put("poster", img(e.optString("poster", "")))
          .put("kind", "episode")
          .put("source", "moviezone"))
      }
    }
    return JSONObject().put("episodes", eps).put("season", season)
  }

  fun play(p: JSONObject): JSONObject {
    val id = p.optString("contentId", p.optString("id", "")).removePrefix("mz_")
    if (id.isEmpty()) throw IllegalArgumentException("Contenido no válido")
    val raw = Http.text("$API/play/$id", mapOf("Referer" to "https://lamovie.org/"), 20000)
    val candidates = ArrayList<String>()
    val urlRegex = Regex("https?://[^\\s'\"<>`\\\\]+")
    for (match in urlRegex.findAll(raw)) {
      val u = match.value.replace("\\/", "/").replace("\\x2F", "/")
      if (u.contains("m3u8") || u.contains(".mp4") || u.contains("video")) candidates.add(u)
    }
    val vtt = Regex("https?://[^\\s'\"<>`\\\\]+\\.vtt").findAll(raw).map { it.value }.take(5).toList()
    val url = candidates.firstOrNull { it.contains("m3u8") } ?: candidates.firstOrNull { it.contains(".mp4") }
      ?: throw IllegalStateException("Este título no tiene un stream HTTP directo disponible")
    val subs = JSONArray()
    vtt.forEach { subs.put(JSONObject().put("url", it).put("lang", "es").put("format", "vtt")) }
    return JSONObject()
      .put("url", url)
      .put("headers", JSONObject().put("User-Agent", Http.UA).put("Referer", "https://lamovie.org/"))
      .put("isHls", url.contains("m3u8"))
      .put("mime", if (url.contains("m3u8")) "application/x-mpegURL" else "video/mp4")
      .put("title", p.optString("name", p.optString("title", "")))
      .put("subtitles", subs)
      .put("source", "moviezone")
  }
}
