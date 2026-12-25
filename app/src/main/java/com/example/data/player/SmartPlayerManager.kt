package com.example.data.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.example.data.model.BufferMode
import com.example.data.model.StreamCandidate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@OptIn(UnstableApi::class)
class SmartPlayerManager(private val context: Context) {

    companion object {
        private const val CACHE_SIZE_BYTES = 150L * 1024L * 1024L // 150 MB smart disk cache
        // Many IPTV panels reject ExoPlayer's default header. A browser UA plus
        // a Referer derived from the stream host fixes most "source error"
        // cases that only happen a few seconds after playback starts.
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        private const val ALT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
        private const val MAX_ERROR_RETRIES = 3

        @Volatile
        private var simpleCacheInstance: SimpleCache? = null

        @Synchronized
        fun getCache(context: Context): SimpleCache {
            if (simpleCacheInstance == null) {
                val cacheDir = File(context.cacheDir, "iptv_media_cache")
                if (!cacheDir.exists()) {
                    cacheDir.mkdirs()
                }
                val evictor = LeastRecentlyUsedCacheEvictor(CACHE_SIZE_BYTES)
                simpleCacheInstance = SimpleCache(cacheDir, evictor)
            }
            return simpleCacheInstance!!
        }

        fun getCacheSizeBytes(context: Context): Long {
            val cacheDir = File(context.cacheDir, "iptv_media_cache")
            return if (cacheDir.exists()) {
                cacheDir.walkTopDown().filter { it.isFile }.map { it.length() }.sum()
            } else 0L
        }

        fun clearCache(context: Context) {
            try {
                val cacheDir = File(context.cacheDir, "iptv_media_cache")
                if (cacheDir.exists()) {
                    cacheDir.deleteRecursively()
                    cacheDir.mkdirs()
                }
            } catch (_: Exception) {}
        }
    }

    private var exoPlayer: ExoPlayer? = null
    private val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var progressJob: Job? = null

    // Observable so the Compose PlayerView can re-attach after the decoder is
    // released in background (and recreated on resume) without keeping a dead
    // ExoPlayer/Surface binding.
    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _mp2Audio = MutableStateFlow(false)
    val mp2Audio: StateFlow<Boolean> = _mp2Audio.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    private val _playbackEnded = MutableStateFlow(false)
    val playbackEnded: StateFlow<Boolean> = _playbackEnded.asStateFlow()

    private val _videoAspectRatio = MutableStateFlow(0f)
    val videoAspectRatio: StateFlow<Float> = _videoAspectRatio.asStateFlow()

    /** Stream address currently attached, used by the "Otra app" error action. */
    private val _streamUrl = MutableStateFlow<String?>(null)
    val streamUrl: StateFlow<String?> = _streamUrl.asStateFlow()

    private val _streamTitle = MutableStateFlow<String?>(null)
    val streamTitle: StateFlow<String?> = _streamTitle.asStateFlow()

    private var currentBufferMode: BufferMode = BufferMode.SMOOTH_LOW_SPEED
    private var currentStreamUrl: String? = null
    private var currentStartPositionMs: Long = 0L
    private var currentIsLive: Boolean = false
    private var currentTitle: String? = null
    private var currentHeaders: Map<String, String> = emptyMap()
    private var currentPrimaryHeaders: Map<String, String> = emptyMap()
    private var currentBackups: List<StreamCandidate> = emptyList()
    private var currentBackupIndex: Int = 0
    private var retryAttempts: Int = 0
    private var useAlternateSource: Boolean = false
    // Decoder safety net for 4K streams: on a hardware decoder error retry
    // capped to 1080p, and if that still fails move to a backup/alternate
    // source. Video is never retried with a software decoder: CPU decoding of
    // HEVC/AV1 (above all 4K) exhausts memory and crashes TV boxes.
    private var forceFullHdTier: Boolean = false
    // Updated from the stream's tracks (diagnostics / future policy).
    private var currentVideoIs4k: Boolean = false

