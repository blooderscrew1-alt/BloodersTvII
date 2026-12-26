package com.example

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import com.example.data.player.PlaybackTuning
import com.example.data.player.PlayerTrackOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// TrackGroup resolves its track type through android.text.TextUtils, so the
// tests need the Android runtime stubs provided by Robolectric.
@RunWith(RobolectricTestRunner::class)
class PlayerTrackOptionsTest {

    private fun audioFormat(
        language: String? = null,
        label: String? = null,
        codecs: String = "mp4a.40.2",
        mime: String = "audio/mp4a-latm",
        channels: Int = Format.NO_VALUE
    ): Format = Format.Builder()
        .setSampleMimeType(mime)
        .setCodecs(codecs)
        .setLanguage(language)
        .setLabel(label)
        .setChannelCount(channels)
        .build()

    private fun videoFormat(
        width: Int,
        height: Int,
        bitrate: Int = Format.NO_VALUE,
        codecs: String = "avc1.640028",
        mime: String = "video/avc",
        frameRate: Float = -1f
    ): Format = Format.Builder()
        .setSampleMimeType(mime)
        .setCodecs(codecs)
        .setWidth(width)
        .setHeight(height)
        .setAverageBitrate(bitrate)
        .setFrameRate(frameRate)
        .build()

    private fun group(
        id: String,
        formats: List<Format>,
        adaptive: Boolean = formats.size > 1,
        selected: Set<Int> = emptySet(),
        supported: Set<Int> = formats.indices.toSet()
    ): Tracks.Group {
        val trackGroup = TrackGroup(id, *formats.toTypedArray())
        val support = IntArray(formats.size) {
            if (it in supported) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE
        }
        val selectedArray = BooleanArray(formats.size) { it in selected }
        return Tracks.Group(trackGroup, adaptive, support, selectedArray)
    }

    private fun tracksOf(vararg groups: Tracks.Group): Tracks = Tracks(groups.toList())

    private fun fullHd() = PlaybackTuning.fullHdLimits()

    @Test
    fun `audio tracks are labelled with language codec and channels`() {
        val audio = group(
            id = "audio",
            formats = listOf(
                audioFormat(language = "spa", label = "Español", channels = 2),
                audioFormat(
                    language = "eng",
                    codecs = "ec-3",
                    mime = "audio/eac3",
                    channels = 6
                )
            ),
            adaptive = false,
            selected = setOf(0)
        )
        val state = PlayerTrackOptions.build(tracksOf(audio), emptyMap(), fullHd())

        assertTrue(state.hasAudioChoices)
        assertFalse(state.hasVideoChoices)
        assertTrue(state.audioAutomatic)
        assertEquals(2, state.audio.size)

        assertEquals("Español", state.audio[0].title)
        assertEquals("AAC · Estéreo", state.audio[0].detail)
        assertTrue(state.audio[0].selected)

        assertEquals("Inglés", state.audio[1].title)
        assertEquals("Dolby Digital Plus · 5.1", state.audio[1].detail)
        assertFalse(state.audio[1].selected)

        assertEquals("Español", state.currentAudioLabel)
        assertNull(state.currentQualityLabel)
    }

    @Test
    fun `audio labels fall back to manifest label or track number`() {
        val audio = group(
            id = "audio",
            formats = listOf(
                audioFormat(label = "Comentarios"),
                audioFormat(language = "spa", label = "Comentarios", codecs = "ac-3", mime = "audio/ac3"),
                audioFormat(codecs = "", mime = "audio/raw")
            ),
            adaptive = false,
            selected = setOf(0)
        )
        val state = PlayerTrackOptions.build(tracksOf(audio), emptyMap(), null)

        assertEquals("Comentarios", state.audio[0].title)
        assertEquals("AAC", state.audio[0].detail)
        assertEquals("Español · Comentarios", state.audio[1].title)
        assertEquals("Dolby Digital", state.audio[1].detail)
        assertEquals("Pista 3", state.audio[2].title)
        assertNull(state.audio[2].detail)
    }

    @Test
    fun `unsupported audio tracks are not offered`() {
        val audio = group(
            id = "audio",
            formats = listOf(
                audioFormat(language = "spa"),
                audioFormat(language = "eng", codecs = "mp4a.40.5", mime = "audio/mp4a-latm")
            ),
            adaptive = false,
            selected = setOf(0),
            supported = setOf(0)
        )
        val state = PlayerTrackOptions.build(tracksOf(audio), emptyMap(), null)

        assertEquals(1, state.audio.size)
        assertFalse(state.hasAudioChoices)
        assertFalse(state.hasChoices)
    }

    @Test
    fun `audio override marks the chosen track and disables automatic`() {
        val audio = group(
            id = "audio",
            formats = listOf(
                audioFormat(language = "spa"),
                audioFormat(language = "eng")
            ),
            adaptive = false,
            selected = setOf(0)
        )
        val tracks = tracksOf(audio)
        val chosenGroup = tracks.groups[0].mediaTrackGroup
        val overrides = mapOf<TrackGroup, TrackSelectionOverride>(
            chosenGroup to TrackSelectionOverride(chosenGroup, 1)
        )
        val state = PlayerTrackOptions.build(tracks, overrides, null)

        assertFalse(state.audioAutomatic)
        assertFalse(state.audio[0].selected)
        assertTrue(state.audio[1].selected)
        assertEquals("Inglés", state.currentAudioLabel)
    }

