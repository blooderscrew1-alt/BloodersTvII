package com.example.player

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.VideoFitMode
import com.example.data.player.ExternalPlayerManager
import com.example.data.player.PlaybackTuning
import com.example.ui.components.shareVideoLink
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
    private var videoFitMode = VideoFitMode.AUTO
    private var videoAspectRatio = 0f
    // Kept so the decoder can be released while in the background and the
    // stream rebuilt at the same position when the activity returns.
    private var playbackUrl: String? = null
    private var playbackReferer: String = "https://vimeos.net/"
    private var playbackUserAgent: String = ""
    private var resumePositionMs = 0L
    private var retryAttempts = 0
    private var useAlternateHeaders = false
    // 4K safety net: if the hardware decoder rejects the stream, first cap the
    // track selection to 1080p and then fall back to software decoding instead
    // of letting the codec failure close the app.
    private var reducedQuality = false
    private var forceSoftwareDecoder = false
    private var errorLabel: TextView? = null
    private val baseLimits by lazy { PlaybackTuning.videoLimits(applicationContext) }
    // Remote-control media buttons arrive through the active media session,
    // not through dispatchKeyEvent, so this keeps the hardware keys working.
    private var mediaSession: android.media.session.MediaSession? = null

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

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val referer = intent.getStringExtra(EXTRA_REFERER)
            .orEmpty()
            .ifBlank { "https://vimeos.net/" }
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT)
            .orEmpty()
            .ifBlank {
                "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/66.0.3359.158 Mobile Safari/537.36"
            }
        if (url.isBlank()) {
            finish()
            return
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val prefs = getSharedPreferences("blooders_tv_prefs", MODE_PRIVATE)
        videoFitMode = VideoFitMode.fromId(prefs.getString("video_fit_mode", "auto"))
        val ambilightFix = prefs.getBoolean("ambilight_fix", false)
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
            setOnClickListener { showShareDialog(url, title.ifBlank { "Video" }) }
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
                    url,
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

        playbackUrl = url
        playbackReferer = referer
        playbackUserAgent = userAgent
        createPlayer()
    }

    private fun createPlayer(startPositionMs: Long = resumePositionMs) {
        val url = playbackUrl ?: return
        resumePositionMs = startPositionMs.coerceAtLeast(0L)
        errorLabel?.visibility = View.GONE
        // Smaller buffers than the default keep memory and startup cost low on
        // inexpensive boxes while still surviving short network hiccups.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 20_000, 400, 800)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val exo = try {
            // Same device tuning as the IPTV player: hardware decoders first,
            // decoder fallback enabled, adaptive cap to 1080p on non-4K boxes
            // and seamless frame-rate matching.
            val renderersFactory = DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(
                    PlaybackTuning.codecSelector(preferSoftware = forceSoftwareDecoder)
                )
            val limits = if (reducedQuality) {
                PlaybackTuning.fullHdLimits()
            } else {
                baseLimits
            }
            ExoPlayer.Builder(this, renderersFactory)
                .setTrackSelector(PlaybackTuning.trackSelector(this, limits))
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

        val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
        val effectiveUserAgent = if (useAlternateHeaders) {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"
        } else {
            playbackUserAgent
        }
        val effectiveReferer = if (useAlternateHeaders && !host.isNullOrBlank()) {
            "https://$host/"
        } else {
            playbackReferer
        }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(effectiveUserAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(if (useAlternateHeaders) 15_000 else 10_000)
            .setReadTimeoutMs(if (useAlternateHeaders) 20_000 else 15_000)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to effectiveReferer,
                    "Origin" to effectiveReferer.trimEnd('/'),
                    "Accept" to "*/*"
                )
            )
        val source = HlsMediaSource.Factory(http)
            .setAllowChunklessPreparation(true)
            .createMediaSource(MediaItem.fromUri(url))
        exo.setMediaSource(source, resumePositionMs)
        exo.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_READY) {
                    retryAttempts = 0
                    useAlternateHeaders = false
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (player !== exo) return
                android.util.Log.e("NativeHls", "error", error)
                val position = exo.currentPosition.coerceAtLeast(0L)
                if (PlaybackTuning.isDecoderError(error)) {
                    // A box that advertises 4K can still fail on a 10-bit/HDR
                    // stream. Step down to 1080p first, then to software.
                    if (!reducedQuality && baseLimits.fourKCapable) {
                        reducedQuality = true
                        Toast.makeText(
                            this@NativeHlsActivity,
                            "Ajustando la reproducción a 1080p...",
                            Toast.LENGTH_SHORT
                        ).show()
                        recreatePlayer(position)
                        return
                    }
                    if (!forceSoftwareDecoder) {
                        forceSoftwareDecoder = true
                        Toast.makeText(
                            this@NativeHlsActivity,
                            "Usando decodificador por software...",
                            Toast.LENGTH_SHORT
                        ).show()
                        recreatePlayer(position)
                        return
                    }
                }
                if (retryAttempts >= 2) {
                    showError(
                        "No se pudo reproducir este contenido. " +
                            "Usa «Otra app» si continúa."
                    )
                    return
                }
                retryAttempts++
                useAlternateHeaders = !useAlternateHeaders
                recreatePlayer(position)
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
    }

    private fun recreatePlayer(positionMs: Long) {
        playerView?.player = null
        runCatching { player?.release() }
        player = null
        createPlayer(positionMs)
    }

    private fun showError(message: String) {
        errorLabel?.text = message
        errorLabel?.visibility = View.VISIBLE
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (shareDialog?.isShowing == true) {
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
        if (player == null && playbackUrl != null) createPlayer()
    }

    override fun onStop() {
        // Release the decoder and its buffers while backgrounded: on a low-RAM
        // device this avoids keeping a full video pipeline alive for minutes.
        resumePositionMs = runCatching { player?.currentPosition }.getOrNull()
            ?: resumePositionMs
        playerView?.player = null
        runCatching { player?.release() }
        player = null
        mediaSession?.isActive = false
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { mediaSession?.release() }
        mediaSession = null
        runCatching { player?.release() }
        player = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_REFERER = "extra_referer"
        const val EXTRA_USER_AGENT = "extra_user_agent"
    }
}
