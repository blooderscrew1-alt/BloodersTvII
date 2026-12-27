package com.example.data.player

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector

/**
 * Device-aware playback tuning for 4K IPTV.
 *
 * 4K streams stutter for three very different reasons:
 *
 *  1. the box selects a software decoder (or the first decoder listed, which is
 *     sometimes a slow one);
 *  2. the box decodes 4K but the panel is 50/60 Hz while the content is 24/25
 *     fps, so every frame is repeated unevenly (judder), not a decoding problem;
 *  3. the box cannot decode 4K at all and keeps re-buffering a rendition it
 *     will never play smoothly.
 *
 * This helper fixes each case:
 *  - hardware decoders are tried first and decoder fallback stays enabled;
 *  - frame-rate matching is enabled by the player (seamless only);
 *  - the track selector picks the best rendition the device can actually
 *    decode, capping to 1080p on weak/budget hardware instead of stuttering.
 */
@OptIn(UnstableApi::class)
object PlaybackTuning {

    const val PREF_NATIVE_MAX_QUALITY = "native_max_quality"

    data class VideoLimits(
        val maxWidth: Int,
        val maxHeight: Int,
        val maxBitrate: Int,
        val maxFrameRate: Int,
        val fourKCapable: Boolean
    )

    private const val FULL_HD_WIDTH = 1920
    private const val FULL_HD_HEIGHT = 1080
    private const val UHD_WIDTH = 3840
    private const val UHD_HEIGHT = 2160
    private const val MIB = 1024L * 1024L
    // Byte ceilings for ExoPlayer's sample allocator. A 45-60 s time buffer of
    // a 4K HDR stream (50-100 Mbps) needs 300-700 MB of native/heap memory and
    // gets the process killed on TV boxes even when the phone/box has "enough"
    // RAM. Capping by bytes keeps a few seconds of 4K buffered while bounding
    // the real memory cost.
    private const val NORMAL_BUFFER_BYTES = 64L * MIB
    private const val LOW_RAM_BUFFER_BYTES = 24L * MIB
    private const val MIN_BUFFER_BYTES = 12L * MIB
    // With time prioritised over the byte target (see loadControl), the loader
    // may overshoot that target only while the forward buffer is below
    // minBufferMs. Keeping minBuffer small (and the back buffer short) bounds
    // that overshoot to ~5-8 s of bitrate instead of 45-60 s, while still
    // letting the buffer fill up to maxBufferMs when memory allows.
    private const val NORMAL_MIN_BUFFER_CAP_MS = 8_000
    private const val LOW_RAM_MIN_BUFFER_CAP_MS = 5_000
    private const val NORMAL_BACK_BUFFER_MS = 2_000
    private const val LOW_RAM_BACK_BUFFER_MS = 1_000

    /** HEVC, AV1 and VP9 are the codecs used by 4K streaming panels. */
    private const val MIME_HEVC = "video/hevc"
    private const val MIME_AV1 = "video/av01"
    private const val MIME_VP9 = "video/x-vnd.on2.vp9"
    private const val MIME_AVC = "video/avc"

    /**
     * Cap used on a 4K-capable box. It is above the usual 4K IPTV bitrate so a
     * normal 4K rendition is never excluded just because of this limit.
     */
    private const val UHD_MAX_BITRATE = 90_000_000

    /** 1080p limit for boxes that cannot decode 4K (or are memory constrained). */
    private const val FULL_HD_MAX_BITRATE = 16_000_000

    /**
     * Maximum-quality limits for the native player option. High enough for any
     * real HLS rendition (8K, high-bitrate 4K, 120 fps) without using extreme
     * Int.MAX_VALUE constraints that can confuse ExoPlayer's track selector,
     * so the resolver and player always pick the highest quality offered by
     * the stream links, exactly like the original embed. If the device cannot
     * decode that rendition, NativeHlsActivity still steps down to
     * 1080p/software on a decoder error instead of closing the app.
     */
    private val MAX_QUALITY_LIMITS = VideoLimits(
        maxWidth = 7680,
        maxHeight = 4320,
        maxBitrate = 500_000_000,
        maxFrameRate = 120,
        fourKCapable = true
    )

    fun maxQualityLimits(): VideoLimits = MAX_QUALITY_LIMITS

