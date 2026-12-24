package com.example.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.network.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class UpdateException(message: String) : Exception(message)

/**
 * Comprueba, descarga, verifica e instala el APK más reciente publicado en
 * GitHub. Todo el trabajo de red y disco ocurre fuera del hilo principal.
 */
class UpdateManager(context: Context) {

    private val appContext: Context = context.applicationContext

    val currentVersionName: String = BuildConfig.VERSION_NAME
    val currentVersionCode: Int = BuildConfig.VERSION_CODE

    /**
     * Cliente propio para descargar el APK: `HttpClients.api` corta a los 35 s
     * y un APK de ~12 MB no cabe en ese límite en conexiones lentas. Comparte
     * el pool de conexiones y el DNS IPv4-first del cliente común.
     */
    private val downloadClient: OkHttpClient by lazy {
        HttpClients.api.newBuilder()
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val updatesDir: File
        get() = File(appContext.cacheDir, DIR_NAME)

    val readyApk: File
        get() = File(updatesDir, APK_NAME)

    /** Borra descargas a medias de intentos anteriores sin tocar un APK ya verificado. */
    fun cleanupPartialDownloads() {
        runCatching {
            val dir = updatesDir
            if (!dir.exists()) return
            dir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".part") || file.name != APK_NAME) file.delete()
            }
        }
    }

    suspend fun check(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val manifest = fetchText(UpdateLogic.MANIFEST_URL)
        if (manifest != null) {
            val info = UpdateLogic.parseManifest(manifest)
            if (info != null) {
                return@withContext if (isNewer(info)) {
                    UpdateCheckResult.Available(info)
                } else {
                    UpdateCheckResult.UpToDate
                }
            }
        }

        // Respaldo: GitHub Releases. Si el manifiesto no existe todavía o está
        // corrupto, la última release con APK y digest SHA-256 sigue sirviendo.
        val release = fetchText(UpdateLogic.RELEASES_API_URL)
        if (release != null) {
            val info = UpdateLogic.parseRelease(release)
            if (info != null) {
                return@withContext if (isNewer(info)) {
                    UpdateCheckResult.Available(info)
                } else {
                    UpdateCheckResult.UpToDate
                }
            }
        }
        UpdateCheckResult.Error(
            "No se pudo consultar GitHub. Revisa la conexión e inténtalo de nuevo."
        )
    }

    private fun isNewer(info: UpdateInfo): Boolean = UpdateLogic.isNewer(
        candidateName = info.versionName,
        candidateCode = info.versionCode,
        currentName = currentVersionName,
        currentCode = currentVersionCode
    )

    private fun fetchText(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", USER_AGENT)
                .build()
            HttpClients.api.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                if (body.length > 512 * 1024) null else body
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Descarga el APK con progreso, comprueba SHA-256 y tamaño y solo entonces
     * lo deja listo en caché para instalar. Lanza [UpdateException] con un
     * mensaje para el usuario si algo falla.
     */
    suspend fun download(info: UpdateInfo, onProgress: (Long, Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (info.apkUrl.isBlank()) {
                throw UpdateException("La actualización publicada no tiene un APK válido.")
            }
            val dir = updatesDir
            if (!dir.exists() && !dir.mkdirs()) {
                throw UpdateException("No hay espacio para guardar la actualización.")
            }
            cleanupPartialDownloads()
            val part = File(dir, PART_NAME)
            val target = readyApk
            part.delete()

            try {
                val request = Request.Builder()
                    .url(info.apkUrl)
                    .header("User-Agent", USER_AGENT)
                    .build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw UpdateException("GitHub respondió ${response.code} al descargar el APK.")
                    }
                    val body = response.body ?: throw UpdateException("La descarga llegó vacía.")
                    val total = body.contentLength().takeIf { it > 0L } ?: info.sizeBytes
                    val digest = MessageDigest.getInstance("SHA-256")
                    var read = 0L
                    var lastReportAt = 0L
                    body.byteStream().use { input ->
                        part.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                read += count
                                val now = System.nanoTime() / 1_000_000L
                                if (now - lastReportAt >= 150L) {
                                    lastReportAt = now
                                    onProgress(read, total)
                                }
                            }
                        }
                    }
                    onProgress(read, total)

                    val actualSha = digest.digest().toHex()
                    if (info.sha256.isNotBlank() && !actualSha.equals(info.sha256, ignoreCase = true)) {
                        throw UpdateException(
                            "El APK descargado no coincide con la huella SHA-256 publicada."
                        )
                    }
                    if (info.sizeBytes > 0L && read != info.sizeBytes) {
                        throw UpdateException(
                            "La descarga se cortó (${read} de ${info.sizeBytes} bytes). Inténtalo de nuevo."
                        )
                    }
                    if (read < 64 * 1024) {
                        throw UpdateException("El archivo descargado no parece un APK válido.")
                    }
                    target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    target
                }
            } catch (e: UpdateException) {
                part.delete()
                throw e
            } catch (_: IOException) {
                part.delete()
                throw UpdateException(
                    "No se pudo descargar la actualización. Revisa la conexión e inténtalo de nuevo."
                )
            } catch (e: Throwable) {
                part.delete()
                throw e
            }
        }

    /** Android 8+ exige permiso explícito para instalar APKs desde esta app. */
    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            appContext.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Lanza el instalador del sistema con permiso de lectura temporal sobre el APK. */
    fun installApk(file: File): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        return try {
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (byte in this) {
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    private companion object {
        const val DIR_NAME = "updates"
        const val APK_NAME = "blooders-tv-update.apk"
        const val PART_NAME = "blooders-tv-update.apk.part"
        const val APK_MIME = "application/vnd.android.package-archive"
        const val USER_AGENT = "BloodersTvII-UpdateChecker"
        const val HEX = "0123456789abcdef"
    }
}
