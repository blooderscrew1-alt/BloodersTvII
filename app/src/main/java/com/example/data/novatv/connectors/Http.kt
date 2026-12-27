package com.example.data.novatv.connectors

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Cliente HTTP compartido por todos los conectores de NovaTV.
 * No depende del servicio de XuperTV: cada petición se hace directamente
 * desde el dispositivo Android TV al endpoint público o al servidor del usuario.
 */
object Http {
  const val UA = "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

  private val client: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .followRedirects(true)
    .followSslRedirects(true)
    .retryOnConnectionFailure(true)
    .build()

  // Clients tuned per call timeout. newBuilder() shares the connection pool,
  // but building one per request still allocated on every connector call.
  private val timeoutClients = java.util.concurrent.ConcurrentHashMap<Int, OkHttpClient>()

  private fun clientFor(timeoutMs: Int): OkHttpClient = when {
    timeoutMs <= 0 -> client
    else -> timeoutClients.computeIfAbsent(timeoutMs) {
      client.newBuilder().callTimeout(it.toLong(), TimeUnit.MILLISECONDS).build()
    }
  }

  @JvmStatic
  fun text(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 0): String {
    val request = Request.Builder().url(url)
    request.header("User-Agent", UA)
    request.header("Accept", "text/html,application/json,application/xml,text/plain,*/*")
    headers.forEach { (k, v) -> if (v.isNotEmpty()) request.header(k, v) }
    val call = clientFor(timeoutMs).newCall(request.build())
    call.execute().use { response ->
      val body: ResponseBody = response.body ?: throw IOException("Respuesta vacía de $url")
      val bytes = body.bytes()
      val text = String(bytes, Charsets.UTF_8)
      if (!response.isSuccessful) throw IOException("HTTP ${response.code} en $url" + if (text.isNotBlank()) ": ${text.take(160)}" else "")
      return text
    }
  }

  @JvmStatic
  fun json(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 0): JSONObject {
    val raw = text(url, headers, timeoutMs).trim()
    if (raw.isEmpty()) throw IOException("JSON vacío de $url")
    return JSONObject(raw)
  }

  @JvmStatic
  fun jsonArray(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 0): JSONArray {
    val raw = text(url, headers, timeoutMs).trim()
    if (raw.isEmpty()) throw IOException("JSON vacío de $url")
    return JSONArray(raw)
  }

  @JvmStatic
  fun safeUrl(base: String, path: String): String {
    return if (path.startsWith("http://") || path.startsWith("https://")) path
    else base.trimEnd('/') + "/" + path.trimStart('/')
  }

  @JvmStatic
  fun normalizeServer(raw: String): String {
    var s = raw.trim()
    if (s.isEmpty()) return ""
    if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
    s = s.trimEnd('/')
    s = s.replace(Regex("/(player_api\\.php|get\\.php)(\\?.*)?$", RegexOption.IGNORE_CASE), "")
    return s.trimEnd('/')
  }

  @JvmStatic
  fun err(e: Throwable): JSONObject = JSONObject().put("ok", false).put("error", e.message ?: e.toString())
}
