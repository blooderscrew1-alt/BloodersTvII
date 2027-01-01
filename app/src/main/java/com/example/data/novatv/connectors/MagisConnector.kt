package com.example.data.novatv.connectors

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64 as ABase64
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Conector nativo del portal Magis (el usado por XuperTV).
 *
 * Porta a Kotlin el protocolo del servicio `service/magis.js`:
 *  - cuerpo JSON cifrado con 3DES-ECB y codificado en hex/base64,
 *  - cabeceras firmadas (`apk`, `apkVer`, `spkgVer`, `X-Request-Trace`, `X-Client-Meta`),
 *  - rotación de hosts,
 *  - sesión obtenida de semillas públicas (cuando la IP está en la lista negra
 *    regional del portal) o activación real `v3/snToken` + `v8/active`,
 *  - catálogo `getNextColumns`, búsqueda `v3/searchByName`, detalle `v4/getItemData`,
 *    reproducción `v10/startPlayVOD` + `getSlbInfo` (CDN de VOD),
 *  - TV en vivo `v6/getLiveData` + `v4/startPlayLive` + firma `sign_o3` (MD5 con sal).
 *
 * Todas las peticiones salen del dispositivo: NovaTV no aloja ningún proxy.
 */
object MagisConnector {
  private const val KEY_HEX = "db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b"
  private const val PORTAL_CODE = "masnew"
  private const val APP_ID = "com.android.msandroid"
  private const val APK_VERSION = "49920"
  private const val APK_VER_HEADER = "49920"
  private const val SPKG_VER = "2024-12-06 10:43:45_33_13_"
  private const val CLIENT_META_SALT = "213f24ac-14b7-4c03-a209-383ead1b014f"
  private const val UA_PORTAL = "okhttp/3.12.12"
  private const val CONTENT_TYPE = "application/json;charset=utf-8"
  private const val SNTOKEN_SALT = "ntFT65w6itH!lHCPw7D=@qnsFC5adD28"
  private const val FIXED_MAC = "02:00:00:00:00:00"
  private const val FIXED_RESERVE1 = "583442714b345572434a4d5769637461545a735936413d3d"
  private const val FIXED_DRM_ID = "0iSGEyv2EqiS/nqI/I3hqdu12irw5Q3/uqrWvRFx9bM="
  private const val UA_CDN = "Ranger/4.9.4-17294ac0"
  private const val LIVE_APP_VERSION = "49902"
  private const val SEEDS_URL = "https://raw.githubusercontent.com/cristianco7/XUPER-HYDRA-PORT-WEBOS/seeds/seeds.json"
  private const val SEEDS_ASSET = "www/data/seeds.json"
  /** LuaTV considera la sesión vigente durante 6 h (`SESSION_MAX_AGE_MS`). */
  private const val SESSION_MAX_AGE_MS = 6 * 60 * 60 * 1000L
  private const val SEED_MIN_LIFE_S = 10 * 60L
  private const val SEEDS_TIMEOUT_S = 6L
  private const val SEARCH_CACHE_TTL_MS = 60 * 1000L
  private const val SLB_TTL_MS = 60 * 1000L
  /** Un CDN de VOD sano se recuerda para que la siguiente película arranque sin sondear. */
  private const val VOD_CDN_GOOD_TTL_MS = 3 * 60 * 1000L
  /** Tiempo máximo esperando al primer CDN sano antes de caer al orden original. */
  private const val VOD_CDN_PROBE_MS = 2_000L
  private const val SHARED_EMAIL = "kinoplayer@outlook.es"
  private const val SHARED_PASSWORD_SALT = "cloudstream"
  private const val SHARED_PASSWORD_RAW = "Cris2337677"
  /** Vida de la lista de semillas en memoria antes de volver a pedirla. */
  private const val SEEDS_TTL_MS = 10 * 60 * 1000L
  /** Espera mínima entre descargas del feed tras un fallo de red. */
  private const val SEEDS_RETRY_MS = 15 * 1000L

  private val HOSTS = listOf(
    "edastu.udigkkrc.com", "brkhzs.udigkkrc.com", "mptec.dhkrxuzcy.com",
    "ftmrmy.jdfey0cd.com", "fuxok.nguvmqhpk.com", "eajmnp.hcgv1dt8.com",
    "hinumz.a878kkoyc.com", "krdwvd.swcaw7qx.com", "osuhk.m3x8o50te.com",
    "oogoy.f30c96w8.com"
  )

  /** Solo pruebas: hosts alternativos (admiten http://127.0.0.1:puerto). */
  @Volatile internal var hostsOverride: List<String>? = null
  /** Solo pruebas: URL alternativa del feed de semillas. */
  @Volatile internal var seedsUrlOverride: String? = null

  private fun activeHosts(): List<String> = hostsOverride ?: HOSTS

  private val ROOT_CODES = mapOf(
    "featured" to "masnew_featured", "home" to "masnew_featured",
    "movies" to "masnew_movies", "series" to "masnew_series",
    "anime" to "masnew_anime", "kids" to "masnew_kids", "free" to "masnew_free"
  )
  private val ROOT_CATEGORY = mapOf(
    "featured" to "destacado", "home" to "destacado", "movies" to "pelicula",
    "series" to "serie", "anime" to "anime", "kids" to "infantil", "free" to "gratis"
  )

  /**
   * Códigos con los que el portal invalida la sesión prestada. La lista sigue
   * la de `service/magis.js` de LuaTV (SESSION_DEAD). En particular
   * `aaa100083` («la cuenta ya inició sesión en otro dispositivo») no trae
   * ninguna palabra clave de login en el texto, así que debe reconocerse por
   * código: antes se propagaba como error y Magis se quedaba sin catálogo.
   */
  private val DEAD_CODES = setOf(
    "aaa100027", "aaa100028", "aaa100080", "aaa100082", "aaa100083",
    "portal100024", "portal100001", "portal200001"
  )

  private val LIVE_SALT = byteArrayOf(
    115, 97, 108, 116, 51, 51, 51, 51, 61, 52,
    152.toByte(), 13, 10, 21, 50, 201.toByte(), 195.toByte(), 130.toByte(), 23, 8, 192.toByte()
  )

  private val keySpec = SecretKeySpec(hexToBytes(KEY_HEX), "DESede")
  private val mediaJson = CONTENT_TYPE.toMediaType()

  private val client = OkHttpClient.Builder()
    .connectTimeout(4, TimeUnit.SECONDS)
    .readTimeout(9, TimeUnit.SECONDS)
    .writeTimeout(6, TimeUnit.SECONDS)
    .callTimeout(10, TimeUnit.SECONDS)
    .followRedirects(true)
    .retryOnConnectionFailure(true)
    .build()

  /** Cliente corto para descartar CDN muertos (403/timeout/TLS) sin retrasar el arranque. */
  private val vodProbeClient = client.newBuilder()
    .connectTimeout(1_200, TimeUnit.MILLISECONDS)
    .readTimeout(1_800, TimeUnit.MILLISECONDS)
    .callTimeout(2_000, TimeUnit.MILLISECONDS)
    .retryOnConnectionFailure(false)
    .build()

  private data class Seed(val userId: String, val userToken: String, val sn: String, val exp: Long)
  private data class MSession(val userId: String, val userToken: String, val sn: String, val seed: Seed?, val at: Long)

  private class PortalException(val code: String, msg: String) : Exception(if (msg.isBlank()) code else "$code $msg")

  private val lock = Any()
  private var session: MSession? = null
  private var seeds: MutableList<Seed> = mutableListOf()
  private var seedsAt = 0L
  private var seedsLoaded = false
  private val deadSeeds = HashSet<String>()
  /**
   * El portal respondió que la sesión caducó. Hay que descargar semillas
   * frescas antes de seguir usando la lista cacheada.
   */
  private var seedsNeedRefresh = false
  /** Momento del último intento fallido de descargar el feed (evita martillear la red). */
  private var lastSeedFetchFailAt = 0L
  private val seedsFetchLock = Any()
  /** Serializa la creación de sesión (activación real, cuenta compartida o semilla). */
  private val sessionFetchLock = Any()
  private var hostIndex = 0
  /** Búsquedas recientes (clave "pagina|consulta" -> momento, respuesta). */
  private val searchCache = HashMap<String, Pair<Long, JSONObject>>()
  private var slb: JSONObject? = null
  private var slbAt = 0L
  /** Base del último CDN que respondió 2xx y cuándo se comprobó. */
  private var vodGoodBase = ""
  private var vodGoodAt = 0L
  /** Bases que fallaron en la última sonda; se posponen mientras el CDN bueno siga vigente. */
  private val vodBadBases = HashMap<String, Long>()
  /** Mapa id de episodio ("portal_<id>") -> contentId de la temporada/serie para startPlayVOD. */
  private val episodeSeries = HashMap<String, String>()