    fun isAmbilightFixEnabled(): Boolean =
        context.getSharedPreferences("blooders_tv_prefs", Context.MODE_PRIVATE)
            .getBoolean("ambilight_fix", false)

    fun getPlayer(): ExoPlayer {
        if (exoPlayer == null) {
            buildPlayer(currentBufferMode)
        }
        return exoPlayer!!
    }

    fun setBufferMode(bufferMode: BufferMode) {
        if (currentBufferMode != bufferMode) {
            currentBufferMode = bufferMode
            val wasPlaying = exoPlayer?.isPlaying == true
            val currentUrl = currentStreamUrl
            val pos = exoPlayer?.currentPosition ?: 0L
            releasePlayer()
            buildPlayer(bufferMode)
            if (currentUrl != null) {
                playStream(currentUrl, pos, wasPlaying, currentIsLive, currentTitle, currentHeaders)
            }
        }
    }

    private var externalLaunchedForUrl: String? = null

    /** Kept for older callers; the fallback now uses the chosen external app. */
    fun openVlcFallback() = openExternalFallback()

    /** Hands unsupported audio (MP2) or a broken source to the secondary player. */
    fun openExternalFallback() {
        val url = currentStreamUrl ?: return
        if (externalLaunchedForUrl == url) return
        externalLaunchedForUrl = url
        exoPlayer?.pause()
        ExternalPlayerManager.open(context, url, currentTitle ?: "Video")
    }

    private fun checkUnsupportedAudio(tracks: Tracks) {
        val mp2 = tracks.groups.any { group ->
            group.type == C.TRACK_TYPE_AUDIO &&
                (0 until group.length).any { index ->
                    val mime = group.getTrackFormat(index).sampleMimeType.orEmpty()
                        .lowercase(Locale.ROOT)
                    mime == "audio/mpeg-l2" || mime == "audio/mpeg"
                }
        }
        if (mp2) _mp2Audio.value = true
    }

