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
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView
import com.example.ui.components.openVideoFullscreen
import com.example.ui.components.shareVideoLink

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        val ambilightFix = getSharedPreferences("blooders_tv_prefs", MODE_PRIVATE)
            .getBoolean("ambilight_fix", false)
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
        }
        root.addView(
            shareButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { topMargin = 10; rightMargin = 18 }
        )
        setContentView(root)

        val exo = ExoPlayer.Builder(this).build()
        player = exo
        playerView.player = exo
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to referer,
                    "Origin" to referer.trimEnd('/')
                )
            )
        val source = HlsMediaSource.Factory(http)
            .createMediaSource(MediaItem.fromUri(url))
        exo.setMediaSource(source)
        exo.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.e("NativeHls", "error", error)
            }
            override fun onPlaybackStateChanged(state: Int) {
                android.util.Log.d("NativeHls", "state=" + state)
            }
        })
        exo.prepare()
        exo.playWhenReady = true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (shareDialog?.isShowing == true) {
            return super.dispatchKeyEvent(event)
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
        return super.dispatchKeyEvent(event)
    }

    private fun showShareDialog(url: String, title: String) {
        shareDialog = AlertDialog.Builder(this)
            .setTitle("Compartir video")
            .setMessage("Comparte el enlace o ábrelo en otra app a pantalla completa.")
            .setPositiveButton("Compartir") { _, _ -> shareVideoLink(this, url, title) }
            .setNegativeButton("Abrir en pantalla completa") { _, _ ->
                openVideoFullscreen(this, url)
            }
            .setNeutralButton("Cancelar", null)
            .setOnDismissListener { shareDialog = null }
            .show()
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        player?.release()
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