    /** Memory/time policy for ExoPlayer's load control (pure, testable). */
    data class LoadControlPolicy(
        val minBufferMs: Int,
        val maxBufferMs: Int,
        val playbackBufferMs: Int,
        val afterRebufferMs: Int,
        val backBufferMs: Int,
        val targetBufferBytes: Int,
        val lowRam: Boolean,
        /**
         * True so the byte target never starves playback: when the buffer
         * falls below minBufferMs the loader continues even if the byte
         * budget is already spent (bounded overshoot of minBufferMs).
         */
        val prioritizeTimeOverSize: Boolean
    )

    /**
     * Converts a time-based buffer request into a memory-bounded policy.
     * [maxBufferMs] stays as the upper time limit, but total sample memory is
     * capped by [targetBufferBytes] so a high-bitrate 4K stream can never
     * allocate hundreds of megabytes in the player allocator.
     */
    internal fun loadControlPolicy(
        maxMemoryBytes: Long,
        lowRam: Boolean,
        minBufferMs: Int,
        maxBufferMs: Int,
        playbackBufferMs: Int,
        afterRebufferMs: Int = playbackBufferMs * 2
    ): LoadControlPolicy {
        val safeMin = minBufferMs.coerceAtLeast(0)
        val safeMax = maxBufferMs.coerceAtLeast(safeMin)
        val safePlayback = playbackBufferMs.coerceAtLeast(0)
        val safeAfter = afterRebufferMs.coerceAtLeast(safePlayback)
        val baseBudget = if (lowRam) LOW_RAM_BUFFER_BYTES else NORMAL_BUFFER_BYTES
        // Never spend more than ~1/8 (or ~1/10 on low-RAM) of the process heap
        // limit on media samples; posters, Compose and the decoder also need it.
        val heapShare = if (maxMemoryBytes > 0L) {
            maxMemoryBytes / (if (lowRam) 10 else 8)
        } else {
            baseBudget
        }
        val budget = minOf(baseBudget, heapShare)
            .coerceIn(MIN_BUFFER_BYTES, NORMAL_BUFFER_BYTES)
        return LoadControlPolicy(
            minBufferMs = safeMin,
            maxBufferMs = safeMax,
            playbackBufferMs = safePlayback,
            afterRebufferMs = safeAfter,
            backBufferMs = if (lowRam) LOW_RAM_BACK_BUFFER_MS else NORMAL_BACK_BUFFER_MS,
            targetBufferBytes = budget.toInt(),
            lowRam = lowRam,
            prioritizeTimeOverSize = true
        )
    }

    fun isLowRamDevice(context: Context): Boolean =
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true

    /**
     * Load control used by every ExoPlayer instance in the app.
     *
     * [LoadControlPolicy.targetBufferBytes] bounds sample memory to ~1/8 of
     * the heap (64 MB / 24 MB low-RAM), but the byte target is only a soft cap:
     * with `setPrioritizeTimeOverSizeThresholds(false)` a stream whose bitrate
     * filled that budget before minBufferMs (4K VOD, high-bitrate 1080p on a
     * small heap) stopped loading at the byte cap, drained to the rebuffer
     * threshold and stalled again every few seconds; the back buffer made it
     * worse by keeping the allocator at the cap. Time is now prioritised over
     * size, the forward overshoot is bounded by capping minBufferMs (5-8 s) and
     * the back buffer is short (1-2 s), so memory stays bounded while playback
     * never starves.
     */
    fun loadControl(
        context: Context,
        minBufferMs: Int,
        maxBufferMs: Int,
        playbackBufferMs: Int,
        afterRebufferMs: Int = playbackBufferMs * 2
    ): DefaultLoadControl {
        val policy = loadControlPolicy(
            maxMemoryBytes = Runtime.getRuntime().maxMemory(),
            lowRam = isLowRamDevice(context),
            minBufferMs = minBufferMs,
            maxBufferMs = maxBufferMs,
            playbackBufferMs = playbackBufferMs,
            afterRebufferMs = afterRebufferMs
        )
        val cap = if (policy.lowRam) LOW_RAM_MIN_BUFFER_CAP_MS else NORMAL_MIN_BUFFER_CAP_MS
        // The rebuffer threshold must never exceed the refill threshold, or a
        // stream that hit the byte cap could not start again after a stall.
        val effectiveMin = policy.minBufferMs
            .coerceAtMost(cap)
            .coerceAtLeast(policy.afterRebufferMs.coerceAtMost(policy.maxBufferMs))
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                effectiveMin,
                policy.maxBufferMs,
                policy.playbackBufferMs,
                policy.afterRebufferMs
            )
            .setBackBuffer(policy.backBufferMs, true)
            .setTargetBufferBytes(policy.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(policy.prioritizeTimeOverSize)
            .build()
    }