    private fun buildPlayer(bufferMode: BufferMode) {
        // Time thresholds from the user's buffer mode, but memory is bounded
        // by bytes so a high-bitrate 4K stream cannot allocate hundreds of MB
        // in the player allocator and trigger an OOM/native abort.
        val loadControl = PlaybackTuning.loadControl(
            context = context,
            minBufferMs = bufferMode.minBufferMs,
            maxBufferMs = bufferMode.maxBufferMs,
            playbackBufferMs = bufferMode.playbackBufferMs,
            afterRebufferMs = bufferMode.playbackBufferMs * 2
        )

        // Hardware decoders first (Codec2 preferred over legacy OMX) and
        // decoder fallback on: a device that fails its preferred HEVC decoder
        // can retry another hardware decoder instead of freezing the picture.
        // Software video decoding is never offered here; on failure the player
        // drops to the 1080p tier and then to another server.
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(PlaybackTuning.codecSelector())
        val limits = if (forceFullHdTier) {
            PlaybackTuning.fullHdLimits()
        } else {
            PlaybackTuning.videoLimits(context)
        }

        exoPlayer = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(PlaybackTuning.trackSelector(context, limits))
            .setLoadControl(loadControl)
            // Match the panel refresh rate to the content (24/25/50/60 fps)
            // only when the switch is seamless. Without this a 24 fps movie is
            // shown with 3:2 pulldown and looks like it "jumps".
            .setVideoChangeFrameRateStrategy(
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            )
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
            .apply {
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _isBuffering.value = playbackState == Player.STATE_BUFFERING
                        _isPlaying.value = playbackState == Player.STATE_READY && playWhenReady
                        _playbackEnded.value = playbackState == Player.STATE_ENDED

                        if (playbackState == Player.STATE_READY) {
                            // A successful load ends the retry cycle. The next
                            // failure starts again with the primary config.
                            retryAttempts = 0
                            useAlternateSource = false
                            _errorMessage.value = null
                            val d = this@apply.duration
                            _duration.value = if (d > 0) d else 0L
                        }
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        _isPlaying.value = playing
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        currentVideoIs4k = tracks.groups.any { group ->
                            group.type == C.TRACK_TYPE_VIDEO &&
                                (0 until group.length).any { index ->
                                    val format = group.getTrackFormat(index)
                                    PlaybackTuning.is4kVideo(format.width, format.height)
                                }
                        }
                        checkUnsupportedAudio(tracks)
                    }

                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        _videoAspectRatio.value = if (videoSize.height > 0 &&
                            videoSize.width > 0
                        ) {
                            videoSize.width.toFloat() / videoSize.height.toFloat()
                        } else {
                            0f
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        // A player rebuilt by setBufferMode() keeps the old
                        // listener alive for a moment; ignore its late errors.
                        handlePlayerError(this@apply, error)
                    }
                })
            }
        _player.value = exoPlayer
    }

    private fun isHls(url: String): Boolean =
        url.contains(".m3u8", ignoreCase = true)

    private fun requestHeaders(url: String): Map<String, String> {
        val headers = linkedMapOf(
            "Accept" to "*/*",
            "Accept-Language" to "es-ES,es;q=0.9,en;q=0.8",
            "Connection" to "keep-alive"
        )
        val host = runCatching { Uri.parse(url).host }.getOrNull()
        if (!host.isNullOrBlank()) {
            // Streams embedded in a provider's page often require their own
            // host as Referer/Origin. Deriving it avoids a hardcoded domain.
            headers["Referer"] = "https://$host/"
            headers["Origin"] = "https://$host"
        }
        // Connector-provided headers win over the defaults (case-insensitive key match).
        for ((key, value) in currentHeaders) {
            if (key.isBlank() || value.isBlank()) continue
            headers.keys.firstOrNull { it.equals(key, ignoreCase = true) }?.let { headers.remove(it) }
            headers[key] = value
        }
        return headers
    }

    private fun createMediaSource(url: String, alternate: Boolean): MediaSource {
        val headers = requestHeaders(url)
        val customUa = headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            .orEmpty()
            .ifBlank { null }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(
                when {
                    // Connector-mandated UA (signed URLs: Magis/NovaTV, etc.)
                    // must win even on the alternate retry or auth breaks.
                    customUa != null -> customUa
                    alternate -> ALT_USER_AGENT
                    else -> USER_AGENT
                }
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(if (alternate) 15_000 else 10_000)
            .setReadTimeoutMs(if (alternate) 20_000 else 15_000)
            // User-Agent is applied through setUserAgent (so the retry can swap
            // it); keeping it out of the default properties avoids overriding it.
            .setDefaultRequestProperties(
                headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            )

        val base: DataSource.Factory = DefaultDataSource.Factory(context, http)

        // Caching a live playlist serves stale segments and is a frequent cause
        // of "plays a few seconds, then source error". VOD keeps the cache.
        val sourceFactory: DataSource.Factory = if (!currentIsLive && !alternate) {
            CacheDataSource.Factory()
                .setCache(getCache(context))
                .setUpstreamDataSourceFactory(base)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            base
        }

        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .build()

        // One transient segment timeout should not become a visible stall.
        // Live IPTV is retried more aggressively because the playlist keeps
        // moving and a single dropped segment freezes the picture.
        val errorPolicy = DefaultLoadErrorHandlingPolicy(if (currentIsLive) 8 else 3)

        return if (isHls(url)) {
            HlsMediaSource.Factory(sourceFactory)
                .setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
        } else {
            DefaultMediaSourceFactory(sourceFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)
        }
    }

    private fun attachCurrentMedia(positionMs: Long, autoPlay: Boolean) {
        val url = currentStreamUrl ?: return
        try {
            val player = getPlayer()
            player.setMediaSource(createMediaSource(url, useAlternateSource), positionMs)
            player.prepare()
            player.playWhenReady = autoPlay
        } catch (error: Throwable) {
            _isBuffering.value = false
            _errorMessage.value = "No se pudo preparar la fuente: " +
                (error.localizedMessage ?: "error desconocido")
        }
        startProgressUpdates()
    }

    fun playStream(
        url: String,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        isLive: Boolean = false,
        title: String? = null,
        headers: Map<String, String> = emptyMap(),
        backups: List<StreamCandidate> = emptyList(),
        preserveQualityCeiling: Boolean = false
    ) {
        currentStreamUrl = url
        currentIsLive = isLive
        currentTitle = title
        currentHeaders = headers
        currentPrimaryHeaders = headers
        currentBackups = backups.filter { it.url.isNotBlank() && it.url != url }
        currentBackupIndex = 0
        currentStartPositionMs = startPositionMs.coerceAtLeast(0L)
        retryAttempts = 0
        useAlternateSource = false
        if (!preserveQualityCeiling) {
            forceFullHdTier = false
            currentVideoIs4k = false
        }
        externalLaunchedForUrl = null
        _mp2Audio.value = false
        _errorMessage.value = null
        _playbackEnded.value = false
        _streamUrl.value = url
        _streamTitle.value = title
        attachCurrentMedia(currentStartPositionMs, autoPlay)
    }

    private fun handlePlayerError(player: ExoPlayer, error: PlaybackException) {
        if (player !== exoPlayer) return
        _isBuffering.value = false
        _isPlaying.value = false
        val detail = error.localizedMessage?.takeIf { it.isNotBlank() }
            ?: "Error de fuente"

        val playedOrStart = {
            val played = player.currentPosition
            val duration = player.duration
            if (played > 0L && duration > 0L) {
                played.coerceAtMost((duration - 1_000L).coerceAtLeast(0L))
            } else {
                currentStartPositionMs
            }
        }

        // A 4K hardware decoder that cannot handle the stream (10-bit/HDR,
        // unsupported profile...) would otherwise fail on every retry. Step
        // down to 1080p once; if the hardware still rejects it, move on to a
        // backup server or show the error. Never retry video with a software
        // decoder: CPU decoding of HEVC/AV1 (above all 4K) exhausts memory and
        // closes the app natively, which is the RK3576 4K crash.
        var decoderFailedAfterStepDown = false
        if (PlaybackTuning.isDecoderError(error)) {
            if (!forceFullHdTier) {
                forceFullHdTier = true
                _errorMessage.value = "Ajustando la reproducción a 1080p..."
                recreatePlayerAt(playedOrStart())
                return
            }
            decoderFailedAfterStepDown = true
        }

        // Mirror CDNs handed out by the connector (NovaTV/Magis issue one signed
        // token per CDN): walk them before retrying the failed URL. The first
        // CDN can answer 403 while another one streams the same media.
        val backup = currentBackups.getOrNull(currentBackupIndex)
        if (backup != null) {
            currentBackupIndex++
            retryAttempts = 0
            useAlternateSource = false
            externalLaunchedForUrl = null
            val merged = LinkedHashMap(currentPrimaryHeaders)
            for ((key, value) in backup.headers) {
                if (key.isBlank() || value.isBlank()) continue
                merged.keys.firstOrNull { it.equals(key, ignoreCase = true) }?.let { merged.remove(it) }
                merged[key] = value
            }
            currentHeaders = if (backup.headers.isEmpty()) currentPrimaryHeaders else merged
            currentStreamUrl = backup.url
            _streamUrl.value = backup.url
            val played = player.currentPosition
            val duration = player.duration
            val position = if (played > 0L && duration > 0L) {
                played.coerceAtMost((duration - 1_000L).coerceAtLeast(0L))
            } else {
                currentStartPositionMs
            }
            _errorMessage.value =
                "Reintentando con otro servidor (${currentBackupIndex + 1}/${currentBackups.size + 1})..."
            attachCurrentMedia(position, autoPlay = true)
            return
        }

        if (decoderFailedAfterStepDown || retryAttempts >= MAX_ERROR_RETRIES) {
            _errorMessage.value = "$detail. Usa «Otra app» si continúa."
            return
        }

        retryAttempts++
        // Alternate attempt uses a different UA, no cache, longer timeouts and
        // chunkless HLS preparation before the final error is shown.
        useAlternateSource = !useAlternateSource
        val played = player.currentPosition
        val duration = player.duration
        val position = if (played > 0L && duration > 0L) {
            played.coerceAtMost((duration - 1_000L).coerceAtLeast(0L))
        } else {
            currentStartPositionMs
        }
        _errorMessage.value = "Error de fuente. Reintentando ($retryAttempts/$MAX_ERROR_RETRIES)..."
        attachCurrentMedia(position, autoPlay = true)
    }

    /** Play, rebuilding the media source when the player was left idle. */
    private fun resumePlayback() {
        val player = exoPlayer
        if (player == null) {
            currentStreamUrl?.let {
                playStream(
                    it,
                    currentStartPositionMs,
                    true,
                    currentIsLive,
                    currentTitle,
                    currentHeaders,
                    currentBackups.drop(currentBackupIndex),
                    preserveQualityCeiling = true
                )
            }
            return
        }
        if (player.playbackState == Player.STATE_IDLE && currentStreamUrl != null) {
            playStream(
                currentStreamUrl!!,
                currentStartPositionMs,
                true,
                currentIsLive,
                currentTitle,
                currentHeaders,
                currentBackups.drop(currentBackupIndex),
                preserveQualityCeiling = true
            )
        } else {
            player.play()
        }
    }

    private fun startProgressUpdates() {
        progressJob?.cancel()
        progressJob = progressScope.launch {
            while (isActive) {
                val player = exoPlayer
                if (player != null) {
                    _currentPosition.value = player.currentPosition.coerceAtLeast(0L)
                    val d = player.duration
                    if (d > 0L) _duration.value = d
                    _isPlaying.value = player.isPlaying
                }
                delay(1000)
            }
        }
    }

    fun togglePlayPause() {
        val player = exoPlayer
        if (player?.isPlaying == true) {
            player.pause()
        } else {
            resumePlayback()
        }
    }

    fun play() {
        resumePlayback()
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun seekTo(positionMs: Long) {
        exoPlayer?.seekTo(positionMs)
    }

    fun stop() {
        exoPlayer?.stop()
        _isPlaying.value = false
        _isBuffering.value = false
        _playbackEnded.value = false
    }

    fun releasePlayer() {
        progressJob?.cancel()
        progressJob = null
        _player.value = null
        runCatching { exoPlayer?.release() }
        exoPlayer = null
        _isPlaying.value = false
        _isBuffering.value = false
    }

    /**
     * Releases the hardware decoder and its native buffers when the app goes
     * to the background or opens another player activity (native HLS / web),
     * keeping the stream and position so pressing Play rebuilds it. Without
     * this, a paused 4K decoder stayed allocated while the native player
     * created a second one, exhausting the VPU (crash on RK3576 boxes).
     */
    fun suspendForBackground() {
        val active = exoPlayer ?: return
        currentStartPositionMs = runCatching { active.currentPosition }
            .getOrDefault(currentStartPositionMs)
            .coerceAtLeast(0L)
        releasePlayer()
    }

    /** Rebuilds the player keeping the decoder fallback flags and position. */
    private fun recreatePlayerAt(positionMs: Long) {
        val alternate = useAlternateSource
        releasePlayer()
        currentStartPositionMs = positionMs.coerceAtLeast(0L)
        useAlternateSource = alternate
        attachCurrentMedia(currentStartPositionMs, autoPlay = true)
    }
}
