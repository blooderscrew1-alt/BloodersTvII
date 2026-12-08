package com.example.data.tv

import com.example.data.iptv.IptvSeriesGrouping
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.model.WatchHistoryItem
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * Pure selection logic for the Android TV home screen rows.
 *
 * Keeping this separate from the ContentResolver code makes the ranking rules
 * unit-testable and lets the provider helper stay a thin, defensive wrapper:
 * a launcher must never be able to crash playback because TvProvider is
 * missing, disabled or temporarily unavailable on a TV box.
 */
data class TvProgramDraft(
    val internalId: String,
    val itemId: String,
    val title: String,
    val description: String?,
    val posterUrl: String?,
    val kind: Kind,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastEngagementMs: Long = 0L,
    val season: Int? = null,
    val episode: Int? = null,
    val seriesId: String? = null
) {
    enum class Kind { CONTINUE, NEXT, RECOMMENDATION, LIVE }
}

/**
 * Web-provider title (Vimeus, Unlimplay) prepared for the launcher rows.
 *
 * [playId] is what the launcher card deep-links to; MainActivity turns it back
 * into the provider's embed player, so web sources appear next to IPTV ones.
 */
data class TvWebEntry(
    val playId: String,
    val title: String,
    val posterUrl: String?,
    val isSeries: Boolean,
    val providerLabel: String,
    val lastWatchedMs: Long
)

object TvLauncherContent {

    /** Every row we own carries this prefix so reconciliation never touches other apps. */
    const val ID_PREFIX = "blooders|"

    /**
     * Exact internal-id prefixes written by [draft]. TvLauncherSync must use
     * these constants: a different string made it insert duplicates on every
     * sync and never update or delete the cards already published.
     */
    const val CONTINUE_PREFIX = "${ID_PREFIX}continue|"
    const val NEXT_PREFIX = "${ID_PREFIX}next|"
    const val RECOMMENDATION_PREFIX = "${ID_PREFIX}recommendation|"

    /** Favourite channels live in their own row, so they need their own id space. */
    const val FAVORITE_PREFIX = "${ID_PREFIX}favorite|"

    fun playDeepLink(itemId: String): String =
        "blooderstv://play?id=${URLEncoder.encode(itemId, "UTF-8")}"

