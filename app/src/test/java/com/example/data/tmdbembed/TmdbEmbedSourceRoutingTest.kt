package com.example.data.tmdbembed

import org.junit.Assert.assertEquals
import org.junit.Test

class TmdbEmbedSourceRoutingTest {
    @Test
    fun facilitoplayEmbedUrlIsRecognised() {
        assertEquals(
            TmdbEmbedSource.FACILITOPLAY,
            TmdbEmbedSource.fromEmbedUrl("https://facilitoplay.com/e/pelicula/123")
        )
    }

    @Test
    fun moviemasterEmbedUrlIsRecognised() {
        assertEquals(
            TmdbEmbedSource.MOVIEMASTER,
            TmdbEmbedSource.fromEmbedUrl("https://api.moviemaster.lat/e/movie/456?autoplay=1")
        )
    }

    @Test
    fun tukiplayEmbedUrlIsRecognised() {
        assertEquals(
            TmdbEmbedSource.TUKIPLAY,
            TmdbEmbedSource.fromEmbedUrl("https://tukiplay.com/embed/tv/789/2/5")
        )
    }

    @Test
    fun unrelatedUrlIsNotTreatedAsTmdbSource() {
        assertEquals(
            null,
            TmdbEmbedSource.fromEmbedUrl("https://unlimplay.com/f/embed/123")
        )
    }
}
