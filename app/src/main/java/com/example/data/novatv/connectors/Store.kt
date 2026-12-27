package com.example.data.novatv.connectors

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Almacenamiento local de NovaTV (sin tocar el repo original). */
object Store {
  private const val PREF = "novatv_settings"
  private lateinit var prefs: SharedPreferences

  fun init(context: Context) {
    prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
  }

  private fun get(key: String, def: String = ""): String =
    try { prefs.getString(key, def) ?: def } catch (_: Throwable) { def }
  private fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }

  /** Costura para pruebas JVM (no se usa en la app). */
  @Volatile var sourcesOverride: JSONArray? = null
  @Volatile var activeIdOverride: String? = null

  fun sources(): JSONArray = sourcesOverride ?: try { JSONArray(get("sources", "[]")) } catch (_: Throwable) { JSONArray() }
  fun saveSources(value: JSONArray) = put("sources", value.toString())

  fun favorites(): JSONArray = try { JSONArray(get("favorites", "[]")) } catch (_: Throwable) { JSONArray() }
  fun saveFavorites(value: JSONArray) = put("favorites", value.toString())

  fun activeId(): String = activeIdOverride ?: get("active_source_id", "")
  fun setActiveId(id: String) = put("active_source_id", id)

  fun settings(): JSONObject = try { JSONObject(get("settings", "{}")) } catch (_: Throwable) { JSONObject() }
  fun saveSettings(value: JSONObject) = put("settings", value.toString())

  fun profile(): JSONObject = try { JSONObject(get("profile", "{}")) } catch (_: Throwable) { JSONObject() }
  fun saveProfile(value: JSONObject) = put("profile", value.toString())

  fun addonSources(): JSONArray = try { JSONArray(get("addons", "[]")) } catch (_: Throwable) { JSONArray() }
  fun saveAddonSources(value: JSONArray) = put("addons", value.toString())

  /** Últimas semillas válidas de Magis descargadas (evita esperar la red al abrir la app). */
  fun cachedMagisSeeds(): String = get("magis_seeds", "")
  fun saveCachedMagisSeeds(value: String) = put("magis_seeds", value)
}
