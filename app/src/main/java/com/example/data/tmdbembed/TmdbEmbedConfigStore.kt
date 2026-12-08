package com.example.data.tmdbembed

import android.content.Context

/**
 * Per-provider playback preference for the TMDB-id embed sources.
 *
 * The three sources share the same embed URLs but not the same player, so the
 * choice (embed inside the WebView vs. direct/native playback) is stored per
 * source id. Embed is the default because it is what these providers were
 * already using before this setting existed.
 */
class TmdbEmbedConfigStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun playerMode(sourceId: String): String {
        val stored = prefs.getString(keyFor(sourceId), null)
        return if (stored == PLAYER_MODE_NATIVE) PLAYER_MODE_NATIVE else PLAYER_MODE_EMBED
    }

    fun savePlayerMode(sourceId: String, mode: String) {
        val clean = if (mode == PLAYER_MODE_NATIVE) {
            PLAYER_MODE_NATIVE
        } else {
            PLAYER_MODE_EMBED
        }
        prefs.edit().putString(keyFor(sourceId), clean).apply()
    }

    private fun keyFor(sourceId: String): String = "player_mode_$sourceId"

    companion object {
        private const val PREFS_NAME = "tmdb_embed_config"

        const val PLAYER_MODE_NATIVE = "native"
        const val PLAYER_MODE_EMBED = "embed"
    }
}