    @Test
    fun `video renditions are sorted from highest to lowest with labels`() {
        val video = group(
            id = "video",
            formats = listOf(
                videoFormat(1280, 720, bitrate = 2_500_000),
                videoFormat(3840, 2160, bitrate = 20_000_000, codecs = "hev1.1.6.L120", mime = "video/hevc"),
                videoFormat(1920, 1080, bitrate = 5_000_000),
                videoFormat(854, 480, bitrate = 800_000)
            ),
            adaptive = true,
            selected = setOf(0)
        )
        val state = PlayerTrackOptions.build(
            tracksOf(video),
            emptyMap(),
            PlaybackTuning.maxQualityLimits()
        )

        assertTrue(state.hasVideoChoices)
        assertEquals(listOf("4K", "1080p", "720p", "480p"), state.video.map { it.title })
        assertEquals("HEVC · 20 Mbps", state.video[0].detail)
        assertEquals("H.264 · 5 Mbps", state.video[1].detail)
        assertEquals("H.264 · 2.5 Mbps", state.video[2].detail)
        assertEquals("H.264 · 800 kbps", state.video[3].detail)

        // Automatic selection: only the highest selected rendition (720p in
        // the manifest, track 0) is reported as current.
        assertTrue(state.videoAutomatic)
        assertTrue(state.video.first { it.selected }.title == "720p")
        assertEquals("720p", state.currentQualityLabel)
        assertEquals(1, state.video.count { it.selected })
    }

    @Test
    fun `video limits hide renditions the device or fallback cannot play`() {
        val video = group(
            id = "video",
            formats = listOf(
                videoFormat(3840, 2160, bitrate = 20_000_000, codecs = "hev1.1.6.L120", mime = "video/hevc"),
                videoFormat(1920, 1080, bitrate = 5_000_000),
                videoFormat(1280, 720, bitrate = 2_500_000)
            ),
            adaptive = true,
            // Under the 1080p ceiling ExoPlayer would select the 1080p track
            // (index 1), never the 4K rendition.
            selected = setOf(1)
        )
        val state = PlayerTrackOptions.build(tracksOf(video), emptyMap(), fullHd())

        // 4K is neither offered nor marked as current on a 1080p ceiling.
        assertEquals(listOf("1080p", "720p"), state.video.map { it.title })
        assertNull(state.video.firstOrNull { it.title == "4K" })
        assertTrue(state.video.first().selected)
        assertEquals("1080p", state.currentQualityLabel)
    }

    @Test
    fun `when no rendition fits the ceiling all are still offered`() {
        val video = group(
            id = "video",
            formats = listOf(videoFormat(3840, 2160, bitrate = 20_000_000)),
            adaptive = false,
            selected = setOf(0)
        )
        val state = PlayerTrackOptions.build(tracksOf(video), emptyMap(), fullHd())

        assertEquals(1, state.video.size)
        assertEquals("4K", state.video[0].title)
        assertTrue(state.video[0].selected)
        assertFalse(state.hasVideoChoices)
    }

    @Test
    fun `video override marks the chosen rendition and disables automatic`() {
        val video = group(
            id = "video",
            formats = listOf(
                videoFormat(1920, 1080, bitrate = 5_000_000),
                videoFormat(1280, 720, bitrate = 2_500_000)
            ),
            adaptive = true,
            selected = setOf(0)
        )
        val tracks = tracksOf(video)
        val chosenGroup = tracks.groups[0].mediaTrackGroup
        val overrides = mapOf<TrackGroup, TrackSelectionOverride>(
            chosenGroup to TrackSelectionOverride(chosenGroup, 1)
        )
        val state = PlayerTrackOptions.build(tracks, overrides, fullHd())

        assertFalse(state.videoAutomatic)
        assertFalse(state.video[0].selected)
        assertTrue(state.video[1].selected)
        assertEquals("720p", state.currentQualityLabel)
        assertEquals(1, state.video.count { it.selected })
    }

    @Test
    fun `overrideFor accepts a supported rendition within the ceiling`() {
        val video = group(
            id = "video",
            formats = listOf(
                videoFormat(3840, 2160, bitrate = 20_000_000, codecs = "hev1.1.6.L120", mime = "video/hevc"),
                videoFormat(1920, 1080, bitrate = 5_000_000),
                videoFormat(1280, 720, bitrate = 2_500_000)
            ),
            adaptive = true,
            selected = setOf(0)
        )
        val tracks = tracksOf(video)

        val fullHd1080 = PlayerTrackOptions.overrideFor(
            tracks, fullHd(), C.TRACK_TYPE_VIDEO, 0, 1
        )
        assertNotNull(fullHd1080)
        assertEquals(tracks.groups[0].mediaTrackGroup, fullHd1080!!.mediaTrackGroup)
        assertTrue(fullHd1080.trackIndices.contains(1))

        // 4K rejected under the 1080p fallback, accepted on a 4K-capable player.
        assertNull(
            PlayerTrackOptions.overrideFor(tracks, fullHd(), C.TRACK_TYPE_VIDEO, 0, 0)
        )
        assertNotNull(
            PlayerTrackOptions.overrideFor(
                tracks, PlaybackTuning.maxQualityLimits(), C.TRACK_TYPE_VIDEO, 0, 0
            )
        )
    }

