package com.example.data.novatv

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Preferencias de los conectores NovaTV portados a BloodersTvII.
 *
 * El interruptor general de NovaTV (TV / VOD) vive en IptvRepository
 * (`videoSources`, id "novatv") para que la UI reaccione igual que con el
 * resto de proveedores; aquí se guardan los interruptores propios de NovaTV:
 *  - contenido VOD (películas y series),
 *  - contenido de TV en vivo,
 *  - conectores individuales (Magis, MovieZone, Xtream, Addons...).
 */
class NovatvConfigStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun bump() {
        _version.value = _version.value + 1
    }

    /** Interruptor propio de contenido VOD (películas / series). */
    fun isVodEnabled(): Boolean = prefs.getBoolean(KEY_VOD, true)

    fun setVodEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOD, enabled).apply()
        bump()
    }

    /** Interruptor propio de TV en vivo de NovaTV. */
    fun isTvEnabled(): Boolean = prefs.getBoolean(KEY_TV, true)

    fun setTvEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TV, enabled).apply()
        bump()
    }

    fun isConnectorEnabled(id: String): Boolean = prefs.getBoolean("conn_$id", true)

    fun setConnectorEnabled(id: String, enabled: Boolean) {
        prefs.edit().putBoolean("conn_$id", enabled).apply()
        bump()
    }

    fun connectors(): Map<String, Boolean> =
        CONNECTORS.associate { (id, _) -> id to isConnectorEnabled(id) }

    fun connectorsJson(): JSONObject {
        val out = JSONObject()
        for ((id, enabled) in connectors()) out.put(id, enabled)
        return out
    }

    companion object {
        private const val PREFS_NAME = "blooders_novatv_prefs"
        private const val KEY_VOD = "novatv_vod_enabled"
        private const val KEY_TV = "novatv_tv_enabled"

        /** Ids usados por ConnectorHub.isEnabled + los de TV en vivo. */
        val CONNECTORS: List<Pair<String, String>> = listOf(
            "magis" to "Magis (portal en vivo)",
            "bundled" to "Catálogo empaquetado",
            "moviezone" to "MovieZone",
            "archive" to "Internet Archive (Videoteca)",
            "xtream" to "Servidores Xtream",
            "api" to "API / JSON propio",
            "addon" to "Addons de Stremio",
            "iptv" to "TV Mundial (IPTV-Org + Free-TV)",
            "tvplus" to "TvPlus (deportes)",
            "radio" to "Radio"
        )

        fun labelFor(id: String): String =
            CONNECTORS.firstOrNull { it.first == id }?.second ?: id
    }
}