    /**
     * Limits used by the native player for every video source. Native playback
     * must match the quality of the original embed, so the per-device cap is
     * never applied here: the stream's highest offered variant is always
     * selected. The legacy [PREF_NATIVE_MAX_QUALITY] preference is kept only
     * for settings backup compatibility and is intentionally ignored.
     */
    @Suppress("UNUSED_PARAMETER")
    fun nativePlayerLimits(context: Context): VideoLimits = maxQualityLimits()

    fun videoLimits(context: Context): VideoLimits {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRam = manager?.isLowRamDevice ?: false
        val ramMb = try {
            val info = ActivityManager.MemoryInfo()
            manager?.getMemoryInfo(info)
            info.totalMem / (1024L * 1024L)
        } catch (_: Throwable) {
            0L
        }
        return limitsFor(
            fourKDecoder = supports4kDecoder(),
            lowRam = lowRam,
            totalRamMb = ramMb
        )
    }

    /**
     * Pure policy so the decision can be unit-tested without a device.
     *
     * 4K needs a hardware HEVC/AV1 decoder, a non-low-RAM build and at least
     * ~1.5 GB of RAM. Below that the player caps to 1080p, which is the
     * difference between "plays smooth" and "buffers every few seconds" on
     * budget boxes.
     */
    internal fun limitsFor(
        fourKDecoder: Boolean,
        lowRam: Boolean,
        totalRamMb: Long
    ): VideoLimits = if (fourKDecoder && !lowRam && totalRamMb >= 1_500L) {
        VideoLimits(
            maxWidth = UHD_WIDTH,
            maxHeight = UHD_HEIGHT,
            maxBitrate = UHD_MAX_BITRATE,
            maxFrameRate = 60,
            fourKCapable = true
        )
    } else {
        fullHdLimits()
    }

    /** Safe 1080p ceiling used when the 4K decoder fails or is unavailable. */
    fun fullHdLimits(): VideoLimits = VideoLimits(
        maxWidth = FULL_HD_WIDTH,
        maxHeight = FULL_HD_HEIGHT,
        maxBitrate = FULL_HD_MAX_BITRATE,
        maxFrameRate = 60,
        fourKCapable = false
    )

    /**
     * Track selector that only allows renditions the device can decode and
     * render. ExoPlayer's default already restricts to the display size, but
     * it does not know whether the SoC really has a 4K HEVC decoder.
     */
    fun trackSelector(
        context: Context,
        limits: VideoLimits = videoLimits(context),
        allowVideoAdaptation: Boolean = false
    ): DefaultTrackSelector {
        val selector = DefaultTrackSelector(context)
        selector.setParameters(
            selector.buildUponParameters()
                .setMaxVideoSize(limits.maxWidth, limits.maxHeight)
                .setMaxVideoBitrate(limits.maxBitrate)
                .setMaxVideoFrameRate(limits.maxFrameRate)
                // If the playlist only offers a rendition above the cap, try it
                // anyway instead of disabling video and showing a black screen.
                .setExceedVideoConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(true)
                // By default only seamless renditions (same codec/resolution)
                // may switch mid-playback. Re-initialising MediaCodec for
                // another resolution/codec is what produced periodic green or
                // corrupted frames on several TV boxes.
                //
                // The native player enables [allowVideoAdaptation] when it
                // plays an adaptive master (for example HLS masters whose
                // audio is a separate rendition): with this disabled ExoPlayer
                // locks to the highest rendition and, if the connection cannot
                // sustain it, stays buffering forever instead of stepping down
                // to a lower resolution.
                .setAllowVideoNonSeamlessAdaptiveness(allowVideoAdaptation)
                // Mixed codec adaptation stays disabled: switching codecs at
                // runtime is the riskiest case for MediaCodec re-init.
                .setAllowVideoMixedMimeTypeAdaptiveness(false)
        )
        return selector
    }

