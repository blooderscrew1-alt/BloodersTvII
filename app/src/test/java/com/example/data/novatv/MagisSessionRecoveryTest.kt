package com.example.data.novatv

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.novatv.connectors.MagisConnector
import com.example.data.novatv.connectors.Store
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Regresión del error «aaa100027 登录已过期，请重新登录!» de Magis:
 * la caché de semillas en disco se quedaba llena de semillas caducadas y el
 * error no se iba hasta borrar los datos de la app. El portal se simula con un
 * HttpServer local que entiende el mismo protocolo cifrado (3DES-ECB).
 */
@RunWith(RobolectricTestRunner::class)
class MagisSessionRecoveryTest {

    private lateinit var server: HttpServer
    private lateinit var executor: ExecutorService
    private lateinit var baseUrl: String

    /** Respuesta literal de `/seeds.json` (se cambia entre llamadas). */
    @Volatile private var feedBody: String = "{\"seeds\":[]}"

    private val expiredUsers: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    /** Semillas que el portal rechaza porque otro dispositivo ya inició sesión con ellas. */
    private val otherDeviceUsers: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val feedHits = AtomicInteger()
    private val authFailures = AtomicInteger()
    private val activationHits = AtomicInteger()
    /** A partir de este intento, `v3/snToken` sí activa una sesión propia (0 = nunca). */
    @Volatile private var activationFromAttempt: Int = Int.MAX_VALUE