  // ---------------------------------------------------------------------------
  // Cifrado / utilidades
  // ---------------------------------------------------------------------------
  private fun hexToBytes(hex: String): ByteArray {
    val clean = hex.trim()
    require(clean.length % 2 == 0) { "hex inválido" }
    return ByteArray(clean.length / 2) { i ->
      ((Character.digit(clean[i * 2], 16) shl 4) or Character.digit(clean[i * 2 + 1], 16)).toByte()
    }
  }

  private fun bytesToHex(b: ByteArray): String {
    val sb = StringBuilder(b.size * 2)
    for (x in b) sb.append(String.format("%02x", x.toInt() and 0xff))
    return sb.toString()
  }

  /** Cifra igual que el JS original: hex(ascii(base64(3DES-ECB-PKCS7(json))))). */
  private fun encryptBody(json: String): String {
    val cipher = Cipher.getInstance("DESede/ECB/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, keySpec)
    val encrypted = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
    val b64 = ABase64.encodeToString(encrypted, ABase64.NO_WRAP)
    return bytesToHex(b64.toByteArray(Charsets.US_ASCII))
  }

  /** Inverso de encryptBody: hex -> ascii(base64) -> 3DES -> utf8. */
  private fun decryptBlob(hex: String): String {
    val b64 = String(hexToBytes(hex), Charsets.US_ASCII)
    val raw = ABase64.decode(b64.trim(), ABase64.DEFAULT)
    val cipher = Cipher.getInstance("DESede/ECB/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, keySpec)
    return String(cipher.doFinal(raw), Charsets.UTF_8)
  }

  private fun md5Hex(text: String): String =
    bytesToHex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))

  private fun randHex(bytes: Int): String {
    val b = ByteArray(bytes)
    SecureRandom().nextBytes(b)
    return bytesToHex(b)
  }

  private fun randMac(): String {
    val hex = randHex(6)
    return hex.chunked(2).joinToString(":")
  }

  private fun trim(v: Any?): String = when (v) {
    null, JSONObject.NULL -> ""
    else -> v.toString().trim()
  }

  private fun withScheme(raw: String): String {
    var s = trim(raw).trimEnd('/')
    if (s.isEmpty()) return ""
    if (s.startsWith("http://", true)) s = "https://" + s.substring(7)
    if (!s.startsWith("https://", true)) s = "https://$s"
    return s
  }

  private fun bareHost(raw: String): String {
    var s = trim(raw)
    if (s.startsWith("https://", true)) s = s.substring(8)
    if (s.startsWith("http://", true)) s = s.substring(7)
    val slash = s.indexOf('/')
    return if (slash >= 0) s.substring(0, slash) else s
  }

  // ---------------------------------------------------------------------------
  // Semillas y sesión
  // ---------------------------------------------------------------------------
  private fun seedKey(s: Seed) = "${s.userId}|${s.sn}|${s.userToken}"

