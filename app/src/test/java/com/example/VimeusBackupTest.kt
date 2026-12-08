package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.SettingsBackupManager
import com.example.data.model.BufferMode
import com.example.data.model.ThemeAccent
import com.example.data.repository.IptvRepository
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayType
import com.example.data.vimeus.VimeusHistoryItem
import com.example.data.vimeus.VimeusMedia
import com.example.data.vimeus.VimeusType
import com.example.data.vimeus.embedUrl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VimeusBackupTest {

    @Test
    fun `vimeus embed URLs preserve API view key and add episode params`() {
        val movie = VimeusMedia(
            id = "550",
            tmdbId = 550L,
            imdbId = "tt0137523",
            title = "Fight Club",
            poster = "/poster.jpg",
            type = VimeusType.MOVIE
        )
        assertEquals(
            "https://vimeus.com/e/movie?imdb=tt0137523&view_key=abc",
            movie.embedUrl("https://vimeus.com", "abc")
        )
        assertEquals(
            "https://vimeus.com/e/movie?imdb=tt0137523&se=1&ep=2&view_key=abc",
            movie.embedUrl("https://vimeus.com", "abc", season = 1, episode = 2)
        )

        val withApi = movie.copy(
            apiEmbedUrl = "https://vimeus.com/e/movie?tmdb=550&view_key=official"
        )
        assertEquals(
            "https://vimeus.com/e/movie?tmdb=550&view_key=official",
            withApi.embedUrl("https://vimeus.com", "ignored")
        )
        assertTrue(
            withApi.embedUrl("https://vimeus.com", "ignored", 2, 4)
                .endsWith("view_key=official&se=2&ep=4")
        )
    }

    @Test
    fun `vimeus history rebuilds a searchable media object`() {
        val item = VimeusHistoryItem(
            id = "tt3032476",
            type = VimeusType.SERIES,
            title = "Better Call Saul",
            posterUrl = "https://image.tmdb.org/t/p/original/poster.jpg",
            year = "2015"
        )
        val media = item.toMedia()
        assertEquals("tt3032476", media.imdbId)
        assertEquals(VimeusType.SERIES, media.type)
        assertEquals("vimeus:series:tt3032476", item.watchKey)
    }

    @Test
    fun `unlimplay embed uses the public iframe path`() {
        val movie = UnlimplayMedia(
            id = 550,
            title = "Fight Club",
            posterPath = "/poster.jpg",
            type = UnlimplayType.MOVIE
        )
        assertEquals(
            "https://unlimplay.com/f/embed/movie/550",
            movie.embedUrl("https://unlimplay.com/")
        )
        val series = UnlimplayMedia(
            id = 1399,
            title = "Game of Thrones",
            posterPath = null,
            type = UnlimplayType.SERIES
        )
        assertEquals(
            "https://unlimplay.com/f/embed/tv/1399/2/5",
            series.embedUrl("https://unlimplay.com/", season = 2, episode = 5)
        )
        assertEquals(
            "unlimplay:series:1399",
            UnlimplayMedia(1399, "Game of Thrones", null, type = UnlimplayType.SERIES).watchKey()
        )
    }

    @Test
    fun `settings backup round trip applies preferences`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = IptvRepository(context)
        // Settings are loaded from disk asynchronously; wait for that load so
        // importing the backup is the last write and cannot be overwritten.
        repository.isContentLoaded.first { it }

        val json = """
            {
              "app": "BloodersTv",
              "schema": 1,
              "settings": {
                "themeAccent": "CYBER_CYAN",
                "bufferMode": "FAST_ZAPPING",
                "parentalPin": "1234",
                "lockedCategories": ["Adultos"],
                "favorites": ["abc"]
              },
              "playlists": []
            }
        """.trimIndent()

        val result = SettingsBackupManager.importJson(context, repository, json)
        // Repository state flows are updated on the main looper; flush it so
        // the assertions below observe the imported values deterministically.
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, result.playlistsAdded)
        assertEquals(ThemeAccent.CYBER_CYAN, repository.themeAccent.value)
        assertEquals(BufferMode.FAST_ZAPPING, repository.bufferMode.value)
        assertEquals("1234", repository.parentalPin.value)
        assertTrue(repository.lockedCategories.value.contains("Adultos"))
        assertTrue(repository.favorites.value.contains("abc"))

        val exported = SettingsBackupManager.buildJson(context, repository)
        assertTrue(exported.contains("\"schema\": 1"))
        assertTrue(exported.contains("\"themeAccent\": \"CYBER_CYAN\""))
    }
}
