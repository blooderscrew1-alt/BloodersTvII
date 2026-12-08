package com.example

import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.model.WatchHistoryItem
import com.example.data.tv.TvLauncherContent
import com.example.data.tv.TvProgramDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvLauncherContentTest {

    private fun item(
        id: String,
        name: String,
        type: ItemType = ItemType.MOVIE,
        category: String = "General",
        logoUrl: String? = "https://example.com/$id.jpg",
        channelNumber: Int? = null,
        isHidden: Boolean = false,
        isLocked: Boolean = false,
        streamUrl: String = "https://example.com/$id.ts"
    ) = PlaylistItem(
        id = id,
        name = name,
        streamUrl = streamUrl,
        logoUrl = logoUrl,
        category = category,
        channelNumber = channelNumber,
        type = type,
        isHidden = isHidden,
        isLocked = isLocked
    )

    private fun history(
        itemId: String,
        title: String,
        type: ItemType = ItemType.MOVIE,
        position: Long = 30_000L,
        duration: Long = 100_000L,
        timestamp: Long = 1_000L
    ) = WatchHistoryItem(
        itemId = itemId,
        title = title,
        streamUrl = "https://example.com/$itemId.ts",
        type = type,
        positionMs = position,
        durationMs = duration,
        lastWatchedTimestamp = timestamp
    )

    @Test
    fun deepLinkRoundTrip() {
        val uri = TvLauncherContent.playDeepLink("item with spaces")
        assertEquals("item with spaces", TvLauncherContent.itemIdFromDeepLink(uri))
        assertEquals("abc", TvLauncherContent.itemIdFromDeepLink("blooderstv://play?id=abc&from=launcher"))
        assertEquals(null, TvLauncherContent.itemIdFromDeepLink(null))
        assertEquals(null, TvLauncherContent.itemIdFromDeepLink("blooderstv://play?from=launcher"))
    }

    @Test
    fun watchNextSkipsLiveAndAddsNextEpisode() {
        val items = listOf(
            item("movie1", "Película"),
            item("ep1", "Serie S01E01", type = ItemType.SERIES),
            item("ep2", "Serie S01E02", type = ItemType.SERIES),
            item("live1", "Canal en vivo", type = ItemType.LIVE)
        )
        val history = listOf(
            history("movie1", "Película", timestamp = 2_000L),
            history("ep1", "Serie S01E01", type = ItemType.SERIES, timestamp = 1_000L)
        )

        val drafts = TvLauncherContent.watchNext(history, items)

        assertTrue(drafts.any { it.itemId == "movie1" && it.kind == TvProgramDraft.Kind.CONTINUE })
        assertTrue(drafts.any { it.itemId == "ep1" && it.kind == TvProgramDraft.Kind.CONTINUE })
        assertTrue(drafts.any { it.itemId == "ep2" && it.kind == TvProgramDraft.Kind.NEXT })
        assertFalse(drafts.any { it.itemId == "live1" })
        assertEquals(30_000L, drafts.first { it.itemId == "movie1" }.positionMs)
    }

    @Test
    fun watchNextCarriesEpisodeMetadataForTheSeriesCard() {
        val items = listOf(
            item("ep1", "Serie S01E01", type = ItemType.SERIES),
            item("ep2", "Serie S01E02", type = ItemType.SERIES)
        )
        val drafts = TvLauncherContent.watchNext(
            listOf(history("ep1", "Serie S01E01", type = ItemType.SERIES)),
            items
        )

        val current = drafts.first { it.itemId == "ep1" && it.kind == TvProgramDraft.Kind.CONTINUE }
        assertEquals(1, current.season)
        assertEquals(1, current.episode)
        assertFalse(current.seriesId.isNullOrBlank())

        val next = drafts.first { it.itemId == "ep2" && it.kind == TvProgramDraft.Kind.NEXT }
        assertEquals(2, next.episode)
        assertFalse(next.seriesId.isNullOrBlank())
    }

    @Test
    fun watchNextKeepsMoviesWithoutSeriesMetadata() {
        val items = listOf(item("movie1", "Película"))
        val drafts = TvLauncherContent.watchNext(listOf(history("movie1", "Película")), items)

        val movie = drafts.single { it.itemId == "movie1" }
        assertEquals(null, movie.seriesId)
        assertEquals(null, movie.season)
        assertEquals(null, movie.episode)
    }

    @Test
    fun watchNextDoesNotInventAnEpisodeAfterTheLastOne() {
        val items = listOf(
            item("ep1", "Serie S01E01", type = ItemType.SERIES),
            item("ep2", "Serie S01E02", type = ItemType.SERIES)
        )
        val drafts = TvLauncherContent.watchNext(listOf(history("ep2", "Serie S01E02", type = ItemType.SERIES)), items)
        assertFalse(drafts.any { it.kind == TvProgramDraft.Kind.NEXT })
    }

    @Test
    fun recommendationsMirrorTheContinueWatchingList() {
        val items = listOf(
            item("movie1", "Película"),
            item("ep1", "Serie S01E01", type = ItemType.SERIES),
            item("live1", "Canal", type = ItemType.LIVE),
            item("adult", "Adulto", type = ItemType.ADULT),
            item("hidden", "Oculto", isHidden = true)
        )
        val history = listOf(
            history("movie1", "Película", timestamp = 2_000L),
            history("ep1", "Serie S01E01", type = ItemType.SERIES, timestamp = 3_000L),
            history("live1", "Canal", type = ItemType.LIVE, timestamp = 4_000L),
            history("adult", "Adulto", type = ItemType.ADULT, timestamp = 5_000L),
            history("hidden", "Oculto", timestamp = 6_000L)
        )
        val drafts = TvLauncherContent.recommendations(items, history)

        assertEquals(listOf("ep1", "movie1"), drafts.map { it.itemId })
        assertTrue(drafts.all { it.kind == TvProgramDraft.Kind.RECOMMENDATION })
        assertTrue(drafts.first { it.itemId == "ep1" }.description!!.startsWith("Serie"))
        assertTrue(drafts.first { it.itemId == "movie1" }.description!!.startsWith("Película"))
    }

    @Test
    fun recommendationsKeepHistoryEntriesMissingFromTheCatalogue() {
        val drafts = TvLauncherContent.recommendations(
            emptyList(),
            listOf(history("ghost", "Título visto"))
        )
        assertEquals(listOf("ghost"), drafts.map { it.itemId })
    }

    @Test
    fun favoriteLiveChannelsOnlyIncludeFavouritesInChannelOrder() {
        val items = listOf(
            item("c2", "Canal 2", type = ItemType.LIVE, channelNumber = 2),
            item("c1", "Canal 1", type = ItemType.LIVE, channelNumber = 1),
            item("c3", "Canal 3", type = ItemType.LIVE, channelNumber = 3),
            item("movie", "Película")
        )
        val drafts = TvLauncherContent.favoriteLiveChannels(items, setOf("c2", "c1"))

        assertEquals(listOf("c1", "c2"), drafts.map { it.itemId })
        assertTrue(drafts.all { it.kind == TvProgramDraft.Kind.LIVE })
        assertTrue(drafts.all { it.internalId.startsWith(TvLauncherContent.FAVORITE_PREFIX) })
        assertTrue(TvLauncherContent.favoriteLiveChannels(items, emptySet()).isEmpty())
    }

    @Test
    fun watchNextDeduplicatesRepeatedHistoryRowsForTheSameMovie() {
        val items = listOf(item("movie1", "Película"))
        val history = listOf(
            history("movie1", "Película", timestamp = 3_000L),
            history("movie1", "Película", timestamp = 2_000L),
            history("movie1", "Película", timestamp = 1_000L)
        )
        val drafts = TvLauncherContent.watchNext(history, items)

        assertEquals(1, drafts.count { it.kind == TvProgramDraft.Kind.CONTINUE })
    }

    @Test
    fun watchNextPublishesOneCardPerSeries() {
        val items = listOf(
            item("ep1", "Serie S01E01", type = ItemType.SERIES),
            item("ep2", "Serie S01E02", type = ItemType.SERIES)
        )
        val history = listOf(
            history("ep2", "Serie S01E02", type = ItemType.SERIES, timestamp = 2_000L),
            history("ep1", "Serie S01E01", type = ItemType.SERIES, timestamp = 1_000L)
        )
        val drafts = TvLauncherContent.watchNext(history, items)

        assertEquals(1, drafts.count { it.kind == TvProgramDraft.Kind.CONTINUE })
    }

    @Test
    fun continueDraftsUseThePrefixReconciliationExpects() {
        val drafts = TvLauncherContent.watchNext(
            listOf(history("movie1", "Película")),
            listOf(item("movie1", "Película"))
        )
        val draft = drafts.first { it.kind == TvProgramDraft.Kind.CONTINUE }
        assertTrue(draft.internalId.startsWith(TvLauncherContent.CONTINUE_PREFIX))
        assertTrue(draft.internalId.startsWith("blooders|continue|"))
    }

    @Test
    fun webEntriesAppearInWatchNextAndRecommendations() {
        val web = listOf(
            com.example.data.tv.TvWebEntry(
                playId = "web:vimeus:movie:550",
                title = "Pelicula Web",
                posterUrl = "https://example.com/web.jpg",
                isSeries = false,
                providerLabel = "Vimeus",
                lastWatchedMs = 5_000L
            ),
            com.example.data.tv.TvWebEntry(
                playId = "web:unlimplay:series:1399",
                title = "Serie Web",
                posterUrl = null,
                isSeries = true,
                providerLabel = "Unlimplay",
                lastWatchedMs = 6_000L
            )
        )

        val watchNext = TvLauncherContent.webWatchNext(web)
        assertEquals(
            listOf("web:unlimplay:series:1399", "web:vimeus:movie:550"),
            watchNext.map { it.itemId }
        )
        assertTrue(watchNext.all { it.kind == TvProgramDraft.Kind.CONTINUE })
        assertTrue(watchNext.last().description!!.contains("Vimeus"))

        val recommendations = TvLauncherContent.webRecommendations(web)
        assertTrue(recommendations.all { it.kind == TvProgramDraft.Kind.RECOMMENDATION })
        assertTrue(recommendations.all {
            it.internalId.startsWith(TvLauncherContent.RECOMMENDATION_PREFIX)
        })
    }

    @Test
    fun webHistoryMapsProviderHistoriesAndDeduplicates() {
        val entries = com.example.data.tv.TvWebHistory.entries(
            vimeus = listOf(
                com.example.data.vimeus.VimeusHistoryItem(
                    id = "550",
                    type = com.example.data.vimeus.VimeusType.MOVIE,
                    title = "Pelicula",
                    lastWatchedTimestamp = 10L
                )
            ),
            unlimplay = listOf(
                com.example.data.unlimplay.UnlimplayHistoryItem(
                    id = 1399L,
                    type = com.example.data.unlimplay.UnlimplayType.SERIES,
                    title = "Serie",
                    lastWatchedTimestamp = 20L
                )
            )
        )

        assertEquals(
            listOf("web:unlimplay:series:1399", "web:vimeus:movie:550"),
            entries.map { it.playId }
        )
        assertEquals("Unlimplay", entries.first().providerLabel)
        assertTrue(entries.first().isSeries)
    }

    @Test
    fun liveChannelsAreOrderedByChannelNumberAndCapped() {
        val items = listOf(
            item("c5", "Canal 5", type = ItemType.LIVE, channelNumber = 5),
            item("c1", "Canal 1", type = ItemType.LIVE, channelNumber = 1),
            item("c2", "Canal 2", type = ItemType.LIVE, channelNumber = 2),
            item("adultLive", "Canal adulto", type = ItemType.LIVE, category = "18+", isLocked = true)
        )
        val drafts = TvLauncherContent.liveChannels(items, limit = 2)
        assertEquals(listOf("c1", "c2"), drafts.map { it.itemId })
        assertTrue(drafts.all { it.kind == TvProgramDraft.Kind.LIVE })
    }

    @Test
    fun internalIdsArePrefixedAndUniqueAcrossRows() {
        val items = listOf(
            item("movie", "Película"),
            item("channel", "Canal", type = ItemType.LIVE, channelNumber = 1)
        )
        val drafts = TvLauncherContent.watchNext(listOf(history("movie", "Película")), items) +
            TvLauncherContent.recommendations(items, listOf(history("movie", "Película"))) +
            TvLauncherContent.liveChannels(items) +
            TvLauncherContent.favoriteLiveChannels(items, setOf("channel"))

        assertTrue(drafts.all { it.internalId.startsWith(TvLauncherContent.ID_PREFIX) })
        assertEquals(drafts.size, drafts.map { it.internalId }.distinct().size)
    }
}
