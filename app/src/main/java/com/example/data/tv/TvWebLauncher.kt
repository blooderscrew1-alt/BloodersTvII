package com.example.data.tv

import android.content.Context
import android.content.Intent
import com.example.data.unlimplay.UnlimplayHistoryItem
import com.example.data.unlimplay.UnlimplayRepository
import com.example.data.unlimplay.UnlimplayType
import com.example.data.vimeus.VimeusHistoryItem
import com.example.data.vimeus.VimeusRepository
import com.example.data.vimeus.VimeusType
import com.example.webplayer.PlayerWebActivity

/**
 * Rebuilds the provider's embed player from a launcher web card.
 *
 * Launcher cards deep-link with an id such as
 * `web:vimeus:movie:550` or `web:unlimplay:series:1399`. The history entry is
 * the source of truth for the title/poster, and the embed URL is rebuilt with
 * the current provider configuration.
 */
object TvWebLauncher {

    fun buildIntent(
        context: Context,
        rawId: String,
        vimeusHistory: List<VimeusHistoryItem>,
        unlimplayHistory: List<UnlimplayHistoryItem>
    ): Intent? {
        if (!rawId.startsWith(TvWebHistory.ID_PREFIX)) return null
        val parts = rawId.split(":")
        if (parts.size < 4) return null
        val provider = parts[1]
        val type = parts[2]
        val mediaId = parts.drop(3).joinToString(":")
        if (mediaId.isBlank()) return null

        return when (provider) {
            "vimeus" -> {
                val entry = vimeusHistory.firstOrNull {
                    it.id == mediaId && it.type.apiValue == type
                } ?: return null
                val media = entry.toMedia()
                val url = media.apiEmbedUrl?.takeIf { it.startsWith("http") }
                    ?: VimeusRepository(context).embedUrl(media)
                webPlayerIntent(
                    context = context,
                    url = url,
                    title = entry.title,
                    isSeries = entry.type != VimeusType.MOVIE,
                    referer = "https://vimeus.net/",
                    disableBuiltinAdblock = true
                )
            }
            "unlimplay" -> {
                val numericId = mediaId.toLongOrNull() ?: return null
                val entry = unlimplayHistory.firstOrNull {
                    it.id == numericId && it.type.path == type
                } ?: return null
                val media = entry.toMedia()
                webPlayerIntent(
                    context = context,
                    url = UnlimplayRepository(context).embedUrl(media),
                    title = entry.title,
                    isSeries = entry.type != UnlimplayType.MOVIE,
                    referer = "https://unlimplay.com/",
                    disableBuiltinAdblock = false
                )
            }
            else -> null
        }
    }

    private fun webPlayerIntent(
        context: Context,
        url: String,
        title: String,
        isSeries: Boolean,
        referer: String,
        disableBuiltinAdblock: Boolean
    ): Intent = Intent(context, PlayerWebActivity::class.java).apply {
        putExtra(PlayerWebActivity.EXTRA_URL, url)
        putExtra(PlayerWebActivity.EXTRA_TITLE, title)
        putExtra(PlayerWebActivity.EXTRA_REFERER, referer)
        putExtra(PlayerWebActivity.EXTRA_IS_SERIES, isSeries)
        putExtra(PlayerWebActivity.EXTRA_USE_IFRAME, true)
        if (disableBuiltinAdblock) {
            putExtra(PlayerWebActivity.EXTRA_DISABLE_BUILTIN_ADBLOCK, true)
        }
    }
}