    @Test
    fun `overrideFor rejects wrong type missing indices and unsupported tracks`() {
        val audio = group(
            id = "audio",
            formats = listOf(audioFormat(language = "spa")),
            adaptive = false,
            selected = setOf(0)
        )
        val video = group(
            id = "video",
            formats = listOf(
                videoFormat(1920, 1080),
                videoFormat(1280, 720, codecs = "hev1.1.6.L93", mime = "video/hevc")
            ),
            adaptive = true,
            selected = setOf(0),
            supported = setOf(0)
        )
        val tracks = tracksOf(audio, video)

        // Group 0 is audio, not video.
        assertNull(
            PlayerTrackOptions.overrideFor(tracks, null, C.TRACK_TYPE_VIDEO, 0, 0)
        )
        // Group 1 is video, not audio.
        assertNull(
            PlayerTrackOptions.overrideFor(tracks, null, C.TRACK_TYPE_AUDIO, 1, 0)
        )
        // Out of bounds / unsupported HEVC variant.
        assertNull(
            PlayerTrackOptions.overrideFor(tracks, null, C.TRACK_TYPE_VIDEO, 1, 5)
        )
        assertNull(
            PlayerTrackOptions.overrideFor(tracks, null, C.TRACK_TYPE_VIDEO, 1, 1)
        )
        assertNull(
            PlayerTrackOptions.overrideFor(tracks, null, C.TRACK_TYPE_VIDEO, 7, 0)
        )
        // Valid audio track.
        assertNotNull(
            PlayerTrackOptions.overrideFor(tracks, null, C.TRACK_TYPE_AUDIO, 0, 0)
        )
    }

    @Test
    fun `fitsLimits checks size bitrate and frame rate`() {
        assertTrue(PlayerTrackOptions.fitsLimits(videoFormat(1920, 1080, bitrate = 5_000_000), fullHd()))
        assertFalse(PlayerTrackOptions.fitsLimits(videoFormat(3840, 2160, bitrate = 20_000_000), fullHd()))
        assertFalse(PlayerTrackOptions.fitsLimits(videoFormat(1920, 1080, bitrate = 20_000_000), fullHd()))
        assertFalse(PlayerTrackOptions.fitsLimits(videoFormat(1920, 1080, frameRate = 120f), fullHd()))
        assertTrue(PlayerTrackOptions.fitsLimits(videoFormat(1920, 1080, frameRate = 59.94f), fullHd()))
        // Unknown metadata never excludes a rendition.
        assertTrue(PlayerTrackOptions.fitsLimits(videoFormat(-1, -1), fullHd()))
    }

    @Test
    fun `language codes map to readable Spanish names`() {
        assertEquals("Español", PlayerTrackOptions.languageName("spa"))
        assertEquals("Español", PlayerTrackOptions.languageName("es-MX"))
        assertEquals("Inglés", PlayerTrackOptions.languageName("ENG"))
        assertEquals("Alemán", PlayerTrackOptions.languageName("ger"))
        assertEquals("Alemán", PlayerTrackOptions.languageName("de"))
        assertNull(PlayerTrackOptions.languageName("und"))
        assertNull(PlayerTrackOptions.languageName(null))
        assertNull(PlayerTrackOptions.languageName(""))
    }

    @Test
    fun `single audio and single video offer no choices`() {
        val tracks = tracksOf(
            group("audio", listOf(audioFormat(language = "spa")), adaptive = false, selected = setOf(0)),
            group("video", listOf(videoFormat(1920, 1080, bitrate = 5_000_000)), adaptive = false, selected = setOf(0))
        )
        val state = PlayerTrackOptions.build(tracks, emptyMap(), fullHd())

        assertEquals(1, state.audio.size)
        assertEquals(1, state.video.size)
        assertFalse(state.hasAudioChoices)
        assertFalse(state.hasVideoChoices)
        assertFalse(state.hasChoices)
        assertEquals("1080p", state.currentQualityLabel)
    }

    @Test
    fun `unknown video resolution falls back to bitrate label`() {
        val video = group(
            id = "video",
            formats = listOf(
                videoFormat(-1, -1, bitrate = 3_200_000, codecs = "avc1.640028", mime = "video/avc")
            ),
            adaptive = false,
            selected = setOf(0)
        )
        val state = PlayerTrackOptions.build(tracksOf(video), emptyMap(), null)

        assertEquals("3.2 Mbps", state.video[0].title)
        assertEquals("H.264", state.video[0].detail)
    }
}
