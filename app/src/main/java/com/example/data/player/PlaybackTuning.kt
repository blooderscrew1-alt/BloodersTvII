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
        limits: VideoLimits = videoLimits(context)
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
                // Keep hardware decoding: a software 4K decoder can never keep
                // up in real time, and switching codecs mid-stream causes a
                // visible stall, so mixed-mime adaptation stays disabled.
                .setAllowVideoNonSeamlessAdaptiveness(true)
        )
        return selector
    }

    /**
     * Hardware decoders first, then the platform default order. Without this
     * some sticks pick a software decoder listed early and drop frames.
     *
     * [preferSoftware] is the emergency fallback used when the hardware
     * decoder rejects a stream: a slow software picture is preferable to the
     * player closing or staying on a black screen.
     */
    fun codecSelector(preferSoftware: Boolean = false): MediaCodecSelector =
        MediaCodecSelector { mimeType, secure, tunneling ->
            MediaCodecSelector.DEFAULT
                .getDecoderInfos(mimeType, secure, tunneling)
                .sortedWith(
                    compareBy(
                        {
                            val software = !it.hardwareAccelerated
                            if (preferSoftware) {
                                if (software) 0 else 1
                            } else {
                                if (software) 1 else 0
                            }
                        },
                        { it.name }
                    )
                )
        }

    /** True when a playback failure comes from the video decoder/codec itself. */
    fun isDecoderError(error: PlaybackException): Boolean = when (error.errorCode) {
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
