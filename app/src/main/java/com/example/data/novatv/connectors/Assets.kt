package com.example.data.novatv.connectors

import android.content.res.AssetManager
import java.io.BufferedReader
import java.io.InputStreamReader

/** Acceso centralizado a los assets del proyecto (catálogos incluidos). */
object Assets {
  private lateinit var manager: AssetManager
  fun init(m: AssetManager) { manager = m }

  /** Permite sustituir la lectura de assets en pruebas JVM (no se usa en la app). */
  @Volatile var textOverride: ((String) -> String)? = null
  @Volatile var listOverride: ((String) -> List<String>)? = null

  fun text(path: String): String {
    try {
      val override = textOverride
      if (override != null) return override(path)
      manager.open(path).use { stream ->
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
          return reader.readLines().joinToString("\n")
        }
      }
    } catch (e: Throwable) {
      throw IllegalStateException("No se pudo leer asset $path: ${e.message}")
    }
  }

  fun list(path: String): List<String> = try {
    val override = listOverride
    if (override != null) override(path) else manager.list(path)?.toList() ?: emptyList()
  } catch (_: Throwable) { emptyList() }

  /** Parte un archivo JS del tipo window.NOMBRE={...}; devolviendo el JSONObject. */
  fun jsonFromJs(path: String, prefix: String): org.json.JSONObject {
    var raw = text(path).trim()
    if (raw.startsWith(prefix)) raw = raw.removePrefix(prefix)
    raw = raw.trim().trimEnd(';').trim()
    return org.json.JSONObject(raw)
  }
}
