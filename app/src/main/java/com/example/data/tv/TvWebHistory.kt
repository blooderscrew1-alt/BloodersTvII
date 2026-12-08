package com.example.data.tv

import com.example.data.unlimplay.UnlimplayHistoryItem
import com.example.data.unlimplay.UnlimplayType
import com.example.data.vimeus.VimeusHistoryItem
import com.example.data.vimeus.VimeusType

/**
 * Maps the web providers' watch histories to launcher entries.
 *
 * IPTV history only knows about playlist items; Vimeus and Unlimplay keep their
 * own histories, so the launcher used to show IPTV cards exclusively. These
 * entries let "Seguir viendo" and "Contenido sugerido" include web sources too.
 */
object TvWebHistory {

    const val ID_PREFIX = "web:"

    fun playId(provider: String, type: String, mediaId: String): String =
        "$ID_PREFIX$provider:$type:$mediaId"

    fun entries(
        vimeus: List<VimeusHistoryItem>,
        unlimplay: List<UnlimplayHistoryItem>
    ): List<TvWebEntry> {
        val all = ArrayList<TvWebEntry>(vimeus.size + unlimplay.size)

        vimeus.forEach { entry ->
            all += TvWebEntry(
                playId = playId("vimeus", entry.type.apiValue, entry.id),
                title = entry.title,
                posterUrl = entry.posterUrl,
                isSeries = entry.type != VimeusType.MOVIE,
                providerLabel = "Vimeus",
                lastWatchedMs = entry.lastWatchedTimestamp
            )
        }
        unlimplay.forEach { entry ->
            all += TvWebEntry(
                playId = playId("unlimplay", entry.type.path, entry.id.toString()),
                title = entry.title,
                posterUrl = entry.posterUrl,
                isSeries = entry.type != UnlimplayType.MOVIE,
                providerLabel = "Unlimplay",
                lastWatchedMs = entry.lastWatchedTimestamp
            )
        }

        return all
            .distinctBy { it.playId }
            .sortedByDescending { it.lastWatchedMs }
    }
}