    /** Reads the id back from the deep link stored in a launcher program. */
    fun itemIdFromDeepLink(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val query = raw.substringBefore("#").substringAfter('?', "")
        if (query.isBlank()) return null
        val encoded = query.split('&')
            .firstOrNull { it.startsWith("id=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim()
            ?: return null
        return runCatching { URLDecoder.decode(encoded, "UTF-8") }
            .getOrDefault(encoded)
            .takeIf { it.isNotBlank() }
    }

    /**
     * "Seguir viendo" (CONTINUE) plus the following episode (NEXT) of a series.
     * Live streams are deliberately excluded: they have no resumable position.
     */
    fun watchNext(
        history: List<WatchHistoryItem>,
        items: List<PlaylistItem>,
        limit: Int = 10
    ): List<TvProgramDraft> {
        if (limit <= 0) return emptyList()
        val byId = items.associateBy { it.id }
        val drafts = ArrayList<TvProgramDraft>()
        // One card per title and one per series. Older versions could persist
        // several history rows for the same movie; without this the launcher
        // showed the same poster dozens of times.
        val seenItems = HashSet<String>()
        val seenSeries = HashSet<String>()

        for (entry in history.sortedByDescending { it.lastWatchedTimestamp }) {
            if (entry.type == ItemType.LIVE || entry.type == ItemType.ADULT) continue
            val item = byId[entry.itemId]
            if (item != null && item.isLiveContent) continue
            val resolved = item ?: PlaylistItem(
                id = entry.itemId,
                name = entry.title,
                streamUrl = entry.streamUrl,
                logoUrl = entry.posterUrl,
                category = entry.category,
                type = entry.type
            )
            if (!seenItems.add(resolved.id)) continue
            // Episodes are only grouped for series: grouping the whole catalogue
            // for a movie would repeat the work on every history entry.
            val seriesKey = if (entry.type == ItemType.SERIES) {
                IptvSeriesGrouping.seriesKeyFromName(resolved.name).takeIf { it.isNotBlank() }
            } else {
                null
            }
            if (seriesKey != null && !seenSeries.add(seriesKey)) continue
            val episodes = if (entry.type == ItemType.SERIES) {
                IptvSeriesGrouping.episodesFor(items, resolved)
            } else {
                emptyList()
            }
            val currentIndex = episodes.indexOfFirst { it.item.id == resolved.id }
            val current = episodes.getOrNull(currentIndex)

            drafts += draft(
                item = resolved,
                kind = TvProgramDraft.Kind.CONTINUE,
                description = entry.category.ifBlank { null },
                positionMs = entry.positionMs,
                durationMs = entry.durationMs,
                lastEngagementMs = entry.lastWatchedTimestamp,
                season = current?.season,
                episode = current?.episode,
                seriesId = seriesKey
            )

            val next = if (currentIndex >= 0) episodes.getOrNull(currentIndex + 1) else null
            if (next != null) {
                drafts += draft(
                    item = next.item,
                    kind = TvProgramDraft.Kind.NEXT,
                    description = "T${next.season}E${next.episode} · ${next.title}",
                    lastEngagementMs = entry.lastWatchedTimestamp,
                    season = next.season,
                    episode = next.episode,
                    seriesId = seriesKey ?: IptvSeriesGrouping.seriesKeyFromName(next.item.name)
                        .takeIf { it.isNotBlank() }
                )
            }
            if (drafts.size >= limit) break
        }
        return drafts.take(limit)
    }

    /**
     * "Contenido sugerido" row: movies and series the user is already watching.
     *
     * The launcher suggestions are built from the watch history so they match
     * "Seguir viendo" instead of advertising the whole catalogue. Live entries
     * are excluded (they have their own row) and adult/locked/hidden titles
     * never reach the launcher.
     */
    fun recommendations(
        items: List<PlaylistItem>,
        history: List<WatchHistoryItem>,
        limit: Int = 20
    ): List<TvProgramDraft> {
        if (limit <= 0) return emptyList()
        val byId = items.associateBy { it.id }
        val seen = HashSet<String>()
        val drafts = ArrayList<TvProgramDraft>()

        for (entry in history.sortedByDescending { it.lastWatchedTimestamp }) {
            if (entry.type == ItemType.LIVE || entry.type == ItemType.ADULT) continue
            if (!seen.add(entry.itemId)) continue
            val stored = byId[entry.itemId]
            if (stored != null && !publishable(stored)) continue
            val resolved = stored ?: PlaylistItem(
                id = entry.itemId,
                name = entry.title,
                streamUrl = entry.streamUrl,
                logoUrl = entry.posterUrl,
                category = entry.category,
                type = entry.type
            )
            if (resolved.isLiveContent) continue
            val label = if (resolved.contentKind == ItemType.SERIES) "Serie" else "Película"
            drafts += draft(
                item = resolved,
                kind = TvProgramDraft.Kind.RECOMMENDATION,
                description = if (resolved.category.isBlank() || resolved.category == "General") {
                    label
                } else {
                    "$label · ${resolved.category}"
                }
            )
            if (drafts.size >= limit) break
        }
        return drafts
    }

    /**
     * Web providers (Vimeus, Unlimplay) joined to the "Seguir viendo" row.
     * The card deep-links to the provider embed, so the launcher is no longer
     * IPTV-only.
     */
    fun webWatchNext(entries: List<TvWebEntry>, limit: Int = 10): List<TvProgramDraft> {
        if (limit <= 0) return emptyList()
        return entries
            .sortedByDescending { it.lastWatchedMs }
            .distinctBy { it.playId }
            .take(limit)
            .map { webDraft(it, TvProgramDraft.Kind.CONTINUE) }
    }

    /** Web providers joined to the "Contenido sugerido" row. */
    fun webRecommendations(entries: List<TvWebEntry>, limit: Int = 10): List<TvProgramDraft> {
        if (limit <= 0) return emptyList()
        return entries
            .sortedByDescending { it.lastWatchedMs }
            .distinctBy { it.playId }
            .take(limit)
            .map { webDraft(it, TvProgramDraft.Kind.RECOMMENDATION) }
    }

    private fun webDraft(entry: TvWebEntry, kind: TvProgramDraft.Kind): TvProgramDraft =
        TvProgramDraft(
            internalId = "$ID_PREFIX${kind.name.lowercase(Locale.ROOT)}|${entry.playId}",
            itemId = entry.playId,
            title = entry.title.ifBlank { entry.providerLabel },
            description = "${entry.providerLabel} · " +
                (if (entry.isSeries) "Serie" else "Película"),
            posterUrl = entry.posterUrl?.takeIf { it.isNotBlank() },
            kind = kind,
            lastEngagementMs = entry.lastWatchedMs,
            // Marking it as a series makes WatchNext publish TYPE_TV_EPISODE.
            seriesId = if (entry.isSeries) entry.playId else null
        )

    /**
     * Row with the user's favourite live channels. Favourites are the ids the
     * heart button stores, so the launcher mirrors the "Favoritos" filter of
     * the TV tab.
     */
    fun favoriteLiveChannels(
        items: List<PlaylistItem>,
        favorites: Set<String>,
        limit: Int = 20
    ): List<TvProgramDraft> {
        if (limit <= 0 || favorites.isEmpty()) return emptyList()
        return items
            .filter { publishable(it) && it.isLiveContent && it.id in favorites }
            .distinctBy { it.id }
            .sortedWith(
                compareBy<PlaylistItem> { it.channelNumber ?: Int.MAX_VALUE }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            .take(limit)
            .map { item ->
                draft(item, TvProgramDraft.Kind.LIVE, item.category.ifBlank { null })
                    .copy(internalId = "$FAVORITE_PREFIX${item.id}")
            }
    }

    /** Optional second row with the most relevant live channels. */
    fun liveChannels(items: List<PlaylistItem>, limit: Int = 20): List<TvProgramDraft> {
        if (limit <= 0) return emptyList()
        return items
            .filter { publishable(it) && it.isLiveContent }
            .distinctBy { it.id }
            .sortedWith(
                compareBy<PlaylistItem> { it.channelNumber ?: Int.MAX_VALUE }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            .take(limit)
            .map { draft(it, TvProgramDraft.Kind.LIVE, it.category.ifBlank { null }) }
    }

    private fun publishable(item: PlaylistItem): Boolean =
        !item.isHidden && !item.isLocked && item.type != ItemType.ADULT &&
            item.contentKind != ItemType.ADULT

    private fun draft(
        item: PlaylistItem,
        kind: TvProgramDraft.Kind,
        description: String?,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        lastEngagementMs: Long = 0L,
        season: Int? = null,
        episode: Int? = null,
        seriesId: String? = null
    ): TvProgramDraft = TvProgramDraft(
        internalId = when (kind) {
            TvProgramDraft.Kind.CONTINUE -> "$CONTINUE_PREFIX${item.id}"
            TvProgramDraft.Kind.NEXT -> "$NEXT_PREFIX${item.id}"
            TvProgramDraft.Kind.RECOMMENDATION -> "$RECOMMENDATION_PREFIX${item.id}"
            TvProgramDraft.Kind.LIVE -> "${ID_PREFIX}live|${item.id}"
        },
        itemId = item.id,
        title = item.name.ifBlank { "Blooders TV" },
        description = description?.take(256),
        posterUrl = item.logoUrl?.takeIf { it.isNotBlank() },
        kind = kind,
        positionMs = positionMs.coerceAtLeast(0L),
        durationMs = durationMs.coerceAtLeast(0L),
        lastEngagementMs = lastEngagementMs,
        season = season,
        episode = episode,
        seriesId = seriesId
    )
}
