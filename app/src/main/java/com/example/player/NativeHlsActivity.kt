package com.example.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.VideoFitMode
import com.example.data.nativeplayer.NativeHlsResolver
import com.example.data.nativeplayer.NativeServerGroup
import com.example.data.nativeplayer.NativeStreamCandidate
import com.example.data.nativeplayer.UnlimplayResolver
import com.example.data.nativeplayer.groupNativeServers
import com.example.data.network.HttpClients
import com.example.data.player.ExternalPlayerManager
import com.example.data.player.FourKGate
import com.example.data.player.PlaybackTuning
import com.example.data.player.PlayerTrackOption
import com.example.data.player.PlayerTrackOptions
import com.example.ui.components.shareVideoLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Native HLS player used as a fallback for old WebViews. It avoids loading
 * the provider's JavaScript at all.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class NativeHlsActivity : Activity() {
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var lastBackPressAt: Long = 0L
    private var shareDialog: AlertDialog? = null
    // Audio track / video quality selector (same policy as SmartPlayerManager).
    private var tracksDialog: AlertDialog? = null
    // Server selector: lists the servers/languages the selected source offers.
    private var serverDialog: AlertDialog? = null
    private var currentTracks: Tracks = Tracks.EMPTY
    private var activeLimits: PlaybackTuning.VideoLimits? = null
    private var videoFitMode = VideoFitMode.AUTO
    private var videoAspectRatio = 0f
    // Kept so the decoder can be released while in the background and the
    // stream rebuilt at the same position when the activity returns.
    private var playbackUrl: String? = null
    private var playbackReferer: String = "https://vimeos.net/"
    private var playbackUserAgent: String = ""
    // Ordered server/link list resolved by the provider (language + quality
    // priority). When the current link fails and header retries do not help,
    // the player moves to the next candidate at the same position.
    private var candidates: List<NativeStreamCandidate> = emptyList()
    private var candidateIndex = 0
    private var resumePositionMs = 0L
    private var retryAttempts = 0
    private var useAlternateHeaders = false
    // Fresh-link recovery: provider tokens can expire after several minutes of
    // playback. When every candidate is exhausted, re-resolve the original
    // provider page once or twice and continue at the same position.
    private var refreshPage = ""
    private var refreshReferer = ""
    private var refreshMode = ""
    private var refreshAttempts = 0
    private var refreshing = false
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // Stall watchdog: detects a player stuck in BUFFERING with no error event
    // (dead TCP connection, overloaded decoder...) that would otherwise leave
    // the spinner on screen forever.
    private val watchdogHandler = Handler(Looper.getMainLooper())
    private var bufferingSince = 0L
    private var frozenSince = 0L
    private var lastStallRecoveryAt = 0L
    private var lastWatchPosition = -1L
    private var lastWatchState = -1
    private var readySince = 0L
    private val watchdogRunnable = object : Runnable {
        override fun run() {
            watchdogHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            checkPlaybackHealth()
        }
    }
    // 4K safety net: if the hardware decoder rejects the stream, cap the track
    // selection to 1080p and move down the variant ladder / next server. Video
    // is never retried with a software decoder: CPU decoding of HEVC/AV1 (and
    // especially 4K) exhausts memory and crashes Rockchip/Amlogic boxes.
    private var reducedQuality = false
    private var errorLabel: TextView? = null
    // Title and top-right buttons: shown on any physical key/touch, hidden
    // automatically after a few seconds of inactivity so they never cover the
    // video (same behavior as the ExoPlayer controller).
    private val overlayViews = mutableListOf<View>()
    private val overlayHandler = Handler(Looper.getMainLooper())
    private val hideOverlayRunnable = Runnable { hideOverlay() }
    private val baseLimits by lazy { PlaybackTuning.nativePlayerLimits(applicationContext) }
    // Remote-control media buttons arrive through the active media session,
    // not through dispatchKeyEvent, so this keeps the hardware keys working.
    private var mediaSession: android.media.session.MediaSession? = null
    // 4K safety gate: the hardware decoder is not created for a 4K source until
    // the user has chosen between an external app and trying in-app.
    private var fourKDialog: AlertDialog? = null
    private var fourKApproved = false
    private val fourKVerdicts = mutableMapOf<String, Boolean>()
    private val gateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var gateJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mediaSession = PlayerMediaSession.create(this) { event ->
            dispatchKeyEvent(event)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        candidates = candidatesFromIntent()
        refreshPage = intent.getStringExtra(EXTRA_REFRESH_PAGE).orEmpty()
        refreshReferer = intent.getStringExtra(EXTRA_REFRESH_REFERER).orEmpty()
        refreshMode = intent.getStringExtra(EXTRA_REFRESH_MODE).orEmpty()
        val url = candidates.firstOrNull()?.url.orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val referer = candidates.firstOrNull()?.referer.orEmpty()
            .ifBlank { "https://vimeos.net/" }
        val userAgent = candidates.firstOrNull()?.userAgent.orEmpty()
            .ifBlank { DEFAULT_UA }
        if (url.isBlank()) {
            finish()
            return
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val prefs = getSharedPreferences("blooders_tv_prefs", MODE_PRIVATE)
        videoFitMode = VideoFitMode.fromId(prefs.getString("video_fit_mode", "auto"))
        // Android 14+ always uses SurfaceView: the TextureView layer aborts in
        // HWUI's GL backend with the decoder's YUV hardware buffers.
        val ambilightFix = com.example.data.player.AmbilightFix.isEnabled(this)
        val playerView = if (ambilightFix) {
            LayoutInflater.from(this)
                .inflate(com.example.R.layout.view_player_texture, null) as PlayerView
        } else {
            PlayerView(this)
        }
        playerView.apply {
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            if (ambilightFix) {
                setLayerType(View.LAYER_TYPE_NONE, null)
            }
        }
        this.playerView = playerView
        root.addView(playerView)
        if (title.isNotBlank()) {
            val label = TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 15f
                setShadowLayer(6f, 0f, 2f, Color.BLACK)
                setPadding(28, 22, 28, 12)
            }
            overlayViews += label
            root.addView(
                label,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START
                )
            )
        }

        val shareButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_share)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Compartir video"
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(18, 18, 18, 18)
            setOnClickListener { showShareDialog(playbackUrl.orEmpty(), title.ifBlank { "Video" }) }
            setOnFocusChangeListener { view, focused ->
                view.setBackgroundColor(if (focused) 0x33CCFF00 else Color.TRANSPARENT)
                view.scaleX = if (focused) 1.12f else 1f
                view.scaleY = if (focused) 1.12f else 1f
            }
        }
        root.addView(
            shareButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { topMargin = 10; rightMargin = 18 }
        )
        overlayViews += shareButton

        val fitButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_crop)
            setColorFilter(
                if (videoFitMode.isActive) Color.WHITE else Color.LTGRAY
            )
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Sin barras negras: ${videoFitMode.label}"
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(18, 18, 18, 18)
            setOnClickListener { showVideoFitDialog() }
            setOnFocusChangeListener { view, focused ->
                view.setBackgroundColor(if (focused) 0x33CCFF00 else Color.TRANSPARENT)
                view.scaleX = if (focused) 1.12f else 1f
                view.scaleY = if (focused) 1.12f else 1f
            }
        }
        root.addView(
            fitButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { topMargin = 10; rightMargin = 82 }
        )
        overlayViews += fitButton

        val externalButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_view)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Abrir en otra app"
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(18, 18, 18, 18)
            setOnClickListener {
                player?.pause()
                ExternalPlayerManager.open(
                    this@NativeHlsActivity,
                    playbackUrl.orEmpty(),
                    title.ifBlank { "Video" },
                    manual = true
                )
            }
            setOnFocusChangeListener { view, focused ->
                view.setBackgroundColor(if (focused) 0x33CCFF00 else Color.TRANSPARENT)
                view.scaleX = if (focused) 1.12f else 1f
                view.scaleY = if (focused) 1.12f else 1f
            }
        }
        root.addView(
            externalButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { topMargin = 10; rightMargin = 146 }
        )
        overlayViews += externalButton

        val tracksButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_sort_by_size)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Pistas de audio y calidad"
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(18, 18, 18, 18)
            setOnClickListener { showTrackSelectionDialog() }
            setOnFocusChangeListener { view, focused ->
                view.setBackgroundColor(if (focused) 0x33CCFF00 else Color.TRANSPARENT)
                view.scaleX = if (focused) 1.12f else 1f
                view.scaleY = if (focused) 1.12f else 1f
            }
        }
        root.addView(
            tracksButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { topMargin = 10; rightMargin = 210 }
        )
        overlayViews += tracksButton

        // Server selector: shows the servers/languages the selected source
        // offers and lets the user switch to another one keeping the position.
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val serversButton = TextView(this).apply {
            text = "Servidores"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCC18232E.toInt())
            setPadding(dp(14), dp(9), dp(14), dp(9))
            contentDescription = "Elegir otro servidor"
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { showServerSelectionDialog() }
            setOnFocusChangeListener { view, focused ->
                val tv = view as TextView
                view.setBackgroundColor(
                    if (focused) 0xFFCCFF00.toInt() else 0xCC18232E.toInt()
                )
                tv.setTextColor(if (focused) Color.BLACK else Color.WHITE)
                view.scaleX = if (focused) 1.08f else 1f
                view.scaleY = if (focused) 1.08f else 1f
            }
        }
        root.addView(
            serversButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { topMargin = 6; rightMargin = 290 }
        )
        overlayViews += serversButton

        val label = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setBackgroundColor(0x99000000.toInt())
            setPadding(28, 18, 28, 18)
            visibility = View.GONE
        }
        errorLabel = label
        root.addView(
            label,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { leftMargin = 32; rightMargin = 32 }
        )
        setContentView(root)
        showOverlay()

        playbackUrl = url
        playbackReferer = referer
        playbackUserAgent = userAgent
        // createPlayer() is deferred to onStart(), which first runs the 4K gate.
    }

    /**
     * Entry point for every playback start: checks whether the current
     * candidate is 4K before building ExoPlayer, so the hardware decoder is
     * never initialised for a stream that could close the app.
     */
    private fun startPlaybackWithGate() {
        val url = playbackUrl ?: return
        if (fourKDialog?.isShowing == true) return
        val candidate = candidates.getOrNull(candidateIndex)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (fourKApproved) {
            createPlayer(resumePositionMs)
            return
        }
        val cached = fourKVerdicts[url]
        if (cached != null) {
            if (cached) showFourKDialog(url, title) else createPlayer(resumePositionMs)
            return
        }
        gateJob?.cancel()
        val known4k = candidate?.is4k == true || FourKGate.labelIndicates4k(title, url)
        // A concrete rendition cannot reveal its resolution by itself; a direct
        // or master link can still be a playlist that advertises 4K variants.
        val canProbe = candidate == null ||
            candidate.label == NativeHlsResolver.LABEL_MASTER ||
            candidate.label == NativeHlsResolver.LABEL_DIRECT ||
            candidate.label.isBlank()
        gateJob = gateScope.launch {
            val is4k = if (known4k) {
                true
            } else if (canProbe) {
                val headers = buildMap {
                    val referer = candidate?.referer.orEmpty().ifBlank { playbackReferer }
                    val userAgent = candidate?.userAgent.orEmpty().ifBlank { playbackUserAgent }
                    if (referer.isNotBlank()) put("Referer", referer)
                    if (userAgent.isNotBlank()) put("User-Agent", userAgent)
                    val cookie = candidate?.cookie.orEmpty()
                    if (cookie.isNotBlank()) put("Cookie", cookie)
                }
                withContext(Dispatchers.IO) {
                    FourKGate.probeHlsAdvertises4k(url, headers)
                }
            } else {
                false
            }
            if (isFinishing || isDestroyed) return@launch
            if (fourKVerdicts.size > 64) fourKVerdicts.clear()
            fourKVerdicts[url] = is4k
            if (is4k) showFourKDialog(url, title) else createPlayer(resumePositionMs)
        }
    }

    /**
     * Offers the external player before a 4K stream reaches the in-app decoder.
     * The safe option ("Abrir con otra app") gets the initial focus so a stray
     * OK on the remote does not start the 4K playback.
     */
    private fun showFourKDialog(url: String, title: String) {
        if (isFinishing || isDestroyed) return
        fourKDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle("Stream 4K detectado")
            .setMessage(
                "Este contenido es 4K y puede cerrar la app en este dispositivo. " +
                    "Se recomienda abrirlo con otra app (VLC, XPlayer, MX Player…)."
            )
            .setPositiveButton("Abrir con otra app") { d, _ ->
                d.dismiss()
                fourKDialog = null
                ExternalPlayerManager.open(
                    this,
                    url,
                    title.ifBlank { "Video" },
                    manual = true
                )
                finish()
            }
            .setNegativeButton("Intentar aquí") { d, _ ->
                d.dismiss()
                fourKDialog = null
                fourKApproved = true
                createPlayer(resumePositionMs)
            }
            .setNeutralButton("Cancelar") { d, _ ->
                d.dismiss()
                fourKDialog = null
                finish()
            }
            .setOnCancelListener {
                fourKDialog = null
                finish()
            }
            .create()
        fourKDialog = dialog
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.requestFocus()
    }

    private fun createPlayer(startPositionMs: Long = resumePositionMs) {
        val url = playbackUrl ?: return
        resumePositionMs = startPositionMs.coerceAtLeast(0L)
        errorLabel?.visibility = View.GONE
        // Time buffer for CDN hiccups, bounded by bytes in PlaybackTuning so a
        // high-bitrate 4K stream cannot allocate hundreds of MB. minBufferMs
        // is kept short (6 s / 4 s low-RAM): with the byte target, a longer
        // refill threshold than the budget can hold made the player stop
        // loading at the cap and stall every few seconds.
        val lowRam = PlaybackTuning.isLowRamDevice(this)
        val loadControl = PlaybackTuning.loadControl(
            context = this,
            minBufferMs = if (lowRam) 4_000 else 6_000,
            maxBufferMs = if (lowRam) 25_000 else 45_000,
            playbackBufferMs = 1_200,
            afterRebufferMs = if (lowRam) 2_000 else 3_000
        )
        val exo = try {
            // Same device tuning as the IPTV player: hardware decoders first,
            // decoder fallback enabled, adaptive cap to 1080p on non-4K boxes
            // and seamless frame-rate matching.
            val renderersFactory = DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(PlaybackTuning.codecSelector())
            val limits = if (reducedQuality) {
                PlaybackTuning.fullHdLimits()
            } else {
                baseLimits
            }
            // A new selector starts without overrides; the 1080p fallback and
            // the device limits are enforced again when the user picks a video
            // quality (see applyTrackSelection).
            activeLimits = limits
            currentTracks = Tracks.EMPTY
            ExoPlayer.Builder(this, renderersFactory)
                // Fixed variants are single-rendition playlists, so allowing
                // adaptive switching is a no-op for them. Adaptive masters
                // (e.g. separate-audio HLS) need it to lower the resolution
                // when the connection cannot sustain the top rendition instead
                // of staying stuck buffering.
                .setTrackSelector(
                    PlaybackTuning.trackSelector(
                        this,
                        limits,
                        allowVideoAdaptation = true
                    )
                )
                .setLoadControl(loadControl)
                .setVideoChangeFrameRateStrategy(
                    C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
                )
                .build()
        } catch (error: Throwable) {
            showError("No se pudo iniciar el reproductor: " +
                (error.localizedMessage ?: "error desconocido"))
            return
        }
        player = exo
        playerView?.player = exo
        applyVideoFit()

        val candidate = candidates.getOrNull(candidateIndex)
        val candidateReferer = candidate?.referer?.ifBlank { playbackReferer } ?: playbackReferer
        val candidateUserAgent = candidate?.userAgent?.ifBlank { playbackUserAgent } ?: playbackUserAgent
        val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
        val effectiveUserAgent = if (useAlternateHeaders) {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
        } else {
            candidateUserAgent
        }
        val effectiveReferer = if (useAlternateHeaders && !host.isNullOrBlank()) {
            "https://$host/"
        } else {
            candidateReferer
        }
        // OkHttp instead of DefaultHttpDataSource: reuses connections, retries
        // idempotent GETs and resolves IPv4 first (the shared API tuning),
        // which stops the silent network stalls seen after a few minutes on
        // TV boxes with broken IPv6 routes.
        val requestProperties = linkedMapOf(
            "Referer" to effectiveReferer,
            "Origin" to effectiveReferer.trimEnd('/'),
            "Accept" to "*/*"
        )
        // TukiPlay's proxy stream is bound to the PHPSESSID cookie created
        // while resolving the embed; the CDN fallback needs no cookie.
        if (!useAlternateHeaders) {
            val cookie = candidate?.cookie.orEmpty()
            if (cookie.isNotBlank()) requestProperties["Cookie"] = cookie
        }
        val http = OkHttpDataSource.Factory(HttpClients.stream)
            .setUserAgent(effectiveUserAgent)
            .setDefaultRequestProperties(requestProperties)
        val source = HlsMediaSource.Factory(http)
            .setAllowChunklessPreparation(true)
            // Retry transient segment/playlist failures a few times with
            // backoff before surfacing an error to the activity.
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(5))
            .createMediaSource(MediaItem.fromUri(url))
        exo.setMediaSource(source, resumePositionMs)
        bufferingSince = 0L
        readySince = 0L
        lastWatchPosition = -1L
        lastWatchState = -1
        exo.addListener(object : androidx.media3.common.Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (player === exo) currentTracks = tracks
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_READY) {
                    // Do not clear retryAttempts here: a stream that becomes
                    // READY and stalls again two seconds later would loop
                    // forever. The watchdog clears them after sustained
                    // healthy playback.
                    readySince = SystemClock.elapsedRealtime()
                    bufferingSince = 0L
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (player !== exo) return
                android.util.Log.e("NativeHls", "error", error)
                val position = exo.currentPosition.coerceAtLeast(0L)
                if (PlaybackTuning.isDecoderError(error)) {
                    // Every native stream starts at its highest offered quality.
                    // If the hardware cannot decode it (10-bit/HDR profile the
                    // vendor decoder rejects, 4K rendition on a weaker box...),
                    // step down to 1080p and to the next lower rendition. Never
                    // retry video with a software decoder: CPU decoding of 4K
                    // HEVC/AV1 exhausts memory and closes the app natively.
                    if (stepDownForDecoderError(position)) return
                }
                handleTransportFailure(position)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoAspectRatio = if (videoSize.width > 0 && videoSize.height > 0) {
                    videoSize.width.toFloat() / videoSize.height.toFloat()
                } else {
                    0f
                }
                applyVideoFit()
            }
        })
        try {
            exo.prepare()
            exo.playWhenReady = true
        } catch (error: Throwable) {
            showError("No se pudo preparar la fuente: " +
                (error.localizedMessage ?: "error desconocido"))
        }
        watchdogHandler.removeCallbacks(watchdogRunnable)
        watchdogHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
    }

    /**
     * A decoder error means the current rendition cannot be decoded. When the
     * current candidate is a fixed rendition of the quality ladder, advances to
     * the next lower rendition (a fixed variant cannot be lowered by the track
     * selector itself). Otherwise lowers the selector to 1080p. Returns false
     * when the quality was already reduced so the caller moves to the next
     * server/candidate instead of retrying the same stream.
     */
    private fun stepDownForDecoderError(positionMs: Long): Boolean {
        val current = candidates.getOrNull(candidateIndex)
        val nextIndex = candidateIndex + 1
        // While walking the fixed quality ladder, always move to the next lower
        // rendition on a decode failure: the selector cannot lower a fixed URL.
        if (current?.label == NativeHlsResolver.LABEL_QUALITY &&
            nextIndex < candidates.size
        ) {
            reducedQuality = true
            candidateIndex = nextIndex
            playbackUrl = candidates[nextIndex].url
            retryAttempts = 0
            useAlternateHeaders = false
            Toast.makeText(
                this@NativeHlsActivity,
                "Ajustando la reproducción a 1080p...",
                Toast.LENGTH_SHORT
            ).show()
            recreatePlayer(positionMs)
            return true
        }
        if (reducedQuality) return false
        reducedQuality = true
        Toast.makeText(
            this@NativeHlsActivity,
            "Ajustando la reproducción a 1080p...",
            Toast.LENGTH_SHORT
        ).show()
        recreatePlayer(positionMs)
        return true
    }

    /**
     * Network/link failure recovery shared by ExoPlayer errors and the stall
     * watchdog. Fixed renditions of the quality ladder are abandoned quickly in
     * favour of the next lower rendition (so a heavy variant the device or
     * connection cannot sustain never blocks the rest of the ladder). Direct
     * and master links are retried once with alternate headers before moving
     * to the next resolved candidate. When every candidate is exhausted the
     * provider page is re-resolved (expired token).
     */
    private fun handleTransportFailure(positionMs: Long) {
        if (refreshing) return
        val current = candidates.getOrNull(candidateIndex)
        val needsExactHeaders = current?.exactHeaders == true || !current?.cookie.isNullOrBlank()
        if (retryAttempts < 1 && current?.label != NativeHlsResolver.LABEL_QUALITY &&
            !needsExactHeaders
        ) {
            // Try the same direct/master link with alternate headers first.
            // Providers that hand over exact headers (TukiPlay) skip this:
            // replacing their Referer/Origin/User-Agent or dropping their
            // session cookie can only make the request fail.
            retryAttempts++
            useAlternateHeaders = true
            recreatePlayer(positionMs)
            return
        }
        val nextIndex = candidateIndex + 1
        if (nextIndex < candidates.size) {
            // Next lower rendition of the same server, the server's master, or
            // the next resolved server/link, keeping the playback position.
            candidateIndex = nextIndex
            playbackUrl = candidates[nextIndex].url
            retryAttempts = 0
            useAlternateHeaders = false
            Toast.makeText(
                this@NativeHlsActivity,
                "El enlace falló, probando otro servidor...",
                Toast.LENGTH_SHORT
            ).show()
            recreatePlayer(positionMs)
            return
        }
        if (refreshCandidatesIfPossible(positionMs)) return
        showError(
            "No se pudo reproducir este contenido. " +
                "Usa «Otra app» si continúa."
        )
    }

    /**
     * Re-resolves the original provider page off the main thread and restarts
     * playback at the same position with the fresh links. Returns false when
     * there is no page to refresh or the retry budget is exhausted.
     */
    private fun refreshCandidatesIfPossible(positionMs: Long): Boolean {
        val page = refreshPage
        val mode = refreshMode
        if (page.isBlank() || mode.isBlank()) return false
        if (refreshAttempts >= MAX_REFRESH_ATTEMPTS || refreshing) return false
        refreshAttempts++
        refreshing = true
        val limits = baseLimits
        val referer = refreshReferer
        Toast.makeText(this, "Renovando enlace...", Toast.LENGTH_SHORT).show()
        refreshScope.launch {
            val fresh: List<NativeStreamCandidate> = withContext(Dispatchers.IO) {
                try {
                    when (mode) {
                        REFRESH_TMDB -> NativeHlsResolver.resolveTmdbEmbedAll(page, referer, limits)
                        REFRESH_UNLIMPLAY -> UnlimplayResolver
                            .resolveCandidates(page, limits)
                            .map {
                                NativeStreamCandidate(
                                    it.url,
                                    it.referer,
                                    it.userAgent,
                                    it.label,
                                    it.is4k,
                                    serverId = it.serverId,
                                    serverName = it.serverName
                                )
                            }
                        else -> NativeHlsResolver.resolveAll(page, limits)
                    }
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            refreshing = false
            if (isFinishing || isDestroyed) return@launch
            if (fresh.isEmpty()) {
                showError(
                    "No se pudo reproducir este contenido. " +
                        "Usa «Otra app» si continúa."
                )
                return@launch
            }
            candidates = fresh.filter { it.isPlayable() }.distinctBy { it.url }
            if (candidates.isEmpty()) {
                showError(
                    "No se pudo reproducir este contenido. " +
                        "Usa «Otra app» si continúa."
                )
                return@launch
            }
            // If the maximum rendition already failed, resume one step down the
            // fresh ladder (the next lower variant, or the master when only one
            // rendition exists) instead of retrying the maximum rendition again.
            val firstIndex = if (reducedQuality &&
                candidates.first().label == NativeHlsResolver.LABEL_QUALITY
            ) {
                1.coerceAtMost(candidates.lastIndex)
            } else {
                0
            }
            candidateIndex = firstIndex
            playbackUrl = candidates.getOrNull(candidateIndex)?.url
            retryAttempts = 0
            useAlternateHeaders = false
            recreatePlayer(positionMs)
        }
        return true
    }

    /**
     * Runs every few seconds. Clears the retry budget only after sustained
     * healthy playback, and recovers when the player has been stuck buffering
     * (or frozen while "playing") for longer than STALL_TIMEOUT_MS without an
     * error event.
     */
    private fun checkPlaybackHealth() {
        val exo = player ?: return
        if (refreshing) return
        // Once the final error is shown there is nothing to recover; avoid
        // repeating toasts while the failed player still reports BUFFERING.
        if (errorLabel?.visibility == View.VISIBLE) return
        val now = SystemClock.elapsedRealtime()
        val state = exo.playbackState
        val position = exo.currentPosition.coerceAtLeast(0L)
        val wantsPlay = exo.playWhenReady
        when {
            state == androidx.media3.common.Player.STATE_READY && wantsPlay && exo.isPlaying -> {
                bufferingSince = 0L
                if (readySince == 0L) readySince = now
                val advanced = position != lastWatchPosition
                if (advanced) {
                    frozenSince = 0L
                    if (now - readySince >= HEALTHY_PLAY_MS &&
                        (retryAttempts > 0 || useAlternateHeaders || refreshAttempts > 0)
                    ) {
                        retryAttempts = 0
                        useAlternateHeaders = false
                        refreshAttempts = 0
                    }
                } else {
                    if (frozenSince == 0L) {
                        frozenSince = now
                    } else if (now - frozenSince >= STALL_TIMEOUT_MS) {
                        frozenSince = 0L
                        recoverFromStall(position, now)
                    }
                }
            }
            state == androidx.media3.common.Player.STATE_BUFFERING && wantsPlay -> {
                readySince = 0L
                frozenSince = 0L
                if (bufferingSince == 0L) {
                    bufferingSince = now
                } else if (now - bufferingSince >= STALL_TIMEOUT_MS) {
                    bufferingSince = 0L
                    recoverFromStall(position, now)
                }
            }
            else -> {
                readySince = 0L
                bufferingSince = 0L
                frozenSince = 0L
            }
        }
        lastWatchPosition = position
    }

    private fun recoverFromStall(positionMs: Long, now: Long) {
        if (refreshing) return
        if (now - lastStallRecoveryAt < MIN_RECOVERY_INTERVAL_MS) return
        lastStallRecoveryAt = now
        android.util.Log.w(
            "NativeHls",
            "Stall detected at ${positionMs}ms; recovering (candidate $candidateIndex)"
        )
        Toast.makeText(
            this@NativeHlsActivity,
            "La reproducción se detuvo, reconectando...",
            Toast.LENGTH_SHORT
        ).show()
        handleTransportFailure(positionMs)
    }

    private fun recreatePlayer(positionMs: Long) {
        tracksDialog?.dismiss()
        tracksDialog = null
        playerView?.player = null
        runCatching { player?.release() }
        player = null
        currentTracks = Tracks.EMPTY
        activeLimits = null
        resumePositionMs = positionMs.coerceAtLeast(0L)
        startPlaybackWithGate()
    }

    private fun showError(message: String) {
        errorLabel?.text = message
        errorLabel?.visibility = View.VISIBLE
        showOverlay(autoHide = false)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun applyVideoFit() {
        val screenAspect = if (resources.displayMetrics.heightPixels > 0) {
            resources.displayMetrics.widthPixels.toFloat() /
                resources.displayMetrics.heightPixels.toFloat()
        } else {
            16f / 9f
        }
        val resizeMode = when (videoFitMode) {
            VideoFitMode.AUTO -> if (videoAspectRatio > 0f &&
                abs(videoAspectRatio - screenAspect) > 0.06f
            ) {
                AspectRatioFrameLayout.RESIZE_MODE_FILL
            } else {
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
            VideoFitMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            VideoFitMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            VideoFitMode.FIT, VideoFitMode.OFF -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        playerView?.resizeMode = resizeMode
    }

    private fun showVideoFitDialog() {
        val modes = VideoFitMode.entries
        val labels = modes.map { "${it.label} · ${it.description}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Sin barras negras")
            .setSingleChoiceItems(labels, modes.indexOf(videoFitMode)) { dialog, which ->
                videoFitMode = modes[which]
                getSharedPreferences("blooders_tv_prefs", MODE_PRIVATE)
                    .edit()
                    .putString("video_fit_mode", videoFitMode.id)
                    .apply()
                applyVideoFit()
                dialog.dismiss()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    /**
     * Audio track / video quality selector for the native player. Shows only
     * the sections that really offer alternatives; video options above the
     * active ceiling (non-4K device limits or the 1080p decoder fallback) are
     * not listed. In 4K mode the option is reached only after "Intentar aquí".
     */
    private fun showTrackSelectionDialog() {
        val exo = player ?: return
        if (fourKDialog?.isShowing == true) return
        tracksDialog?.dismiss()
        val state = PlayerTrackOptions.build(
            tracks = currentTracks,
            overrides = exo.trackSelectionParameters.overrides,
            limits = activeLimits
        )
        if (!state.hasChoices) {
            tracksDialog = AlertDialog.Builder(this)
                .setTitle("Pistas y calidad")
                .setMessage("Este contenido no ofrece más pistas de audio ni calidades.")
                .setPositiveButton("Cerrar", null)
                .setOnDismissListener { tracksDialog = null }
                .show()
            return
        }

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val accent = 0xFFCCFF00.toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }
        var initialFocus: View? = null

        fun addSection(
            title: String,
            autoText: String,
            manual: Boolean,
            options: List<PlayerTrackOption>,
            onAutomatic: () -> Unit,
            onPick: (PlayerTrackOption) -> Unit
        ) {
            column.addView(TextView(this).apply {
                text = title
                setTextColor(accent)
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(10), 0, dp(2))
            })
            val group = RadioGroup(this).apply {
                orientation = RadioGroup.VERTICAL
            }
            val rows = ArrayList<Triple<RadioButton, Boolean, () -> Unit>>()
            fun addRadio(text: String, checked: Boolean, onChecked: () -> Unit) {
                val radio = RadioButton(this).apply {
                    id = View.generateViewId()
                    this.text = text
                    textSize = 15f
                    setTextColor(Color.WHITE)
                    buttonTintList = ColorStateList.valueOf(accent)
                    setPadding(0, dp(2), 0, dp(2))
                }
                group.addView(
                    radio,
                    RadioGroup.LayoutParams(
                        RadioGroup.LayoutParams.MATCH_PARENT,
                        RadioGroup.LayoutParams.WRAP_CONTENT
                    )
                )
                rows += Triple(radio, checked, onChecked)
            }
            addRadio(autoText, !manual, onAutomatic)
            options.forEach { option ->
                addRadio(
                    option.displayText(),
                    manual && option.selected,
                    { onPick(option) }
                )
            }
            rows.forEach { (radio, checked, action) ->
                radio.isChecked = checked
                radio.setOnCheckedChangeListener { _, isChecked -> if (isChecked) action() }
                if (checked && initialFocus == null) initialFocus = radio
            }
            if (initialFocus == null) initialFocus = rows.firstOrNull()?.first
            column.addView(group)
        }

        if (state.hasAudioChoices) {
            val current = state.currentAudioLabel
            addSection(
                title = "Audio",
                autoText = if (current != null) "Automática ($current)" else "Automática",
                manual = !state.audioAutomatic,
                options = state.audio,
                onAutomatic = { applyTrackSelection(C.TRACK_TYPE_AUDIO, null) },
                onPick = { applyTrackSelection(C.TRACK_TYPE_AUDIO, it) }
            )
        }
        if (state.hasVideoChoices) {
            val current = state.currentQualityLabel
            addSection(
                title = "Calidad de vídeo",
                autoText = if (current != null) "Automática ($current)" else "Automática",
                manual = !state.videoAutomatic,
                options = state.video,
                onAutomatic = { applyTrackSelection(C.TRACK_TYPE_VIDEO, null) },
                onPick = { applyTrackSelection(C.TRACK_TYPE_VIDEO, it) }
            )
        }

        val scroll = ScrollView(this).apply { addView(column) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Pistas y calidad")
            .setView(scroll)
            .setPositiveButton("Cerrar", null)
            .setOnDismissListener { tracksDialog = null }
            .create()
        tracksDialog = dialog
        dialog.setOnShowListener {
            val maxHeight = (resources.displayMetrics.heightPixels * 0.6f).toInt()
            scroll.post {
                if (column.height > maxHeight) {
                    scroll.layoutParams = scroll.layoutParams.apply { height = maxHeight }
                    scroll.requestLayout()
                }
                initialFocus?.requestFocus()
            }
        }
        dialog.show()
    }

    private fun applyTrackSelection(type: Int, option: PlayerTrackOption?) {
        val exo = player ?: return
        if (PlayerTrackOptions.applySelection(exo, currentTracks, activeLimits, type, option)) {
            showOverlay()
        }
    }

    /**
     * Lists the servers/languages offered by the selected source. Selecting
     * one restarts playback on that server's best link at the same position;
     * the other links of that server stay as automatic failover.
     */
    private fun showServerSelectionDialog() {
        if (fourKDialog?.isShowing == true) return
        serverDialog?.dismiss()
        val groups = groupNativeServers(candidates)
        if (groups.isEmpty()) return
        if (groups.size == 1) {
            serverDialog = AlertDialog.Builder(this)
                .setTitle("Servidores")
                .setMessage("Esta fuente solo ofrece un servidor:\n${groups.first().name}")
                .setPositiveButton("Cerrar", null)
                .setOnDismissListener { serverDialog = null }
                .show()
            return
        }
        val currentGroup = groups.indexOfFirst { candidateIndex in it.candidateIndices }
            .coerceAtLeast(0)
        val labels = groups.map { it.name }.toTypedArray()
        serverDialog = AlertDialog.Builder(this)
            .setTitle("Servidores")
            .setSingleChoiceItems(labels, currentGroup) { dialog, which ->
                dialog.dismiss()
                selectServerGroup(groups[which])
            }
            .setNegativeButton("Cerrar", null)
            .setOnDismissListener { serverDialog = null }
            .show()
    }

    /** Switches playback to [group] keeping the current position. */
    private fun selectServerGroup(group: NativeServerGroup) {
        val targetIndex = group.firstIndex
        if (targetIndex !in candidates.indices) return
        val position = runCatching { player?.currentPosition }.getOrNull()
            ?.takeIf { it > 0L } ?: resumePositionMs
        candidateIndex = targetIndex
        playbackUrl = candidates[targetIndex].url
        retryAttempts = 0
        useAlternateHeaders = false
        errorLabel?.visibility = View.GONE
        Toast.makeText(
            this@NativeHlsActivity,
            "Cambiando a ${group.name}...",
            Toast.LENGTH_SHORT
        ).show()
        recreatePlayer(position.coerceAtLeast(0L))
        showOverlay()
    }

    /** Shows the title/buttons overlay and restarts the inactivity timer. */
    private fun showOverlay(autoHide: Boolean = true) {
        overlayHandler.removeCallbacks(hideOverlayRunnable)
        for (view in overlayViews) {
            if (view.visibility != View.VISIBLE) {
                view.animate().cancel()
                view.alpha = 0f
                view.visibility = View.VISIBLE
                view.animate().alpha(1f).setDuration(180).start()
            }
        }
        if (autoHide) {
            overlayHandler.postDelayed(hideOverlayRunnable, OVERLAY_AUTO_HIDE_MS)
        }
    }

    /** Hides the title/buttons overlay after inactivity. */
    private fun hideOverlay() {
        overlayHandler.removeCallbacks(hideOverlayRunnable)
        val focused = currentFocus
        if (focused != null && overlayViews.any { it === focused }) {
            focused.clearFocus()
            playerView?.requestFocus()
        }
        for (view in overlayViews) {
            view.animate().cancel()
            view.alpha = 0f
            view.visibility = View.INVISIBLE
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Any tap brings the title/buttons back and restarts the timer. If the
        // tap lands on a button, the click is still delivered normally below.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_UP) {
            showOverlay()
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Any physical remote key (D-pad, OK, media keys, Back) reveals the
        // overlay again; it auto-hides after OVERLAY_AUTO_HIDE_MS of silence.
        if (event.action == KeyEvent.ACTION_DOWN) {
            showOverlay()
        }
        if (shareDialog?.isShowing == true || tracksDialog?.isShowing == true ||
            serverDialog?.isShowing == true
        ) {
            return super.dispatchKeyEvent(event)
        }
        // Media buttons arrive through PlayerMediaSession; log them so a
        // missing remote mapping is diagnosable from logcat alone.
        if (event.keyCode in KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE..KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
        ) {
            android.util.Log.d(
                "NativeHlsPlayer",
                "media key ${event.keyCode} action ${event.action}"
            )
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastBackPressAt in 0..2_000L) {
                    lastBackPressAt = 0L
                    finish()
                } else {
                    lastBackPressAt = now
                    playerView?.showController()
                    Toast.makeText(
                        this,
                        "Pulsa Atrás otra vez para salir",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && player != null) {
            // Remote multimedia keys control ExoPlayer directly. DPAD left/
            // right seek only while no control owns the focus, so a focused
            // share/fit/controller button keeps its normal D-pad behaviour.
            val controllerVisible = isControllerVisible()
            val controlFocused = currentFocus != null && currentFocus !== playerView
            val firstPress = event.repeatCount == 0
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                    playerView?.showController()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (firstPress) togglePlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (firstPress) player?.play()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    if (firstPress) player?.pause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    seekBy(10_000L)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    seekBy(-10_000L)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!controllerVisible && !controlFocused) {
                        seekBy(-10_000L)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!controllerVisible && !controlFocused) {
                        seekBy(10_000L)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (!controllerVisible && !controlFocused) {
                        if (firstPress) togglePlayPause()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    /** True while the ExoPlayer controller row is on screen. */
    private fun isControllerVisible(): Boolean {
        val controller = playerView?.findViewById<View>(
            androidx.media3.ui.R.id.exo_controller
        ) ?: return false
        return controller.isShown
    }

    private fun seekBy(deltaMs: Long) {
        val exo = player ?: return
        val duration = exo.duration
        val target = exo.currentPosition + deltaMs
        val max = if (duration > 0L) duration else Long.MAX_VALUE
        exo.seekTo(target.coerceIn(0L, max))
    }

    private fun showShareDialog(url: String, title: String) {
        shareDialog = AlertDialog.Builder(this)
            .setTitle("Compartir video")
            .setMessage("Comparte el enlace o ábrelo en otra app a pantalla completa.")
            .setPositiveButton("Compartir") { _, _ -> shareVideoLink(this, url, title) }
            .setNegativeButton("Abrir en pantalla completa") { _, _ ->
                player?.pause()
                ExternalPlayerManager.open(this, url, title, manual = true)
            }
            .setNeutralButton("Cancelar", null)
            .setOnDismissListener { shareDialog = null }
            .show()
    }

    override fun onStart() {
        super.onStart()
        mediaSession?.isActive = true
        if (player == null && playbackUrl != null) startPlaybackWithGate()
        watchdogHandler.removeCallbacks(watchdogRunnable)
        watchdogHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        showOverlay()
    }

    override fun onStop() {
        // Release the decoder and its buffers while backgrounded: on a low-RAM
        // device this avoids keeping a full video pipeline alive for minutes.
        overlayHandler.removeCallbacks(hideOverlayRunnable)
        watchdogHandler.removeCallbacks(watchdogRunnable)
        resumePositionMs = runCatching { player?.currentPosition }.getOrNull()
            ?: resumePositionMs
        tracksDialog?.dismiss()
        tracksDialog = null
        serverDialog?.dismiss()
        serverDialog = null
        playerView?.player = null
        runCatching { player?.release() }
        player = null
        currentTracks = Tracks.EMPTY
        activeLimits = null
        mediaSession?.isActive = false
        super.onStop()
    }

    override fun onDestroy() {
        overlayHandler.removeCallbacks(hideOverlayRunnable)
        watchdogHandler.removeCallbacks(watchdogRunnable)
        refreshScope.cancel()
        gateScope.cancel()
        runCatching { fourKDialog?.dismiss() }
        fourKDialog = null
        runCatching { tracksDialog?.dismiss() }
        tracksDialog = null
        runCatching { serverDialog?.dismiss() }
        serverDialog = null
        runCatching { mediaSession?.release() }
        mediaSession = null
        runCatching { player?.release() }
        player = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun candidatesFromIntent(): List<NativeStreamCandidate> {
        val serialized = intent.getSerializableExtra(EXTRA_CANDIDATES)
        val fromList = (serialized as? List<*>)
            ?.filterIsInstance<NativeStreamCandidate>()
            ?.filter { it.isPlayable() }
            .orEmpty()
        if (fromList.isNotEmpty()) return fromList
        val single = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (single.isBlank()) return emptyList()
        return listOf(
            NativeStreamCandidate(
                url = single,
                referer = intent.getStringExtra(EXTRA_REFERER).orEmpty()
                    .ifBlank { "https://vimeos.net/" },
                userAgent = intent.getStringExtra(EXTRA_USER_AGENT).orEmpty()
                    .ifBlank { DEFAULT_UA },
                is4k = FourKGate.labelIndicates4k(single)
            )
        )
    }

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_REFERER = "extra_referer"
        const val EXTRA_USER_AGENT = "extra_user_agent"
        const val EXTRA_CANDIDATES = "extra_candidates"
        const val EXTRA_REFRESH_PAGE = "extra_refresh_page"
        const val EXTRA_REFRESH_REFERER = "extra_refresh_referer"
        const val EXTRA_REFRESH_MODE = "extra_refresh_mode"
        const val REFRESH_UNLIMPLAY = "unlimplay"
        const val REFRESH_TMDB = "tmdb"
        const val REFRESH_GENERIC = "generic"
        private const val OVERLAY_AUTO_HIDE_MS = 4_000L
        private const val WATCHDOG_INTERVAL_MS = 3_000L
        private const val STALL_TIMEOUT_MS = 20_000L
        private const val MIN_RECOVERY_INTERVAL_MS = 12_000L
        private const val HEALTHY_PLAY_MS = 20_000L
        private const val MAX_REFRESH_ATTEMPTS = 2
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/66.0.3359.158 Mobile Safari/537.36"

        /**
         * Opens the native player with every resolved stream candidate. The
         * first one starts playback; the rest are used automatically as
         * server/link failover if it stops working.
         */
        fun launch(
            context: Context,
            candidates: List<NativeStreamCandidate>,
            title: String,
            refreshPage: String = "",
            refreshReferer: String = "",
            refreshMode: String = ""
        ): Boolean {
            val playable = candidates.filter { it.isPlayable() }.distinctBy { it.url }
            val first = playable.firstOrNull() ?: return false
            val intent = Intent(context, NativeHlsActivity::class.java)
                .putExtra(EXTRA_URL, first.url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_REFERER, first.referer)
                .putExtra(EXTRA_USER_AGENT, first.userAgent)
                .putExtra(EXTRA_CANDIDATES, ArrayList(playable) as java.io.Serializable)
            if (refreshPage.isNotBlank() && refreshMode.isNotBlank()) {
                intent.putExtra(EXTRA_REFRESH_PAGE, refreshPage)
                intent.putExtra(EXTRA_REFRESH_REFERER, refreshReferer)
                intent.putExtra(EXTRA_REFRESH_MODE, refreshMode)
            }
            context.startActivity(intent)
            return true
        }
    }
}
