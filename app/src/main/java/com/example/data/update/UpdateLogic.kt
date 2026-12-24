package com.example.data.update

import org.json.JSONObject

/** Datos de una versión publicada en GitHub. */
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val notes: String
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Lógica pura del actualizador: se puede probar en la JVM sin red ni Android.
 *
 * Fuentes de verdad (en orden):
 *  1. `dist/update.json` del repositorio: lo genera el script de publicación y
 *     contiene versión, URL del APK, tamaño y SHA-256.
 *  2. GitHub Releases (`/releases/latest`) como respaldo, usando el asset
 *     `.apk` y su digest SHA-256 publicado por GitHub.
 */
object UpdateLogic {

    const val GITHUB_OWNER = "blooderscrew1-alt"
    const val GITHUB_REPO = "BloodersTvII"
    const val GITHUB_BRANCH = "main"

    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/$GITHUB_BRANCH/dist/update.json"
    const val RELEASES_API_URL =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    private const val RAW_BASE =
        "https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/$GITHUB_BRANCH/"
    private const val WEB_BASE =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/blob/$GITHUB_BRANCH/"

    /** Convierte una URL relativa o de `blob` de GitHub en una URL descargable. */
    fun resolveApkUrl(raw: String): String {
        val value = raw.trim()
        if (value.isBlank()) return ""
        if (value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)
        ) {
            return if (value.startsWith(WEB_BASE, ignoreCase = true)) {
                RAW_BASE + value.substring(WEB_BASE.length)
            } else {
                value
            }
        }
        return RAW_BASE + value.trimStart('/')
    }

    /** Lee el manifiesto `dist/update.json`. Devuelve null si falta algún dato obligatorio. */
    fun parseManifest(json: String): UpdateInfo? {
        return try {
            val obj = JSONObject(json)
            val code = obj.optLong("versionCode", 0L)
            val name = obj.optString("versionName").trim()
            val url = resolveApkUrl(obj.optString("apkUrl"))
            val sha = normalizeSha256(obj.optString("sha256"))
            if (name.isBlank() || url.isBlank() || sha.length != 64) return null
            UpdateInfo(
                versionCode = code,
                versionName = name.removePrefix("v").removePrefix("V"),
                apkUrl = url,
                sha256 = sha,
                sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                notes = obj.optString("notes").trim()
            )
        } catch (_: Throwable) {
            null
        }
    }

    /** Lee la respuesta de `repos/{owner}/{repo}/releases/latest`. */
    fun parseRelease(json: String): UpdateInfo? {
        return try {
            val obj = JSONObject(json)
            val tag = obj.optString("tag_name").trim().removePrefix("v").removePrefix("V")
            if (tag.isBlank()) return null
            val assets = obj.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val assetName = asset.optString("name").trim()
                if (!assetName.endsWith(".apk", ignoreCase = true)) continue
                val url = resolveApkUrl(asset.optString("browser_download_url"))
                val sha = normalizeSha256(asset.optString("digest"))
                if (url.isBlank() || sha.length != 64) continue
                return UpdateInfo(
                    versionCode = 0L,
                    versionName = tag,
                    apkUrl = url,
                    sha256 = sha,
                    sizeBytes = asset.optLong("size", 0L).coerceAtLeast(0L),
                    notes = obj.optString("body").trim()
                )
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    fun normalizeSha256(raw: String): String =
        raw.trim().removePrefix("sha256:").removePrefix("SHA256:").trim().lowercase()

    /**
     * Compara nombres de versión por componentes numéricos ("3.30" &gt; "3.9").
     * Si son iguales decide el `versionCode`.
     */
    fun isNewer(
        candidateName: String,
        candidateCode: Long,
        currentName: String,
        currentCode: Int
    ): Boolean {
        val byName = compareVersionNames(candidateName, currentName)
        if (byName != 0) return byName > 0
        return candidateCode > currentCode.toLong()
    }

    fun compareVersionNames(a: String, b: String): Int {
        val left = versionParts(a)
        val right = versionParts(b)
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val l = left.getOrElse(i) { 0L }
            val r = right.getOrElse(i) { 0L }
            if (l != r) return if (l > r) 1 else -1
        }
        return 0
    }

    private fun versionParts(value: String): List<Long> {
        val cleaned = value.trim().removePrefix("v").removePrefix("V")
        return Regex("\\d+").findAll(cleaned).map { it.value.toLongOrNull() ?: 0L }.toList()
    }
}
