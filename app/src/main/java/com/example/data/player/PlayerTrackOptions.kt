package com.example.data.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One audio track or video rendition the user can pick from the current
 * stream. [groupIndex] / [trackIndex] point into the player's [Tracks] so the
 * selection can be turned into a [TrackSelectionOverride].
 */
data class PlayerTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val title: String,
    val detail: String?,
    val selected: Boolean
) {
    /** Single-line text for native list dialogs. */
    fun displayText(): String = if (detail.isNullOrBlank()) title else "$title · $detail"
}

/**
 * Audio/video tracks currently offered by the player. Lists only contain
 * tracks the device can play and, for video, renditions within the active
 * quality ceiling (so a manual pick can never bypass the 4K gate, the
 * 1080p decoder fallback or a non-4K device cap).
 */
data class PlayerTracksState(
    val audio: List<PlayerTrackOption> = emptyList(),
    val video: List<PlayerTrackOption> = emptyList(),
    val audioAutomatic: Boolean = true,
    val videoAutomatic: Boolean = true
) {
    val hasAudioChoices: Boolean get() = audio.size > 1
    val hasVideoChoices: Boolean get() = video.size > 1
    val hasChoices: Boolean get() = hasAudioChoices || hasVideoChoices

    /** Label of the video rendition being played (or the highest selected). */
    val currentQualityLabel: String? get() = video.firstOrNull { it.selected }?.title

    /** Label of the audio track being played. */
    val currentAudioLabel: String? get() = audio.firstOrNull { it.selected }?.title
}

/**
 * Builds the audio/quality selector data from ExoPlayer's [Tracks] and applies
 * the user's choice through `TrackSelectionOverride` (manual) or by clearing
 * the override of that track type (automatic).
 */
object PlayerTrackOptions {
    private val LANGUAGE_NAMES: Map<String, String> = mapOf(
        "es" to "Español", "spa" to "Español",
        "en" to "Inglés", "eng" to "Inglés",
        "fr" to "Francés", "fra" to "Francés", "fre" to "Francés",
        "de" to "Alemán", "deu" to "Alemán", "ger" to "Alemán",
        "it" to "Italiano", "ita" to "Italiano",
        "pt" to "Portugués", "por" to "Portugués",
        "ru" to "Ruso", "rus" to "Ruso",
        "ar" to "Árabe", "ara" to "Árabe",
        "ja" to "Japonés", "jpn" to "Japonés",
        "ko" to "Coreano", "kor" to "Coreano",
        "zh" to "Chino", "zho" to "Chino", "chi" to "Chino",
        "hi" to "Hindi", "hin" to "Hindi",
        "tr" to "Turco", "tur" to "Turco",
        "pl" to "Polaco", "pol" to "Polaco",
        "nl" to "Neerlandés", "nld" to "Neerlandés", "dut" to "Neerlandés",
        "sv" to "Sueco", "swe" to "Sueco",
        "no" to "Noruego", "nor" to "Noruego",
        "da" to "Danés", "dan" to "Danés",
        "fi" to "Finés", "fin" to "Finés",
        "cs" to "Checo", "ces" to "Checo", "cze" to "Checo",
        "hu" to "Húngaro", "hun" to "Húngaro",
        "ro" to "Rumano", "ron" to "Rumano", "rum" to "Rumano",
        "el" to "Griego", "ell" to "Griego", "gre" to "Griego",
        "he" to "Hebreo", "heb" to "Hebreo",
        "th" to "Tailandés", "tha" to "Tailandés",
        "vi" to "Vietnamita", "vie" to "Vietnamita",
        "id" to "Indonesio", "ind" to "Indonesio",
        "uk" to "Ucraniano", "ukr" to "Ucraniano",
        "bg" to "Búlgaro", "bul" to "Búlgaro",
        "ca" to "Catalán", "cat" to "Catalán",
        "gl" to "Gallego", "glg" to "Gallego",
        "eu" to "Vasco", "eus" to "Vasco", "baq" to "Vasco"
    )

    private val UNDEFINED_LANGUAGES = setOf("und", "unknown", "zxx", "mis", "mul", "qaa")

    private data class VideoEntry(
        val groupIndex: Int,
        val group: Tracks.Group,
        val trackIndex: Int,
        val format: Format
    )