    private val keySpec = SecretKeySpec(
        hexToBytes("db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b"), "DESede"
    )

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Novatv.init(app)
        Store.saveCachedMagisSeeds("")
        MagisConnector.resetForTests()

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.createContext("/seeds.json") { ex ->
            feedHits.incrementAndGet()
            respond(ex, feedBody)
        }
        server.createContext("/api/portalCore/") { ex -> handlePortal(ex) }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        MagisConnector.hostsOverride = listOf(baseUrl)
        MagisConnector.seedsUrlOverride = "$baseUrl/seeds.json"
    }

    @After
    fun tearDown() {
        MagisConnector.hostsOverride = null
        MagisConnector.seedsUrlOverride = null
        MagisConnector.resetForTests()
        Store.saveCachedMagisSeeds("")
        server.stop(0)
        executor.shutdownNow()
    }

    // ------------------------------------------------------------------ portal falso

    private fun handlePortal(ex: HttpExchange) {
        val method = ex.requestURI.path.substringAfter("/api/portalCore/")
        val request = try {
            val raw = ex.requestBody.readBytes().toString(Charsets.UTF_8).trim()
            decryptRequest(raw)
        } catch (e: Throwable) {
            respond(ex, JSONObject().put("returnCode", "badRequest").put("errorMessage", e.message ?: "").toString())
            return
        }
        val userId = request.optString("userId")
        val response = when {
            method == "v3/snToken" -> {
                val n = activationHits.incrementAndGet()
                if (n >= activationFromAttempt) {
                    JSONObject().put("returnCode", "0").put("data", JSONObject().put("snToken", "sn-token-real"))
                } else {
                    // El portal no activa este dispositivo: el conector debe caer a semillas.
                    JSONObject().put("returnCode", "0").put("data", JSONObject())
                }
            }
            method == "v8/active" -> JSONObject().put("returnCode", "0").put(
                "data",
                JSONObject().put("userId", "real-user").put("userToken", "real-token").put("sn", "real-sn")
            )
            expiredUsers.contains(userId) -> {
                authFailures.incrementAndGet()
                // Mismo código y texto que devuelve el portal real.
                JSONObject().put("returnCode", "aaa100027").put("errorMessage", "登录已过期，请重新登录!")
            }
            otherDeviceUsers.contains(userId) -> {
                authFailures.incrementAndGet()
                // Texto literal del portal cuando la semilla se usa en otro dispositivo.
                JSONObject().put("returnCode", "aaa100083").put("errorMessage", "您的账号已经在其他设备登录")
            }
            else -> {
                val data = when (method) {
                    "v6/getLiveData" -> JSONObject().put(
                        "channelList",
                        JSONArray().put(JSONObject().put("channelCode", "c1").put("name", "Canal 1").put("quality", "1"))
                    )
                    "getNextColumns" -> JSONObject().put(
                        "recommendList",
                        JSONArray().put(JSONObject().put("columnId", "1").put("name", "Noticias"))
                    )
                    else -> JSONObject()
                }
                JSONObject().put("returnCode", "0").put("data", data)
            }
        }
        respond(ex, response.toString())
    }

    private fun respond(ex: HttpExchange, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private fun decryptRequest(hex: String): JSONObject {
        val b64 = String(hexToBytes(hex), Charsets.US_ASCII)
        val raw = Base64.getDecoder().decode(b64.trim())
        val cipher = Cipher.getInstance("DESede/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, keySpec)
        return JSONObject(String(cipher.doFinal(raw), Charsets.UTF_8))
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0)
        return ByteArray(clean.length / 2) { i ->
            ((Character.digit(clean[i * 2], 16) shl 4) or Character.digit(clean[i * 2 + 1], 16)).toByte()
        }
    }

    // ------------------------------------------------------------------ utilidades de prueba

    private fun nowSec(): Long = System.currentTimeMillis() / 1000

    private fun seedJson(prefix: String, exp: Long = nowSec() + 3 * 60 * 60): JSONObject =
        JSONObject()
            .put("userId", "$prefix-user")
            .put("userToken", "$prefix-token")
            .put("sn", "$prefix-sn")
            .put("exp", exp)

    private fun feed(vararg prefixes: String) {
        val arr = JSONArray()
        for (p in prefixes) arr.put(seedJson(p))
        feedBody = JSONObject().put("seeds", arr).toString()
    }

    private fun liveChannels(): JSONObject =
        MagisConnector.liveChannels(JSONObject().put("columnId", "1").put("pageSize", 10))

    // ------------------------------------------------------------------ pruebas

    @Test
    fun cachedExpiredSeedsDoNotBlockMagisAnymore() {
        // Caché que dejó una ejecución anterior: 12 semillas que el portal ya
        // considera caducadas (más de las 4 que agota un solo intento de api()).
        val cached = JSONArray()
        for (i in 0 until 12) {
            val prefix = "vieja$i"
            expiredUsers.add("$prefix-user")
            cached.put(seedJson(prefix))
        }
        Store.saveCachedMagisSeeds(JSONObject().put("seeds", cached).toString())
        // Reinicio: la memoria está vacía, solo queda la caché en disco.
        MagisConnector.resetForTests()
        feed("fresca")

        val res = liveChannels()

        assertEquals(1, res.getJSONArray("channels").length())
        assertEquals("el primer intento debe renovar el feed al caducar la sesión", 1, feedHits.get())
        assertEquals(1, authFailures.get())

        // La caché en disco ya no contiene las semillas muertas.
        val saved = Store.cachedMagisSeeds()
        assertFalse(saved.contains("vieja"))
        assertTrue(saved.contains("fresca-user"))

        // Un reinicio posterior reutiliza la semilla fresca guardada, sin red.
        MagisConnector.resetForTests()
        val again = liveChannels()
        assertEquals(1, again.getJSONArray("channels").length())
        assertEquals(1, feedHits.get())
    }

    @Test
    fun sessionThatExpiresWhileRunningRefreshesTheFeed() {
        feed("primera", "segunda")
        val first = liveChannels()
        assertEquals(1, first.getJSONArray("channels").length())
        assertEquals(1, feedHits.get())

        // El portal invalida las semillas que teníamos y publica una nueva.
        expiredUsers.add("primera-user")
        expiredUsers.add("segunda-user")
        feed("renovada")

        val second = liveChannels()

        assertEquals(1, second.getJSONArray("channels").length())
        assertEquals("debe pedir semillas nuevas en cuanto caduca la sesión", 2, feedHits.get())
        val saved = Store.cachedMagisSeeds()
        assertFalse(saved.contains("primera-user"))
        assertFalse(saved.contains("segunda-user"))
        assertTrue(saved.contains("renovada-user"))
    }

    /**
     * Regresión de la captura («aaa100083 您的账号已经在其他设备登录»):
     * la semilla prestada muere, pero el dispositivo sí puede activar una
     * sesión propia. El conector debe reconocer el código (no trae palabras
     * clave de login), descartar la semilla y pasar a la activación real en
     * vez de mostrar «Error de fuente».
     */
    @Test
    fun seedLoggedInOnAnotherDeviceFallsBackToRealActivation() {
        otherDeviceUsers.add("prestada-user")
        feed("prestada")
        // El primer intento de activación falla; a partir del segundo funciona.
        activationFromAttempt = 2

        val res = liveChannels()

        assertEquals(1, res.getJSONArray("channels").length())
        assertEquals("prueba la semilla y luego la activación real", 2, activationHits.get())
        assertEquals(1, authFailures.get())
        assertEquals("real-user", MagisConnector.status().getString("userId"))
        assertFalse(MagisConnector.status().getBoolean("usingSeed"))
        assertFalse(Store.cachedMagisSeeds().contains("prestada-user"))
    }
}