  /**
   * Incorpora semillas de [raw]. Con [replace] la lista recibida sustituye a
   * la que hubiera en memoria (se usa al refrescar desde el feed); si no, se
   * conservan las vigentes que ya estuvieran cargadas (lectura de la caché).
   * Las semillas marcadas como caducadas nunca se vuelven a añadir.
   */
  private fun parseSeeds(raw: String, replace: Boolean = false) {
    val root = JSONObject(raw)
    val arr = root.optJSONArray("seeds") ?: JSONArray(raw)
    val merged = LinkedHashMap<String, Seed>()
    val nowS = System.currentTimeMillis() / 1000
    val dead = synchronized(lock) { HashSet(deadSeeds) }
    fun add(a: JSONObject) {
      val seed = Seed(
        trim(a.opt("userId")), trim(a.opt("userToken")), trim(a.opt("sn")).lowercase(),
        a.optLong("exp", 0L)
      )
      if (seed.userId.isEmpty() || seed.userToken.isEmpty()) return
      if (seed.exp > 0 && seed.exp < nowS + SEED_MIN_LIFE_S) return
      val key = seedKey(seed)
      if (dead.contains(key)) return
      val prev = merged[key]
      if (prev == null || seed.exp > prev.exp) merged[key] = seed
    }
    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(it) }
    synchronized(lock) {
      if (!replace) {
        // Conservar también las semillas ya cargadas que sigan vigentes.
        for (s in seeds) if (s.exp == 0L || s.exp > nowS + SEED_MIN_LIFE_S) {
          val k = seedKey(s)
          if (!deadSeeds.contains(k) && !merged.containsKey(k)) merged[k] = s
        }
      }
      merged.keys.removeAll { deadSeeds.contains(it) }
      val list = merged.values.sortedByDescending { it.exp }.take(200).toMutableList()
      list.shuffle()
      seeds = list
      seedsAt = System.currentTimeMillis()
      persistSeedsLocked()
    }
  }

  /** Guarda las semillas vigentes para no volver a descargarlas en cada apertura. */
  private fun persistSeedsLocked() {
    try {
      val arr = JSONArray()
      for (s in seeds) {
        if (deadSeeds.contains(seedKey(s))) continue
        arr.put(JSONObject().put("userId", s.userId).put("userToken", s.userToken).put("sn", s.sn).put("exp", s.exp))
      }
      // Se guarda también la lista vacía: si todas caducaron, la caché vieja
      // no debe resucitar en la siguiente apertura de la app.
      Store.saveCachedMagisSeeds(JSONObject().put("seeds", arr).toString())
    } catch (_: Throwable) {}
  }

  /** Carga una sola vez las semillas guardadas en disco (sin red). */
  private fun loadCachedSeeds() {
    synchronized(lock) {
      if (seedsLoaded) return
      seedsLoaded = true
    }
    val cached = try { Store.cachedMagisSeeds() } catch (_: Throwable) { "" }
    if (cached.isNotBlank()) try { parseSeeds(cached) } catch (_: Throwable) {}
  }

  private fun hasUsableSeedLocked(): Boolean {
    val nowS = System.currentTimeMillis() / 1000
    return seeds.any {
      !deadSeeds.contains(seedKey(it)) && (it.exp == 0L || it.exp > nowS + SEED_MIN_LIFE_S)
    }
  }

  private fun fetchSeeds(force: Boolean) {
    loadCachedSeeds()
    val now = System.currentTimeMillis()
    synchronized(lock) {
      val fresh = now - seedsAt < SEEDS_TTL_MS
      val needsNetwork = force || seedsNeedRefresh || !fresh || !hasUsableSeedLocked()
      if (!needsNetwork) return
      if (!force && now - lastSeedFetchFailAt < SEEDS_RETRY_MS) return
    }
    // Un solo hilo descarga el feed; los demás esperan y reutilizan el resultado.
    synchronized(seedsFetchLock) {
      val now2 = System.currentTimeMillis()
      synchronized(lock) {
        val fresh = now2 - seedsAt < SEEDS_TTL_MS
        val needsNetwork = force || seedsNeedRefresh || !fresh || !hasUsableSeedLocked()
        if (!needsNetwork) return
        if (!force && now2 - lastSeedFetchFailAt < SEEDS_RETRY_MS) return
      }
      try {
        val req = Request.Builder().url(seedsUrlOverride ?: SEEDS_URL)
          .header("User-Agent", "NovaTV/1.0 (Android TV)")
          .header("Accept", "application/json")
          .build()
        client.newBuilder().callTimeout(SEEDS_TIMEOUT_S, TimeUnit.SECONDS).build().newCall(req).execute().use { resp ->
          val body = resp.body?.string() ?: ""
          if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
          // La lista recién descargada es la fuente de verdad: sustituye a la
          // cacheada, que puede estar llena de semillas ya caducadas.
          parseSeeds(body, replace = true)
          synchronized(lock) {
            seedsNeedRefresh = false
            lastSeedFetchFailAt = 0L
          }
        }
        return
      } catch (_: Throwable) {
        synchronized(lock) { lastSeedFetchFailAt = System.currentTimeMillis() }
      }
      // Respaldo: semillas empaquetadas en el APK (instantánea del mismo JSON público).
      try {
        val bundled = Assets.text(SEEDS_ASSET)
        synchronized(lock) { if (seeds.isEmpty()) parseSeeds(bundled) }
      } catch (_: Throwable) {}
    }
  }

  /**
   * Precarga semillas y sesión en segundo plano al abrir la app: la primera
   * búsqueda de Magis ya no paga la descarga de semillas ni la activación.
   */
  fun warmUp() {
    Thread({
      try {
        fetchSeeds(false)
        try { ensureSession() } catch (_: Throwable) {}
      } catch (_: Throwable) {}
    }, "magis-warmup").apply {
      isDaemon = true
      priority = Thread.MIN_PRIORITY
    }.start()
  }

  private fun usableSeedLocked(): Seed? {
    val nowS = System.currentTimeMillis() / 1000
    val list = seeds.filter {
      !deadSeeds.contains(seedKey(it)) && (it.exp == 0L || it.exp > nowS + SEED_MIN_LIFE_S)
    }
    return list.randomOrNull()
  }

  private fun deviceBase(s: MSession?): JSONObject = JSONObject().apply {
    put("loginType", "2")
    put("appLanguage", "en")
    put("hardwareInfo", "ranchu")
    put("model", "sdk_gphone64_arm64")
    put("product", "sdk_gphone64_arm64")
    put("cpu", "arm64-v8a")
    put("B29", "")
    put("reserve1", FIXED_RESERVE1)
    put("deviceToken", "")
    put("drmId", FIXED_DRM_ID)
    put("sdkVer", 33)
    put("apkVersion", APK_VERSION)
    put("sysVersion", SPKG_VER)
    put("appId", APP_ID)
    put("sn", s?.sn ?: "")
  }

  private fun fingerprint(): JSONObject = JSONObject().apply {
    put("board", "goldfish_arm64")
    put("brand", "google")
    put("cpuAbi", "arm64-v8a")
    put("device", "emu64a")
    put("diskInfo", "8GB")
    put("display", "sdk_gphone64_arm64")
    put("fingerprint", "google/sdk_gphone64_arm64/emu64a:14/UE1A.230829.036/11228894:user/release-keys")
    put("hardware", "ranchu")
    put("host", "abfarm")
    put("manufacturer", "Google")
    put("ramSize", "4GB")
    put("romSize", "8GB")
    put("tags", "release-keys")
    put("verId", "")
    put("androidId", randHex(8))
    put("cpuId", randHex(8))
    put("serialNumber", randHex(8))
    put("etheMac", randMac())
    put("gatewayMac", randMac())
    put("wifiMac", randMac())
  }

  /** Activación real (sólo útil si la IP del dispositivo no está bloqueada por región). */
  private fun activateReal(): MSession {
    val fp = fingerprint()
    val snRes = postEncrypted("v3/snToken", JSONObject(deviceBase(null).toString()).apply {
      for (k in fp.keys()) put(k, fp.opt(k))
    })
    val snToken = trim(snRes.opt("snToken"))
    if (snToken.isEmpty()) throw IOException("Magis no devolvió snToken")
    val sn = trim(snRes.opt("sn")).ifEmpty { md5Hex(snToken + SNTOKEN_SALT) }.lowercase()
    val act = postEncrypted("v8/active", JSONObject(deviceBase(MSession("", "", sn, null, 0)).toString()).apply {
      put("snToken", snToken)
      put("authVersion", "")
      put("authCode", "")
      put("preCode", "")
      put("macAddr", FIXED_MAC)
      put("reserve1", "")
      put("openNum", 4)
      put("channel", "default")
      put("matadata", "")
      put("signdata", "")
    })
    val userId = trim(act.opt("userId"))
    val userToken = trim(act.opt("userToken"))
    if (userId.isEmpty() || userToken.isEmpty()) throw IOException("Magis no activó la sesión")
    return MSession(userId, userToken, trim(act.opt("sn")).ifEmpty { sn }.lowercase(), null, System.currentTimeMillis())
  }

  private fun currentSession(): MSession? = synchronized(lock) {
    session?.takeIf { System.currentTimeMillis() - it.at < SESSION_MAX_AGE_MS }
  }

  /**
   * Cuenta compartida de respaldo (v8/login), igual que en `service/magis.js`
   * de LuaTV. Solo se usa si la activación real del dispositivo no está
   * disponible; si el portal la rechaza se continúa con las semillas.
   */
  private fun loginShared(): MSession? {
    val body = deviceBase(null)
    body.put("accountType", "2")
    body.put("userName", SHARED_EMAIL)
    body.put("password", md5Hex(SHARED_PASSWORD_RAW + SHARED_PASSWORD_SALT))
    body.put("type", "1")
    body.put("macAddr", FIXED_MAC)
    body.put("areaCode", "")
    body.put("verificationCode", "")
    body.put("verificationToken", "")
    body.put("matadata", "")
    body.put("signdata", "")
    body.put("channel", "default")
    val res = postEncrypted("v8/login", body)
    val userId = trim(res.opt("userId"))
    val userToken = trim(res.opt("userToken"))
    if (userId.isEmpty() || userToken.isEmpty()) return null
    return MSession(
      userId, userToken, trim(res.opt("sn")).lowercase(), null, System.currentTimeMillis()
    )
  }

  /**
   * Creación de sesión con el mismo orden que LuaTV (`ensureSession`):
   *  1. activación real del dispositivo (`v3/snToken` + `v8/active`);
   *  2. cuenta compartida (`v8/login`);
   *  3. semilla pública (primero la caché/feed, luego una descarga forzada).
   *
   * Las semillas del feed son cuentas compartidas por muchos clientes: en
   * cuanto otro dispositivo inicia sesión con una, el portal responde
   * `aaa100083` («la cuenta ya inició sesión en otro dispositivo»). Por eso
   * se intenta primero una activación propia y, al morir una semilla, el
   * siguiente intento vuelve a pasar por activación real antes de gastar
   * otra semilla. Un hilo crea la sesión cada vez; los demás reutilizan.
   */
  private fun ensureSession(): MSession {
    currentSession()?.let { return it }
    synchronized(sessionFetchLock) {
      currentSession()?.let { return it }
      var lastErr: Throwable? = null
      // 1) Activación real (la que usa LuaTV cuando la IP no está bloqueada).
      try {
        val real = activateReal()
        synchronized(lock) { session = real }
        return real
      } catch (e: Throwable) {
        lastErr = e
      }
      // 2) Cuenta compartida de respaldo.
      try {
        val shared = loginShared()
        if (shared != null) {
          synchronized(lock) { session = shared }
          return shared
        }
      } catch (e: Throwable) {
        lastErr = e
      }
      // 3) Semillas públicas.
      try { fetchSeeds(false) } catch (_: Throwable) {}
      synchronized(lock) {
        usableSeedLocked()?.let { seed ->
          val s = MSession(seed.userId, seed.userToken, seed.sn, seed, System.currentTimeMillis())
          session = s
          return s
        }
      }
      // Última oportunidad: descargar el feed saltándose la caché y la espera.
      try { fetchSeeds(true) } catch (_: Throwable) {}
      synchronized(lock) {
        usableSeedLocked()?.let { seed ->
          val s = MSession(seed.userId, seed.userToken, seed.sn, seed, System.currentTimeMillis())
          session = s
          return s
        }
      }
      throw IllegalStateException(
        "Magis: no hay sesión disponible (${lastErr?.message ?: "sin semillas"})", lastErr
      )
    }
  }

  private fun invalidateSession(s: MSession, markDead: Boolean) {
    synchronized(lock) {
      if (markDead && s.seed != null) {
        val key = seedKey(s.seed)
        deadSeeds.add(key)
        seeds.removeAll { seedKey(it) == key }
        // La sesión caducó: la caché local ya no es fiable. El siguiente
        // intento debe descargar semillas frescas en vez de seguir probando
        // una a una las caducadas (con una caché grande el error no se iba).
        seedsNeedRefresh = true
        persistSeedsLocked()
      }
      if (session === s || session?.userToken == s.userToken) session = null
      // Las URLs firmadas (slb) pertenecen a la sesión anterior.
      slb = null
      slbAt = 0L
    }
  }

  // ---------------------------------------------------------------------------
  // Transporte
  // ---------------------------------------------------------------------------
  /** Envía una petición cifrada a un host concreto y devuelve el `data` ya descifrado. */
  private fun postToHost(host: String, method: String, payload: String): JSONObject {
    val trace = UUID.randomUUID().toString()
    val meta = md5Hex(trace + CLIENT_META_SALT)
    val base = if (host.startsWith("http://", true) || host.startsWith("https://", true)) host.trimEnd('/')
    else "https://$host"
    val req = Request.Builder()
      .url("$base/api/portalCore/$method")
      .header("apk", APP_ID)
      .header("apkVer", APK_VER_HEADER)
      .header("spkgVer", SPKG_VER)
      .header("X-Request-Trace", trace)
      .header("X-Client-Meta", meta)
      .header("User-Agent", UA_PORTAL)
      .header("Accept", "application/json")
      .post(payload.toRequestBody(mediaJson))
      .build()
    client.newCall(req).execute().use { resp ->
      val raw = resp.body?.string() ?: ""
      if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} en $method")
      val json = try { JSONObject(raw) } catch (e: Throwable) { throw IOException("Magis: respuesta no JSON en $method") }
      val code = trim(json.opt("returnCode"))
      if (code.isNotEmpty() && code != "0") {
        throw PortalException(code, trim(json.opt("errorMessage")))
      }
      val data = json.opt("data")
      return when (data) {
        null, JSONObject.NULL -> JSONObject()
        is JSONObject -> data
        is String -> {
          if (data.isEmpty()) JSONObject()
          else try {
            val dec = decryptBlob(data)
            JSONObject(dec)
          } catch (e: Throwable) {
            throw IOException("Magis: no se pudo descifrar la respuesta de $method (${e.message})")
          }
        }
        is JSONArray -> JSONObject().put("_array", data)
        else -> JSONObject().put("value", data)
      }
    }
  }

  private fun postEncrypted(method: String, body: JSONObject): JSONObject {
    val payload = encryptBody(body.toString())
    val hosts = activeHosts()
    val startHost = synchronized(lock) { hostIndex }
    val order = hosts.indices.map { hosts[(startHost + it) % hosts.size] }
    var lastErr: Throwable? = null
    // 1) Primero el host que respondió la última vez (normalmente < 1 s).
    try {
      val data = postToHost(order[0], method, payload)
      return data
    } catch (e: PortalException) {
      throw e
    } catch (e: Throwable) {
      lastErr = e
    }
    if (order.size == 1) {
      throw IOException("Magis: no se pudo conectar con el portal (${lastErr?.message ?: "sin respuesta"})", lastErr)
    }
    // 2) Si el host actual falla por red, el resto se prueba en paralelo: gana
    // la primera respuesta válida en lugar de encadenar timeouts de 10 hosts.
    val pool = Executors.newFixedThreadPool(minOf(4, order.size - 1)) { r ->
      Thread(r, "magis-host-race").apply { isDaemon = true }
    }
    val ecs = ExecutorCompletionService<Pair<Int, JSONObject>>(pool)
    val futures = ArrayList<Future<Pair<Int, JSONObject>>>()
    try {
      for (i in 1 until order.size) {
        val idx = (startHost + i) % hosts.size
        val host = order[i]
        futures += ecs.submit(Callable { idx to postToHost(host, method, payload) })
      }
      for (n in 1 until order.size) {
        val fut = ecs.poll(10, TimeUnit.SECONDS) ?: break
        try {
          val (idx, data) = fut.get()
          synchronized(lock) { hostIndex = idx }
          return data
        } catch (e: ExecutionException) {
          val cause = e.cause ?: e
          if (cause is PortalException) throw cause
          lastErr = cause
        } catch (_: Throwable) {
        }
      }
    } finally {
      for (f in futures) f.cancel(true)
      pool.shutdownNow()
    }
    throw IOException("Magis: no se pudo conectar con el portal (${lastErr?.message ?: "sin respuesta"})", lastErr)
  }

  /**
   * Llama a un método del portal. Añade los campos base (portalCode/userId/userToken)
   * y los del dispositivo; rota de semilla si el portal invalida la sesión.
   */
  private fun api(method: String, params: JSONObject? = null, baseFields: Boolean = true): JSONObject {
    var lastErr: Throwable? = null
    for (attempt in 0 until 4) {
      val s = ensureSession()
      val body = deviceBase(s)
      if (baseFields) {
        body.put("portalCode", PORTAL_CODE)
        body.put("userId", s.userId)
        body.put("userToken", s.userToken)
      }
      if (params != null) for (k in params.keys()) body.put(k, params.opt(k))
      try {
        return postEncrypted(method, body)
      } catch (e: PortalException) {
        lastErr = e
        val emsg = e.message ?: ""
        val dead = baseFields && (DEAD_CODES.contains(e.code) || emsg.contains("未登录") ||
          emsg.contains("token") || emsg.contains("sesi", true) || emsg.contains("login", true))
        if (dead) {
          invalidateSession(s, markDead = s.seed != null)
          if (s.seed == null) {
            // Una sesión real bloqueada (p.ej. región): pasar a semillas.
            fetchSeeds(false)
          }
          continue
        }
        throw e
      }
    }
    throw (lastErr ?: IllegalStateException("Magis: sesión no disponible"))
  }

  // ---------------------------------------------------------------------------
  // Mapeo de catálogo
  // ---------------------------------------------------------------------------
  private fun imageOf(a: JSONObject, type: String): String {
    val list = a.optJSONArray("posterList") ?: return ""
    for (i in 0 until list.length()) {
      val p = list.optJSONObject(i) ?: continue
      if (trim(p.opt("fileType")).equals(type, true)) {
        val u = imageUrl(p.opt("fileUrl"))
        if (u.isNotEmpty()) return u
      }
    }
    return ""
  }

  /** Normaliza las URLs de póster/arte (esquema relativo o http -> https). */
  private fun imageUrl(raw: Any?): String {
    var u = trim(raw)
    if (u.isEmpty()) return ""
    if (u.startsWith("//")) u = "https:$u"
    else if (u.startsWith("http://", true)) u = "https://" + u.substring(7)
    return u
  }

  private fun itemFromAsset(a: JSONObject, category: String, kindOverride: String? = null): JSONObject? {
    val contentId = trim(a.opt("contentId"))
    if (contentId.isEmpty()) return null
    val programType = trim(a.opt("programType")).ifEmpty { "movie" }
    val volume = trim(a.opt("volumnCount")).toIntOrNull() ?: 0
    val isSeries = programType == "teleplay" || programType == "series" || volume > 1
    val cats = category.lowercase()
    val kind = kindOverride ?: when {
      cats.contains("anime") -> "anime"
      cats.contains("infantil") || cats.contains("kids") -> "kids"
      isSeries -> "series"
      else -> "movie"
    }
    val tags = trim(a.opt("tags"))
    val genres = JSONArray()
    for (t in tags.split(',')) { val g = t.trim(); if (g.isNotEmpty()) genres.put(g) }
    val release = trim(a.opt("releaseTime")).ifEmpty { trim(a.opt("releaseDate")) }
    val score = trim(a.opt("score"))
    val poster = imageOf(a, "icon").ifEmpty { imageOf(a, "poster") }
    val landscape = imageOf(a, "poster").ifEmpty { imageOf(a, "stage") }
    val backdrop = imageOf(a, "stage").ifEmpty { imageOf(a, "poster") }
    val synopsis = trim(a.opt("description")).ifEmpty { trim(a.opt("synopsis")) }
    val title = trim(a.opt("name")).ifEmpty { trim(a.opt("title")) }
    return JSONObject()
      .put("id", "portal_$contentId")
      .put("contentId", contentId)
      .put("name", title)
      .put("title", title)
      .put("alias", trim(a.opt("alias")))
      .put("kind", kind)
      .put("category", category)
      .put("categories", JSONArray(category.split(',').map { it.trim() }.filter { it.isNotEmpty() }))
      .put("type", if (isSeries) "teleplay" else programType)
      .put("programType", programType)
      .put("isSeries", isSeries)
      .put("portal", true)
      .put("score", score.ifEmpty { "—" })
      .put("rating", score)
      .put("year", if (release.length >= 4) release.substring(0, 4) else "—")
      .put("duration", trim(a.opt("duration")))
      .put("genres", genres)
      .put("director", trim(a.opt("director")))
      .put("actors", trim(a.opt("actorDisplay")))
      .put("overview", synopsis)
      .put("synopsis", synopsis)
      .put("poster", poster)
      .put("landscape", landscape)
      .put("backdrop", backdrop)
      .put("row", "")
      .put("streamUrl", "")
      .put("source", "magis")
      .put("sourceId", "portal")
      .put("playable", true)
  }

  private fun normalizeRoot(root: String): String {
    val r = root.trim().lowercase()
    return when (r) {
      "home", "" -> "featured"
      "series", "serie" -> "series"
      "kids", "infantil" -> "kids"
      "movies", "movie", "peliculas", "películas" -> "movies"
      else -> r
    }
  }

  // ---------------------------------------------------------------------------
  // API pública para ConnectorHub
  // ---------------------------------------------------------------------------
  /** Filas (estilo Netflix) de la portada del portal para una raíz. */
  fun rows(rootRaw: String, pageRaw: Int = 1): JSONObject {
    val root = normalizeRoot(rootRaw)
    val code = ROOT_CODES[root] ?: ROOT_CODES["movies"]!!
    val category = ROOT_CATEGORY[root] ?: ""
    val page = pageRaw.coerceAtLeast(1)
    val res = api("getNextColumns", JSONObject()
      .put("columnCode", code).put("pageNum", page).put("pageSize", 60).put("version", ""))
    val rows = JSONArray()
    val recommend = res.optJSONArray("recommendList") ?: JSONArray()
    for (i in 0 until recommend.length()) {
      val col = recommend.optJSONObject(i) ?: continue
      val assets = col.optJSONArray("assetList") ?: continue
      val items = JSONArray()
      val seen = HashSet<String>()
      for (j in 0 until assets.length()) {
        val asset = assets.optJSONObject(j) ?: continue
        val item = itemFromAsset(asset, category) ?: continue
        if (seen.add(item.optString("id"))) items.put(item)
      }
      if (items.length() == 0) continue
      val title = trim(col.opt("name")).ifEmpty { "Magis" }
      rows.put(JSONObject().put("title", title).put("name", title).put("items", items))
    }
    if (rows.length() == 0) throw IllegalStateException("Magis no devolvió títulos para $root (página $page)")
    return JSONObject().put("ok", true).put("rows", rows).put("root", root).put("page", page).put("source", "magis")
  }

  fun search(query: String, page: Int = 1): JSONObject {
    val q = query.trim()
    if (q.isEmpty()) return JSONObject().put("ok", true).put("items", JSONArray()).put("total", 0).put("source", "magis")
    val pageSafe = page.coerceAtLeast(1)
    // La búsqueda completa de NovaTV vuelve a pedir Magis justo después de la
    // búsqueda rápida: la caché evita repetir la petición al portal.
    val key = "$pageSafe|${q.lowercase()}"
    val now = System.currentTimeMillis()
    synchronized(lock) {
      val hit = searchCache[key]
      if (hit != null && now - hit.first < SEARCH_CACHE_TTL_MS) return JSONObject(hit.second.toString())
    }
    val res = api("v3/searchByName", JSONObject()
      .put("value", q).put("type", "1").put("columnId", "").put("filter", "")
      .put("pageNum", pageSafe).put("pageSize", 50))
    val items = JSONArray()
    val seen = HashSet<String>()
    val groups = res.optJSONArray("searchItemList") ?: JSONArray()
    for (i in 0 until groups.length()) {
      val list = groups.optJSONObject(i)?.optJSONArray("itemList") ?: continue
      for (j in 0 until list.length()) {
        val item = itemFromAsset(list.optJSONObject(j) ?: continue, "") ?: continue
        if (seen.add(item.optString("id"))) items.put(item)
      }
    }
    val out = JSONObject().put("ok", true).put("items", items)
      .put("total", res.optInt("totalSize", items.length())).put("source", "magis")
    if (items.length() > 0) {
      synchronized(lock) {
        if (searchCache.size >= 16) searchCache.clear()
        searchCache[key] = System.currentTimeMillis() to JSONObject(out.toString())
      }
    }
    return out
  }

  /** Solo para pruebas: olvida sesión, semillas y búsquedas recientes. */
  internal fun resetForTests() {
    synchronized(lock) {
      session = null
      seeds = mutableListOf()
      seedsAt = 0L
      seedsLoaded = false
      deadSeeds.clear()
      seedsNeedRefresh = false
      lastSeedFetchFailAt = 0L
      searchCache.clear()
      hostIndex = 0
      slb = null
      slbAt = 0L
      vodGoodBase = ""
      vodGoodAt = 0L
      vodBadBases.clear()
      episodeSeries.clear()
    }
  }

  private fun itemData(contentId: String, type: String): JSONObject =
    api("v4/getItemData", JSONObject()
      .put("contentId", contentId).put("type", type).put("sortType", "0")
      .put("language", "en").put("macAddr", FIXED_MAC))

  /** Detalle completo del portal; devuelve `{item, episodes, seasons}`. */
  fun detail(contentIdRaw: String, preferSeries: Boolean = false): JSONObject {
    val contentId = contentIdRaw.trim()
    if (contentId.isEmpty()) throw IllegalArgumentException("Falta contentId")
    val first = if (preferSeries) "0" else "1"
    val res = try {
      itemData(contentId, first)
    } catch (e: PortalException) {
      itemData(contentId, if (first == "0") "1" else "0")
    }
    val d = res.optJSONObject("assetData") ?: throw IllegalStateException("Magis no devolvió datos del título")
    val item = itemFromAsset(d, "") ?: throw IllegalStateException("Magis devolvió un título vacío")
    val pref = item.optString("kind")
    if (!preferSeries && pref == "series") item.put("kind", "series")
    val (episodes, seasons) = episodesOf(d, contentId, item)
    return JSONObject().put("ok", true).put("item", item).put("episodes", episodes).put("seasons", seasons).put("source", "magis")
  }

  private fun episodesOf(assetData: JSONObject, seasonContentId: String, fallbackItem: JSONObject? = null): Pair<JSONArray, JSONArray> {
    val episodes = JSONArray()
    val seasons = JSONArray()
    val seasonList = assetData.optJSONArray("sameSeasonSeriesList") ?: JSONArray()
    for (i in 0 until seasonList.length()) {
      val s = seasonList.optJSONObject(i) ?: continue
      val sid = trim(s.opt("contentId"))
      val num = s.optInt("seasonNumber", i + 1)
      if (sid.isNotEmpty()) seasons.put(JSONObject().put("season", num).put("number", num).put("id", "portal_$sid"))
    }
    val programs = assetData.optJSONArray("simpleProgramList") ?: assetData.optJSONArray("programList") ?: JSONArray()
    val seriesContentId = seasonContentId
    for (i in 0 until programs.length()) {
      val p = programs.optJSONObject(i) ?: continue
      val epId = trim(p.opt("contentId"))
      if (epId.isEmpty()) continue
      val fullId = "portal_$epId"
      val title = trim(p.opt("name")).ifEmpty { "Episodio ${i + 1}" }
      val number = p.optInt("seriesNumber", i + 1).let { if (it <= 0) i + 1 else it }
      val ep = JSONObject()
        .put("id", fullId)
        .put("contentId", epId)
        .put("title", title)
        .put("name", title)
        .put("number", number)
        .put("episode", number)
        .put("season", 1)
        .put("duration", trim(p.opt("duration")))
        .put("quality", trim(p.opt("quality")))
        .put("isEpisode", true)
        .put("seriesContentId", seriesContentId)
        .put("source", "magis")
      episodes.put(ep)
      episodeSeries[fullId] = seriesContentId
      episodeSeries[epId] = seriesContentId
    }
    if (episodes.length() == 0 && fallbackItem != null) {
      for (i in 0 until seasons.length()) {
        val s = seasons.optJSONObject(i) ?: continue
        s.put("season", s.optInt("number", i + 1))
      }
    }
    return Pair(episodes, seasons)
  }

  /** Episodios/temporadas de una serie del portal. */
  fun episodes(contentIdRaw: String, season: Int): JSONObject {
    val baseId = contentIdRaw.trim().removePrefix("portal_")
    val res = try { itemData(baseId, "0") } catch (e: PortalException) { itemData(baseId, "1") }
    val d = res.optJSONObject("assetData") ?: throw IllegalStateException("Magis no devolvió la serie")
    val seasonList = d.optJSONArray("sameSeasonSeriesList") ?: JSONArray()
    var chosenId: String? = null
    var minNumber = Int.MAX_VALUE
    for (i in 0 until seasonList.length()) {
      val s = seasonList.optJSONObject(i) ?: continue
      val sid = trim(s.opt("contentId"))
      val num = s.optInt("seasonNumber", 0)
      if (sid.isEmpty()) continue
      if (num < minNumber) minNumber = num
      if (num == season && chosenId == null) chosenId = sid
    }
    // Si la temporada pedida no aparece listada, usamos la propia ficha base.
    var data = d
    var seasonContentId = baseId
    if (chosenId != null && chosenId != baseId) {
      try {
        val chosen = try { itemData(chosenId, "0") } catch (e: PortalException) { itemData(chosenId, "1") }
        chosen.optJSONObject("assetData")?.let {
          data = it
          seasonContentId = chosenId
        }
      } catch (_: Throwable) {}
    }
    val (episodes, seasons) = episodesOf(data, seasonContentId)
    val fixedEpisodes = JSONArray()
    for (i in 0 until episodes.length()) {
      val ep = episodes.optJSONObject(i) ?: continue
      ep.put("season", season)
      fixedEpisodes.put(ep)
    }
    // la lista de temporadas siempre debe incluir la solicitada
    val seasonOut = JSONArray()
    var hasCurrent = false
    val distinct = LinkedHashSet<Int>()
    for (i in 0 until seasons.length()) {
      val s = seasons.optJSONObject(i) ?: continue
      val n = s.optInt("number", 0)
      if (n == season) hasCurrent = true
      if (distinct.add(n)) seasonOut.put(JSONObject().put("season", n).put("number", n).put("id", s.optString("id")))
    }
    if (!hasCurrent && distinct.isNotEmpty() && season <= distinct.min()) {
      // la ficha base suele ser la última temporada; si no hay coincidencia dejamos las del portal
    }
    if (seasonOut.length() == 0) seasonOut.put(JSONObject().put("season", season).put("number", season))
    return JSONObject().put("ok", true).put("episodes", fixedEpisodes).put("seasons", seasonOut).put("source", "magis")
  }

  fun isPortalId(id: String): Boolean = id.trim().startsWith("portal_") || episodeSeries.containsKey(id.trim())

  private fun trackHeight(t: JSONObject): Int {
    val q = trim(t.opt("quality")).lowercase()
    Regex("(\\d{3,4})").find(q)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
    return when {
      q.contains("4k") || q.contains("2160") -> 2160
      q.contains("1080") || q.contains("fhd") -> 1080
      q.contains("720") -> 720
      q.contains("480") -> 480
      else -> 0
    }
  }

  private fun getSlbInfo(force: Boolean = false): JSONObject {
    synchronized(lock) {
      val cur = slb
      if (!force && cur != null && System.currentTimeMillis() - slbAt < SLB_TTL_MS) return cur
    }
    val bean = JSONObject()
      .put("hasPay", "0").put("userIdentity", "1").put("type", "merge")
      .put("appVer", APK_VERSION).put("lang", "es").put("encMediaSupported", 1)
      .put("liveCodeList", JSONArray().put("masnew_live"))
      .put("appParams", "").put("reserve1", FIXED_RESERVE1).put("pipFlag", "0")
    val res = try {
      api("v15/getSlbInfo", bean)
    } catch (e: PortalException) {
      api("v14/getSlbInfo", bean)
    }
    synchronized(lock) { slb = res; slbAt = System.currentTimeMillis() }
    return res
  }

  private fun isCfl(url: String): Boolean {
    val q = url.substringAfter('?', "")
    return q.split('&').any { it.trim() == "sign_type=cfl" }
  }

  private data class VodCdn(val bases: List<String>, val auth: String)

  private fun vodCdns(slbInfo: JSONObject): List<VodCdn> {
    val list = slbInfo.optJSONArray("cdn_list") ?: return emptyList()
    val out = ArrayList<VodCdn>()
    // 1) CDN "cfl" gratuitos (firma en el propio CDN)
    for (i in 0 until list.length()) {
      val c = list.optJSONObject(i) ?: continue
      if (!trim(c.opt("tag")).equals("vod", true)) continue
      val urls = c.optJSONArray("url_list") ?: continue
      for (j in 0 until urls.length()) {
        val u = urls.optJSONObject(j) ?: continue
        val auth = trim(u.opt("url"))
        val signType = trim(u.opt("sign_type"))
        if (auth.isNotEmpty() && (isCfl(auth) || signType == "cfl") && trim(u.opt("tag")) == "free") {
          out.add(VodCdn(basesOf(c), auth))
          break
        }
      }
    }
    // 2) CDN con URL libre (tag=free)
    if (out.isEmpty()) {
      for (i in 0 until list.length()) {
        val c = list.optJSONObject(i) ?: continue
        if (!trim(c.opt("tag")).equals("vod", true)) continue
        val urls = c.optJSONArray("url_list") ?: continue
        for (j in 0 until urls.length()) {
          val u = urls.optJSONObject(j) ?: continue
          val auth = trim(u.opt("url"))
          if (auth.isNotEmpty() && (trim(u.opt("tag")) == "free" || auth.contains("tag=free"))) {
            out.add(VodCdn(basesOf(c), auth))
            break
          }
        }
      }
    }
    return out
  }

  private fun basesOf(c: JSONObject): List<String> {
    val out = LinkedHashSet<String>()
    val main = withScheme(trim(c.opt("main_addr")))
    if (main.isNotEmpty()) out.add(main)
    val spared = withScheme(trim(c.opt("spared_addr")))
    if (spared.isNotEmpty()) out.add(spared)
    return out.toList()
  }

  private fun headerObj(license: String, auth: String): JSONObject = JSONObject()
    .put("Content-Auth", auth)
    .put("Content-License", license)
    .put("User-Agent", UA_CDN)
    .put("App", APP_ID)
    .put("App-Version", APK_VERSION)

  private fun candidateBase(candidate: JSONObject): String {
    val url = trim(candidate.opt("url"))
    val cut = url.indexOf("/vod/")
    return if (cut > 0) url.substring(0, cut) else url
  }

  /**
   * Comprueba un CDN con una petición Range mínima (1 KB). Un 2xx confirma
   * que el host, el TLS y la firma `Content-Auth`/`Content-License` sirven
   * para esta sesión; 403, error TLS o timeout lo descartan.
   */
  private fun probeVodCandidate(candidate: JSONObject): Long? {
    val url = trim(candidate.opt("url"))
    if (url.isEmpty()) return null
    val headers = candidate.optJSONObject("headers") ?: JSONObject()
    val builder = Request.Builder().url(url).get()
      .header("Accept-Encoding", "identity")
      .header("Range", "bytes=0-1023")
    for (k in headers.keys()) {
      val v = trim(headers.opt(k))
      if (k.isNotBlank() && v.isNotEmpty()) builder.header(k, v)
    }
    val started = System.nanoTime()
    return try {
      vodProbeClient.newCall(builder.build()).execute().use { resp ->
        if (!resp.isSuccessful) return null
        val source = resp.body?.source() ?: return null
        val buffer = ByteArray(1024)
        if (source.read(buffer, 0, buffer.size) <= 0) return null
        (System.nanoTime() - started) / 1_000_000L
      }
    } catch (_: Throwable) {
      // Un CDN caído no debe impedir reproducir: simplemente se pospone.
      null
    }
  }

  /**
   * Pone delante el CDN de VOD que de verdad responde. El portal devuelve
   * varios espejos, pero no todos sirven: en la práctica los dos primeros
   * pueden contestar 403 y el siguiente sí reproducir. Antes ExoPlayer tenía
   * que fallar dos veces y saltar de espejo en espejo hasta el tercero, lo que
   * se percibía como «hasta el tercer intento». Aquí se sondean los espejos en
   * paralelo (solo cabeceras + 1 KB), se elige el primero sano y se guarda su
   * base unos minutos para que las siguientes películas arranquen directas.
   * Si ningún espejo responde a la sonda se conserva el orden original.
   */
  internal fun orderVodCandidates(
    candidates: JSONArray,
    probe: (JSONObject) -> Long? = ::probeVodCandidate
  ): List<JSONObject> {
    val list = ArrayList<JSONObject>(candidates.length())
    for (i in 0 until candidates.length()) candidates.optJSONObject(i)?.let { list.add(it) }
    if (list.size <= 1) return list
    val now = System.currentTimeMillis()
    val cachedBase = synchronized(lock) {
      if (vodGoodBase.isNotEmpty() && now - vodGoodAt < VOD_CDN_GOOD_TTL_MS) vodGoodBase else ""
    }
    if (cachedBase.isNotEmpty()) {
      val goodIndex = list.indexOfFirst { candidateBase(it) == cachedBase }
      if (goodIndex >= 0) {
        val good = list[goodIndex]
        val rest = list.filterIndexed { index, _ -> index != goodIndex }
        val (bad, healthy) = rest.partition { item ->
          synchronized(lock) {
            val at = vodBadBases[candidateBase(item)] ?: 0L
            at > 0L && now - at < VOD_CDN_GOOD_TTL_MS
          }
        }
        // Primero el bueno; después los no comprobados y al final los caídos.
        return listOf(good) + healthy + bad
      }
    }

    val pool = Executors.newFixedThreadPool(minOf(4, list.size)) { r ->
      Thread(r, "magis-vod-probe").apply { isDaemon = true }
    }
    val ecs = ExecutorCompletionService<Pair<Int, Long?>>(pool)
    val futures = ArrayList<Future<Pair<Int, Long?>>>()
    try {
      for (i in list.indices) {
        val index = i
        futures += ecs.submit(Callable { index to probe(list[index]) })
      }
      val failed = HashSet<Int>()
      val deadline = System.currentTimeMillis() + VOD_CDN_PROBE_MS
      var winner = -1
      while (true) {
        val left = deadline - System.currentTimeMillis()
        if (left <= 0L) break
        val future = ecs.poll(left, TimeUnit.MILLISECONDS) ?: break
        val result = try { future.get() } catch (_: Throwable) { continue }
        if (result.second != null && result.second!! >= 0L) {
          winner = result.first
          break
        }
        failed.add(result.first)
      }
      if (winner >= 0) {
        val good = list[winner]
        val goodBase = candidateBase(good)
        synchronized(lock) {
          // Limpia entradas viejas y recuerda qué bases fallaron en esta sonda.
          val it = vodBadBases.entries.iterator()
          while (it.hasNext()) {
            if (now - it.next().value >= VOD_CDN_GOOD_TTL_MS) it.remove()
          }
          vodBadBases.remove(goodBase)
          for (index in failed) {
            val badBase = candidateBase(list[index])
            if (badBase != goodBase) vodBadBases[badBase] = now
          }
          vodGoodBase = goodBase
          vodGoodAt = System.currentTimeMillis()
        }
        // El ganador primero; se omiten los espejos que ya fallaron durante la sonda.
        return listOf(good) + list.filterIndexed { index, _ -> index != winner && index !in failed }
      }
      return list
    } finally {
      for (f in futures) f.cancel(true)
      pool.shutdownNow()
    }
  }

  /** Resuelve la URL reproducible de una película/episodio del portal. */
  fun resolveVod(payload: JSONObject): JSONObject {
    val rawId = payload.optString("id", "").ifEmpty { payload.optString("contentId", "") }.trim()
    val contentId = rawId.removePrefix("portal_")
    if (contentId.isEmpty()) throw IllegalArgumentException("Falta contentId de Magis")
    val seriesContentId = payload.optString("seriesContentId", "").trim().removePrefix("portal_")
      .ifEmpty { episodeSeries[rawId] ?: episodeSeries[contentId] ?: "" }
    val play = api("v10/startPlayVOD", JSONObject()
      .put("contentId", contentId)
      .put("seriesContentId", seriesContentId)
      .put("startTime", 0).put("type", "1").put("columnId", 0).put("authType", ""))
    val ep = play.optJSONArray("episodeList")?.optJSONObject(0)
      ?: throw IllegalStateException("Magis no devolvió pistas de reproducción")
    val tracks = ArrayList<JSONObject>()
    val totalMovies = ep.optJSONArray("totalMovieList") ?: JSONArray()
    for (i in 0 until totalMovies.length()) {
      val movies = totalMovies.optJSONObject(i)?.optJSONArray("movieList") ?: continue
      for (j in 0 until movies.length()) {
        val m = movies.optJSONObject(j) ?: continue
        if (trim(m.opt("contentId")).isNotEmpty() && ((m.optJSONArray("licenseList")?.length() ?: 0) > 0)) tracks.add(m)
      }
    }
    if (tracks.isEmpty()) throw IllegalStateException("Magis no devolvió pistas de video")
    val ordered = tracks.sortedWith(compareByDescending<JSONObject> { trackHeight(it) }
      .thenBy { if (trim(it.opt("encodeFormat")).equals("h264", true)) 0 else 1 })
    val track = ordered[0]
    val license = trim(track.optJSONArray("licenseList")?.optJSONObject(0)?.opt("license"))
    if (license.isEmpty()) throw IllegalStateException("Magis no devolvió licencia de reproducción")
    val mediaCode = trim(track.opt("contentId"))
    val ext = if (trim(track.opt("videoFormat")).equals("ts", true)) "ts" else "mp4"
    val path = "/vod/${mediaCode}_media.$ext"
    val slbInfo = getSlbInfo()
    val cdns = vodCdns(slbInfo)
    if (cdns.isEmpty()) throw IllegalStateException("El portal no expuso CDN de VOD libre")
    val candidates = JSONArray()
    for (cdn in cdns) {
      for (base in cdn.bases) {
        candidates.put(JSONObject()
          .put("url", base + path)
          .put("headers", headerObj(license, cdn.auth)))
      }
    }
    val rankedCandidates = orderVodCandidates(candidates)
    val first = rankedCandidates[0]
    val backups = JSONArray()
    for (i in 1 until rankedCandidates.size) backups.put(rankedCandidates[i])
    return JSONObject()
      .put("ok", true)
      .put("url", first.getString("url"))
      .put("headers", first.getJSONObject("headers"))
      .put("backupUrls", backups)
      .put("isHls", false)
      .put("mime", if (ext == "ts") "video/mp2t" else "video/mp4")
      .put("title", trim(play.opt("name")).ifEmpty { payload.optString("name", "") })
      .put("source", "magis")
      .put("quality", trim(track.opt("quality")))
      .put("codec", trim(track.opt("encodeFormat")))
      .put("audio", trim(track.opt("audioInfo")))
      .put("duration", trim(ep.opt("duration")))
  }

  // ---------------------------------------------------------------------------
  // TV en vivo
  // ---------------------------------------------------------------------------
  /**
   * Columnas (categorías) de TV en vivo del portal. Se excluye la columna
   * genérica "ChannelList" (id 76182), que mezcla todos los canales sin
   * clasificar, para que la app muestre solo categorías reales.
   */
  fun liveCategories(): JSONArray {
    val res = api("getNextColumns", JSONObject()
      .put("columnCode", "masnew_live").put("pageNum", 1).put("pageSize", 200).put("version", ""))
    val rec = res.optJSONArray("recommendList") ?: JSONArray()
    val out = JSONArray()
    val seen = HashSet<String>()
    for (i in 0 until rec.length()) {
      val o = rec.optJSONObject(i) ?: continue
      val id = trim(o.opt("columnId"))
      if (id.isEmpty() || id == "76182") continue
      var name = trim(o.opt("name")).ifEmpty { trim(o.opt("alias")) }
      if (name.isEmpty() || name.equals("ChannelList", true)) continue
      if (name.startsWith("? ")) name = name.removePrefix("? ").trim()
      if (!seen.add(id)) continue
      out.put(JSONObject().put("id", id).put("name", name))
    }
    return out
  }

  fun liveChannels(payload: JSONObject): JSONObject {
    val size = Math.max(1, Math.min(100, payload.optInt("pageSize", payload.optInt("limit", 60))))
    val offset = Math.max(0, payload.optInt("offset", 0))
    val page = Math.max(1, if (payload.has("pageNum")) payload.optInt("pageNum", 1) else payload.optInt("page", offset / size + 1))
    val column = payload.optString("columnId", "").ifEmpty { "76182" }
    val res = api("v6/getLiveData", JSONObject()
      .put("columnId", column).put("dataVersion", "").put("pageSize", size)
      .put("pageNum", page).put("expireTimeStr", ""))
    val query = payload.optString("query", payload.optString("q", "")).trim().lowercase()
    val channels = JSONArray()
    val seen = HashSet<String>()
    val list = res.optJSONArray("channelList") ?: JSONArray()
    for (i in 0 until list.length()) {
      val c = list.optJSONObject(i) ?: continue
      val code = trim(c.opt("channelCode"))
      if (code.isEmpty() || !seen.add(code)) continue
      val name = trim(c.opt("name")).ifEmpty { trim(c.opt("alias")).ifEmpty { code } }
      if (query.isNotEmpty() && !name.lowercase().contains(query)) continue
      var logo = trim(c.opt("posterUrl"))
      if (logo.isEmpty()) logo = c.optJSONArray("posterList")?.optJSONObject(0)?.let { trim(it.opt("fileUrl")) } ?: ""
      val quality = trim(c.opt("quality"))
      val group = if (quality == "3" || name.contains("HD", true)) "Magis HD" else "Magis"
      channels.put(JSONObject()
        .put("id", "magis_$code")
        .put("channelCode", code)
        .put("name", name)
        .put("title", name)
        .put("logo", logo)
        .put("group", "Magis")
        .put("groups", JSONArray().put("Magis"))
        .put("category", group)
        .put("country", "LATAM")
        .put("url", "magis:$code")
        .put("streamUrl", "")
        .put("source", "magis")
        .put("uhd", quality == "3")
        .put("index", c.optInt("channelNumber", channels.length() + 1))
        .put("_search", "$name magis latam".lowercase()))
    }
    val categories = JSONArray().put(JSONObject().put("name", "Magis").put("count", channels.length()))
    val countries = JSONArray().put(JSONObject().put("code", "LATAM").put("count", channels.length()))
    return JSONObject()
      .put("ok", true)
      .put("channels", channels)
      .put("total", channels.length())
      .put("totalAll", channels.length())
      .put("hasMore", list.length() >= size)
      .put("categories", categories)
      .put("countries", countries)
      .put("source", "magis")
  }

  private fun signO3(token: String, startMoment: Long): String {
    val md = MessageDigest.getInstance("MD5")
    md.update("token=$token&sign2_method=sign_o3&instance=0&start_moment=$startMoment".toByteArray(Charsets.UTF_8))
    md.update(LIVE_SALT)
    return bytesToHex(md.digest())
  }

  private data class LiveCdn(val host: String, val authBase: String)

  private fun liveCdns(slbInfo: JSONObject): List<LiveCdn> {
    val list = slbInfo.optJSONArray("cdn_list") ?: return emptyList()
    val out = ArrayList<LiveCdn>()
    val seenHost = HashSet<String>()
    fun add(host: String, auth: String) {
      val h = bareHost(host)
      if (h.isEmpty() || auth.isEmpty() || !seenHost.add(h)) return
      out.add(LiveCdn(h, auth))
    }
    // 1) CDNs CFL
    for (i in 0 until list.length()) {
      val c = list.optJSONObject(i) ?: continue
      if (!trim(c.opt("tag")).equals("live", true)) continue
      val urls = c.optJSONArray("url_list") ?: continue
      for (j in 0 until urls.length()) {
        val u = urls.optJSONObject(j) ?: continue
        val auth = trim(u.opt("url"))
        if (auth.isEmpty()) continue
        if (trim(u.opt("sign_type")) == "cfl" || auth.contains("sign_type=cfl")) {
          add(trim(c.opt("main_addr")), auth)
          add(trim(c.opt("spared_addr")), auth)
        }
      }
    }
    // 2) CDNs con token en la URL
    for (i in 0 until list.length()) {
      val c = list.optJSONObject(i) ?: continue
      if (!trim(c.opt("tag")).equals("live", true)) continue
      val urls = c.optJSONArray("url_list") ?: continue
      for (j in 0 until urls.length()) {
        val u = urls.optJSONObject(j) ?: continue
        val auth = trim(u.opt("url"))
        if (auth.contains("token=")) {
          add(trim(c.opt("main_addr")), auth)
          add(trim(c.opt("spared_addr")), auth)
        }
      }
    }
    return out
  }

  /** Resuelve un canal en vivo del portal a un HLS con cabeceras firmadas. */
  fun resolveLive(channelCodeRaw: String): JSONObject {
    val code = channelCodeRaw.trim().removePrefix("magis:")
    if (code.isEmpty()) throw IllegalArgumentException("Falta channelCode de Magis")
    val play = api("v4/startPlayLive", JSONObject().put("channelCode", code).put("type", "1"))
    val addresses = play.optJSONArray("liveAddressList") ?: JSONArray()
    var chosen: JSONObject? = null
    for (i in 0 until addresses.length()) {
      val a = addresses.optJSONObject(i) ?: continue
      if (trim(a.opt("playCode")).isNotEmpty() && trim(a.opt("license")).isNotEmpty()) { chosen = a; break }
    }
    if (chosen == null && addresses.length() > 0) chosen = addresses.optJSONObject(0)
    if (chosen == null || trim(chosen.opt("license")).isEmpty()) throw IllegalStateException("El portal no devolvió licencia para el canal")
    val playCode = trim(chosen.opt("playCode")).ifEmpty { code }
    val license = trim(chosen.opt("license"))
    val slbInfo = getSlbInfo()
    val cdns = liveCdns(slbInfo)
    if (cdns.isEmpty()) throw IllegalStateException("El portal no expuso CDN de vivo")
    val now = System.currentTimeMillis() / 1000
    val candidates = ArrayList<JSONObject>()
    for (cdn in cdns) {
      val token = Regex("token=([0-9a-fA-F]{32})").find(cdn.authBase)?.groupValues?.get(1) ?: ""
      val sig = signO3(token, now)
      val auth = cdn.authBase + "&sign2_method=sign_o3&instance=0&start_moment=$now&sign2=$sig"
      val url = "http://${cdn.host}/live/$playCode.m3u8"
      candidates.add(JSONObject().put("url", url).put("headers", JSONObject()
        .put("Content-Auth", auth)
        .put("Content-License", license)
        .put("User-Agent", UA_CDN)
        .put("App", APP_ID)
        .put("App-Version", LIVE_APP_VERSION)
        .put("X-Buffer", "0")))
    }
    val first = candidates[0]
    val backups = JSONArray()
    for (i in 1 until candidates.size) backups.put(candidates[i])
    return JSONObject()
      .put("ok", true)
      .put("url", first.getString("url"))
      .put("headers", first.getJSONObject("headers"))
      .put("backupUrls", backups)
      .put("isHls", true)
      .put("mime", "application/x-mpegURL")
      .put("title", trim(play.opt("name")).ifEmpty { code })
      .put("name", trim(play.opt("name")).ifEmpty { code })
      .put("source", "magis")
  }

  /** Estado de la sesión/semillas para diagnóstico. Nunca expone tokens completos. */
  fun status(): JSONObject = synchronized(lock) {
    val s = session
    JSONObject()
      .put("ok", true)
      .put("sessionReady", s != null && System.currentTimeMillis() - s.at < SESSION_MAX_AGE_MS)
      .put("usingSeed", s?.seed != null)
      .put("userId", s?.userId ?: "")
      .put("tokenTail", s?.userToken?.takeLast(6) ?: "")
      .put("seedsTotal", seeds.size)
      .put("seedsUsable", usableSeedLocked() != null)
      .put("seedsDead", deadSeeds.size)
      .put("seedsNeedRefresh", seedsNeedRefresh)
      .put("host", activeHosts().getOrNull(hostIndex) ?: activeHosts().first())
  }

  /**
   * Olvida la sesión y las semillas (también la caché en disco) para que el
   * siguiente intento parta de un feed limpio. El usuario puede reintentar
   * desde Ajustes sin borrar los datos de la app.
   */
  fun reset() {
    synchronized(lock) {
      session = null
      deadSeeds.clear()
      seeds = mutableListOf()
      seedsAt = 0L
      seedsLoaded = false
      seedsNeedRefresh = true
      lastSeedFetchFailAt = 0L
      slb = null
      slbAt = 0L
      vodGoodBase = ""
      vodGoodAt = 0L
      vodBadBases.clear()
      episodeSeries.clear()
      searchCache.clear()
      hostIndex = 0
    }
    try {
      Store.saveCachedMagisSeeds("")
    } catch (_: Throwable) {
    }
  }
}