    /**
     * Snapshot of the selectable tracks in [tracks].
     *
     * @param overrides `player.trackSelectionParameters.overrides` (manual
     *   choices currently active). Empty keys mean automatic selection.
     * @param limits quality ceiling of the active player; video renditions
     *   above it are hidden. When none fits, all are shown (same behaviour as
     *   ExoPlayer's `setExceedVideoConstraintsIfNecessary`).
     */
    fun build(
        tracks: Tracks,
        overrides: Map<TrackGroup, TrackSelectionOverride>,
        limits: PlaybackTuning.VideoLimits? = null
    ): PlayerTracksState {
        val audioManual = hasManualOverride(tracks, overrides, C.TRACK_TYPE_AUDIO)
        val videoManual = hasManualOverride(tracks, overrides, C.TRACK_TYPE_VIDEO)

        // Audio: only real audio groups (separate renditions or multi-audio
        // containers). Muxed HLS variants live in video groups and are picked
        // through the quality list instead.
        val audio = ArrayList<PlayerTrackOption>()
        for ((groupIndex, group) in tracks.groups.withIndex()) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                audio += PlayerTrackOption(
                    groupIndex = groupIndex,
                    trackIndex = trackIndex,
                    title = audioTitle(format, audio.size),
                    detail = audioDetail(format),
                    selected = isTrackSelected(group, trackIndex, overrides)
                )
            }
        }
        val audioSingle = keepFirstSelected(audio)

        val allVideo = ArrayList<VideoEntry>()
        for ((groupIndex, group) in tracks.groups.withIndex()) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                allVideo += VideoEntry(
                    groupIndex = groupIndex,
                    group = group,
                    trackIndex = trackIndex,
                    format = group.getTrackFormat(trackIndex)
                )
            }
        }
        val fitting = if (limits == null) {
            allVideo
        } else {
            allVideo.filter { fitsLimits(it.format, limits) }
        }
        val usable = if (fitting.isNotEmpty()) fitting else allVideo
        // Highest quality first: the selector lists 4K/1080p/720p... in that
        // order and the highest selected track is the one being rendered when
        // ExoPlayer is in automatic mode.
        val ordered = usable.sortedWith(
            compareByDescending<VideoEntry> { it.format.height }
                .thenByDescending { it.format.width }
                .thenByDescending { bitrateOf(it.format) }
        )
        val selectedVideo = ordered.firstOrNull {
            isTrackSelected(it.group, it.trackIndex, overrides)
        }
        val video = ordered.map { entry ->
            PlayerTrackOption(
                groupIndex = entry.groupIndex,
                trackIndex = entry.trackIndex,
                title = videoTitle(entry.format),
                detail = videoDetail(entry.format),
                selected = entry === selectedVideo
            )
        }

        return PlayerTracksState(
            audio = audioSingle,
            video = video,
            audioAutomatic = !audioManual,
            videoAutomatic = !videoManual
        )
    }

    /**
     * Applies [option] (null = automatic) to [player]. Returns false when the
     * option is stale, not of [type], unsupported or above [limits]; in that
     * case the current selection is left untouched.
     */
    fun applySelection(
        player: Player,
        tracks: Tracks,
        limits: PlaybackTuning.VideoLimits?,
        type: Int,
        option: PlayerTrackOption?
    ): Boolean {
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.clearOverridesOfType(type)
        } else {
            val override = overrideFor(tracks, limits, type, option.groupIndex, option.trackIndex)
                ?: return false
            builder.setOverrideForType(override)
        }
        player.trackSelectionParameters = builder.build()
        return true
    }

    /** Pure decision behind [applySelection]; null means "reject". */
    internal fun overrideFor(
        tracks: Tracks,
        limits: PlaybackTuning.VideoLimits?,
        type: Int,
        groupIndex: Int,
        trackIndex: Int
    ): TrackSelectionOverride? {
        val group = tracks.groups.getOrNull(groupIndex) ?: return null
        if (group.type != type) return null
        if (trackIndex !in 0 until group.length) return null
        if (!group.isTrackSupported(trackIndex)) return null
        if (type == C.TRACK_TYPE_VIDEO &&
            !fitsLimits(group.getTrackFormat(trackIndex), limits)
        ) {
            return null
        }
        return TrackSelectionOverride(group.mediaTrackGroup, trackIndex)
    }

    /** True when [format] is within the active quality ceiling. */
    fun fitsLimits(format: Format, limits: PlaybackTuning.VideoLimits?): Boolean {
        if (limits == null) return true
        // Width/height default to Format.NO_VALUE (-1), which never exceeds.
        if (format.width > limits.maxWidth || format.height > limits.maxHeight) return false
        val bitrate = bitrateOf(format)
        if (bitrate > 0 && bitrate > limits.maxBitrate) return false
        val fps = format.frameRate
        if (fps > 0f && fps > limits.maxFrameRate + 0.5f) return false
        return true
    }

    /** Human name for an ISO 639-1/639-2 language code, or null if undefined. */
    fun languageName(code: String?): String? {
        val raw = code?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (raw.isEmpty()) return null
        val primary = raw.substringBefore('-').substringBefore('_')
        if (primary.isEmpty() || primary in UNDEFINED_LANGUAGES) return null
        LANGUAGE_NAMES[primary]?.let { return it }
        // Unusual but valid tag: use the platform translation when it knows it.
        val display = runCatching { Locale.forLanguageTag(primary).displayLanguage }.getOrNull()
        if (!display.isNullOrBlank() && !display.equals(primary, ignoreCase = true)) return display
        return primary.uppercase(Locale.ROOT)
    }

    private fun hasManualOverride(
        tracks: Tracks,
        overrides: Map<TrackGroup, TrackSelectionOverride>,
        type: Int
    ): Boolean {
        if (overrides.isEmpty()) return false
        for (group in tracks.groups) {
            if (group.type != type) continue
            val override = overrides[group.mediaTrackGroup] ?: continue
            if (override.getType() == type && !override.trackIndices.isEmpty()) return true
        }
        return false
    }

    private fun isTrackSelected(
        group: Tracks.Group,
        trackIndex: Int,
        overrides: Map<TrackGroup, TrackSelectionOverride>
    ): Boolean {
        val override = overrides[group.mediaTrackGroup]
        if (override != null) return override.trackIndices.contains(trackIndex)
        return group.isTrackSelected(trackIndex)
    }

    private fun keepFirstSelected(options: List<PlayerTrackOption>): List<PlayerTrackOption> {
        var found = false
        return options.map { option ->
            if (!option.selected) {
                option
            } else if (found) {
                option.copy(selected = false)
            } else {
                found = true
                option
            }
        }
    }

    private fun audioTitle(format: Format, index: Int): String {
        val language = languageName(format.language)
        val label = format.label?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            language != null && label != null && !label.equals(language, ignoreCase = true) ->
                "$language · $label"
            language != null -> language
            label != null -> label
            else -> "Pista ${index + 1}"
        }
    }

    private fun audioDetail(format: Format): String? =
        listOfNotNull(audioCodecName(format), channelLabel(format.channelCount))
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" · ")

    private fun audioCodecName(format: Format): String? {
        val codecs = format.codecs?.lowercase(Locale.ROOT).orEmpty()
        val mime = format.sampleMimeType?.lowercase(Locale.ROOT).orEmpty()
        return when {
            codecs.contains("ec-3") || codecs.contains("eac3") || mime.contains("eac3") ->
                "Dolby Digital Plus"
            codecs.contains("ac-3") || codecs.contains("ac3") || mime == "audio/ac3" ->
                "Dolby Digital"
            codecs.contains("mp4a.6b") || codecs.contains("mp3") || mime == "audio/mpeg" ->
                "MP3"
            codecs.contains("mp4a") || mime.contains("mp4a") || mime.contains("aac") ->
                "AAC"
            codecs.contains("opus") || mime.contains("opus") -> "Opus"
            codecs.contains("mpeg-l2") || codecs.contains("mp2") ||
                mime.contains("mpeg-l2") -> "MP2"
            codecs.contains("flac") || mime.contains("flac") -> "FLAC"
            codecs.contains("vorbis") || mime.contains("vorbis") -> "Vorbis"
            codecs.contains("dts") || mime.contains("dts") -> "DTS"
            codecs.contains("alac") || mime.contains("alac") -> "ALAC"
            else -> null
        }
    }

    private fun channelLabel(channels: Int): String? = when {
        channels <= 0 -> null
        channels == 1 -> "Mono"
        channels == 2 -> "Estéreo"
        channels == 6 -> "5.1"
        channels == 8 -> "7.1"
        else -> "$channels canales"
    }

    private fun videoTitle(format: Format): String {
        val width = format.width
        val height = format.height
        return when {
            height >= 4320 -> "8K"
            height >= 2160 || width >= 3840 -> "4K"
            height > 0 -> "${height}p"
            width > 0 -> "${width}p"
            else -> bitrateLabel(bitrateOf(format)) ?: "Calidad"
        }
    }

    private fun videoDetail(format: Format): String? {
        val title = videoTitle(format)
        val parts = ArrayList<String>(2)
        videoCodecName(format)?.let(parts::add)
        val bitrate = bitrateLabel(bitrateOf(format))
        if (bitrate != null && bitrate != title) parts += bitrate
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun videoCodecName(format: Format): String? {
        val text = (format.codecs ?: format.sampleMimeType).orEmpty().lowercase(Locale.ROOT)
        return when {
            text.contains("hev1") || text.contains("hvc1") || text.contains("hevc") -> "HEVC"
            text.contains("av01") || text.contains("av1") -> "AV1"
            text.contains("vp09") || text.contains("vp9") -> "VP9"
            text.contains("vp8") -> "VP8"
            text.contains("avc1") || text.contains("avc3") || text.contains("avc") -> "H.264"
            text.contains("mp4v") -> "MPEG-4"
            else -> null
        }
    }

    private fun bitrateOf(format: Format): Int = when {
        format.bitrate > 0 -> format.bitrate
        format.averageBitrate > 0 -> format.averageBitrate
        else -> format.peakBitrate
    }

    private fun bitrateLabel(bps: Int): String? {
        if (bps <= 0) return null
        if (bps >= 1_000_000) {
            val mbps = bps / 1_000_000.0
            val rounded = mbps.roundToInt()
            val text = if (abs(mbps - rounded) < 0.05) {
                rounded.toString()
            } else {
                String.format(Locale.US, "%.1f", mbps)
            }
            return "$text Mbps"
        }
        return "${(bps / 1000.0).roundToInt()} kbps"
    }
}
