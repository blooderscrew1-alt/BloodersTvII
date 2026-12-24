package com.example.data.iptv

import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvSeriesGroupingCacheTest {

    private fun episode(name: String, source: String = "src1") = PlaylistItem(
        name = name,
        streamUrl = "https://example.com/${name.hashCode()}.m3u8",
        type = ItemType.SERIES,
        sourceId = source,
        category = "Series"
    )

    @Test
    fun `same list instance reuses grouped series`() {
        val list = listOf(
            episode("Serie Alfa S01E01"),
            episode("Serie Alfa S01E02"),
            episode("Serie Beta S01E01")
        )
        val first = IptvSeriesGrouping.groupCached(list)
        val second = IptvSeriesGrouping.groupCached(list)

        assertSame(first, second)
        assertEquals(2, first.size)
        assertEquals(listOf(1, 2), first.first { it.title == "Serie Alfa" }.episodes.map { it.episode })
    }

    @Test
    fun `changed list with same identity type is regrouped`() {
        val before = listOf(
            episode("Serie Alfa S01E01"),
            episode("Serie Alfa S01E02")
        )
        val first = IptvSeriesGrouping.groupCached(before)

        val after = listOf(
            episode("Serie Gamma S01E01"),
            episode("Serie Gamma S01E02"),
            episode("Serie Gamma S01E03")
        )
        val second = IptvSeriesGrouping.groupCached(after)

        assertNotSame(first, second)
        assertEquals(listOf("Serie Gamma"), second.map { it.title })
        assertEquals(3, second.first().episodes.size)
    }

    @Test
    fun `no series produces an empty grouping that is recomputed safely`() {
        val movies = listOf(
            PlaylistItem(name = "Pelicula", streamUrl = "https://example.com/a.mp4", type = ItemType.MOVIE)
        )
        assertTrue(IptvSeriesGrouping.groupCached(movies).isEmpty())
        val series = listOf(episode("Serie Delta S01E01"))
        assertEquals(1, IptvSeriesGrouping.groupCached(series).size)
    }
}
