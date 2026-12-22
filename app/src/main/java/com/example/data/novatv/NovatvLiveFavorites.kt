package com.example.data.novatv

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Canal de TV de Magis/TvPlus/TV Mundial/etc. marcado como favorito. */
data class NovatvLiveFavorite(
    val itemId: String,
    val category: String,
    val channel: NovatvChannel
)

/**
 * Guarda los canales favoritos de las fuentes de TV en vivo de Magis/NovaTV
 * (Magis, TvPlus, TV Mundial, Addons, Xtream/M3U propios) para que aparezcan
 * en la tarjeta "Favoritos" igual que los de las listas IPTV.
 */
class NovatvLiveFavorites private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _favorites = MutableStateFlow(load())
    val favorites: StateFlow<List<NovatvLiveFavorite>> = _favorites.asStateFlow()

    private fun load(): List<NovatvLiveFavorite> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        val out = ArrayList<NovatvLiveFavorite>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val itemId = o.optString("itemId")
                val name = o.optString("name")
                if (itemId.isEmpty() || name.isEmpty()) continue
                out.add(
                    NovatvLiveFavorite(
                        itemId = itemId,
                        category = o.optString("category"),
                        channel = NovatvChannel(
                            id = o.optString("id"),
                            name = name,
                            logo = o.optString("logo"),
                            group = o.optString("group"),
                            url = o.optString("url"),
                            source = o.optString("source"),
                            raw = o.optString("raw", "{}")
                        )
                    )
                )
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun persist(list: List<NovatvLiveFavorite>) {
        val arr = JSONArray()
        for (f in list) {
            val c = f.channel
            arr.put(
                JSONObject()
                    .put("itemId", f.itemId)
                    .put("category", f.category)
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("logo", c.logo)
                    .put("group", c.group)
                    .put("url", c.url)
                    .put("source", c.source)
                    .put("raw", c.raw)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun contains(itemId: String): Boolean = _favorites.value.any { it.itemId == itemId }

    fun add(itemId: String, category: String, channel: NovatvChannel) {
        if (itemId.isBlank() || contains(itemId)) return
        val next = _favorites.value.filterNot { it.itemId == itemId } +
            NovatvLiveFavorite(itemId = itemId, category = category, channel = channel)
        _favorites.value = next
        persist(next)
    }

    fun remove(itemId: String) {
        val next = _favorites.value.filterNot { it.itemId == itemId }
        if (next.size == _favorites.value.size) return
        _favorites.value = next
        persist(next)
    }

    fun toggle(itemId: String, category: String, channel: NovatvChannel) {
        if (contains(itemId)) remove(itemId) else add(itemId, category, channel)
    }

    companion object {
        private const val PREFS_NAME = "blooders_novatv_live_favs"
        private const val KEY = "live_favorites_json"

        @Volatile
        private var instance: NovatvLiveFavorites? = null

        fun get(context: Context): NovatvLiveFavorites {
            val current = instance
            if (current != null) return current
            synchronized(this) {
                val again = instance
                if (again != null) return again
                val created = NovatvLiveFavorites(context.applicationContext)
                instance = created
                return created
            }
        }
    }
}