    /**
     * Hardware decoders first, then the platform default order. The vendor's
     * own order inside each group is kept (stable sort): reordering decoders
     * alphabetically could pick a secondary/legacy decoder that outputs green
     * or blocky frames on some Amlogic/Allwinner boxes.
     *
     * [preferSoftware] is kept only for compatibility with tests/legacy
     * callers. The players never use it for video: CPU decoding of HEVC/AV1
     * (especially 4K) exhausts memory and crashes the process on TV boxes.
     * When the hardware decoder rejects a stream the player steps down in
     * resolution or switches server instead.
     */
    fun codecSelector(preferSoftware: Boolean = false): MediaCodecSelector =
        MediaCodecSelector { mimeType, secure, tunneling ->
            val infos = MediaCodecSelector.DEFAULT
                .getDecoderInfos(mimeType, secure, tunneling)
            // Never let ExoPlayer's automatic decoder fallback drop a 4K video
            // to a software decoder: CPU decoding of 4K HEVC/AV1 exhausts
            // memory and crashes the process on TV boxes. Normal playback only
            // offers hardware video decoders; software is used only on the
            // explicit fallback retry (preferSoftware = true, never for 4K).
            val candidates = if (!preferSoftware &&
                mimeType.startsWith("video/", ignoreCase = true)
            ) {
                infos.filter { it.hardwareAccelerated }
            } else {
                infos
            }
            // sortedBy is stable: within the same priority the vendor order is
            // preserved. Modern Codec2 (`c2.rk.*`) decoders are tried before the
            // legacy OMX ones (`OMX.rk.*`): on Rockchip boxes (RK3576 included)
            // the legacy OMX 4K path is the one that locks up/crashes the VPU.
            candidates.sortedBy { info ->
                decoderSortKey(
                    name = info.name,
                    hardwareAccelerated = info.hardwareAccelerated,
                    preferSoftware = preferSoftware,
                    isVideo = mimeType.startsWith("video/", ignoreCase = true)
                )
            }
        }

    internal fun decoderSortKey(
        name: String,
        hardwareAccelerated: Boolean,
        preferSoftware: Boolean,
        isVideo: Boolean
    ): Int {
        if (!isVideo) {
            val software = !hardwareAccelerated
            return if (preferSoftware) {
                if (software) 0 else 1
            } else {
                if (software) 1 else 0
            }
        }
        if (!hardwareAccelerated) return if (preferSoftware) 0 else 100
        if (preferSoftware) return 1
        val legacyOmx = name.startsWith("OMX.", ignoreCase = true)
        return if (legacyOmx) 10 else 0
    }

    /** True when a track uses 4K dimensions (UHD or DCI 4K). */
    fun is4kVideo(width: Int, height: Int): Boolean =
        width >= UHD_WIDTH || height >= UHD_HEIGHT

    /** True when a playback failure comes from the video decoder/codec itself. */
    fun isDecoderError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> true
        else -> false
    }

    /**
     * True when the device exposes a hardware decoder that can handle 4K H.264,
     * HEVC, AV1 or VP9 at 30 fps, the baseline for streaming 4K panels.
     */
    fun supports4kDecoder(): Boolean =
        hasHardwareDecoder(MIME_HEVC, UHD_WIDTH, UHD_HEIGHT, 30) ||
            hasHardwareDecoder(MIME_AV1, UHD_WIDTH, UHD_HEIGHT, 30) ||
            hasHardwareDecoder(MIME_VP9, UHD_WIDTH, UHD_HEIGHT, 30) ||
            hasHardwareDecoder(MIME_AVC, UHD_WIDTH, UHD_HEIGHT, 30)

    private fun hasHardwareDecoder(
        mimeType: String,
        width: Int,
        height: Int,
        fps: Int
    ): Boolean = try {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { info ->
            if (info.isEncoder) return@any false
            if (info.supportedTypes.none { it.equals(mimeType, ignoreCase = true) }) {
                return@any false
            }
            if (!isHardwareAccelerated(info)) return@any false
            val capabilities = try {
                info.getCapabilitiesForType(mimeType)
            } catch (_: Throwable) {
                null
            } ?: return@any false
            val video = capabilities.videoCapabilities ?: return@any false
            if (!video.isSizeSupported(width, height)) return@any false
            try {
                video.areSizeAndRateSupported(width, height, fps.toDouble())
            } catch (_: Throwable) {
                true
            }
        }
    } catch (_: Throwable) {
        false
    }

    private fun isHardwareAccelerated(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.isHardwareAccelerated
        } else {
            val name = info.name
            !name.startsWith("OMX.google") && !name.startsWith("c2.android")
        }

    /** Short description shown in Ajustes so the user knows what to expect. */
    fun summary(context: Context): String {
        val limits = videoLimits(context)
        if (limits.fourKCapable) {
            return "4K compatible · HEVC por hardware · hasta 3840×2160"
        }
        val tv = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return if (tv) {
            "Equipo sin 4K por hardware · se reproducirá 1080p fluido automáticamente"
        } else {
            "Equipo sin decodificador 4K · se reproducirá 1080p fluido automáticamente"
        }
    }
}
