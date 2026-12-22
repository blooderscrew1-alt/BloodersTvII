package com.example.webplayer

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.BuildConfig
import com.example.extensions.ExtensionEngine
import com.example.data.nativeplayer.NativeHlsResolver
import com.example.data.nativeplayer.UnlimplayResolver
import com.example.data.player.PlaybackTuning
import com.example.data.tmdbembed.TmdbEmbedConfigStore
import com.example.data.tmdbembed.TmdbEmbedSource
import com.example.data.unlimplay.UnlimplayConfigStore
import com.example.data.vimeus.VimeusConfigStore
import com.example.data.webepisodes.WebEpisodeWatchStore
import com.example.data.model.VideoFitMode
import com.example.extensions.ExtensionNetworkFilter
import com.example.extensions.WebExtension
import com.example.ui.components.VideoFitDialog
import com.example.ui.components.VideoShareDialog
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The unified "Serchwebview" playback engine.
 *
 * NSRPlay resolves a title to one or more third-party embed pages. Those pages
 * are best played by a real WebView with an ad shield, fullscreen HTML5 video
 * and speed controls, which is exactly what Serchwebview did. Instead of
 * shipping a second app, this activity embeds that engine in BloodersTv.
 */
class PlayerWebActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_REFERER = "extra_referer"
        const val EXTRA_USE_IFRAME = "extra_use_iframe"
        const val EXTRA_EPISODE_URLS = "extra_episode_urls"
        const val EXTRA_EPISODE_TITLES = "extra_episode_titles"
        const val EXTRA_EPISODE_INDEX = "extra_episode_index"
        const val EXTRA_EPISODE_WATCH_KEYS = "extra_episode_watch_keys"
        const val EXTRA_IS_SERIES = "extra_is_series"
        const val EXTRA_DISABLE_BUILTIN_ADBLOCK = "extra_disable_builtin_adblock"

        /**
         * Opens an IPTV entry that is an HTML iframe embed. The embed page is
         * wrapped in the Activity's own iframe (`EXTRA_USE_IFRAME`) so its
         * player UI, fullscreen button and ads behave like the provider
         * expects instead of being fed to ExoPlayer.
         *
         * Generic embed lists (the `embed.<host>/embed/<canal>.php` family) are
         * built on the same uqload/streamtape stack used by Vimeus: their
         * "adblock detected" bait script is what feeds the player, so the
         * cosmetic shields are skipped here too. Otherwise the page renders
         * "disable ADBlock plugin and allow pop-ups" instead of the channel.
         */
        fun openEmbed(
            context: Context,
            url: String,
            title: String,
            queueUrls: List<String> = emptyList(),
            queueTitles: List<String> = emptyList(),
            queueIndex: Int = -1,
            isSeries: Boolean = false
        ) {
            val intent = Intent(context, PlayerWebActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_USE_IFRAME, true)
                putExtra(EXTRA_IS_SERIES, isSeries)
                putExtra(EXTRA_DISABLE_BUILTIN_ADBLOCK, true)
                // Keep the request same-origin with the embed host. Many
                // providers reject a foreign referer when loading in a frame.
                putExtra(EXTRA_REFERER, originOf(url))
                // Media next/previous walks adjacent embeds (episodes of a
                // series or channels of the same category) by reloading the
                // wrapper iframe with the neighbour URL.
                if (queueUrls.isNotEmpty()) {
                    putStringArrayListExtra(
                        EXTRA_EPISODE_URLS,
                        ArrayList(queueUrls.filter { it.isNotBlank() })
                    )
                    putStringArrayListExtra(EXTRA_EPISODE_TITLES, ArrayList(queueTitles))
                    putExtra(EXTRA_EPISODE_INDEX, queueIndex)
                }
            }
            if (context !is android.app.Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        private fun originOf(url: String): String? = runCatching {
            val uri = android.net.Uri.parse(url)
            val scheme = uri.scheme ?: return@runCatching null
            val host = uri.host ?: return@runCatching null
            "$scheme://$host/"
        }.getOrNull()

        val AUTO_NEXT_SCRIPT = """
            (function() {
                if (window.__bloodersAutoNextInstalled) return;
                window.__bloodersAutoNextInstalled = true;

                function bind(video) {
                    if (!video || video.__bloodersNextBound) return;
                    // Never advance on an ad video ending.
                    try {
                        if (video.closest(
                            '#vast-overlay, [id*="vast"], [class*="ad-overlay"], ' +
                            '[class*="video-ads"], .video-ads, .ad-showing'
                        )) return;
                        if (isFinite(video.duration) && video.duration > 0 &&
                            video.duration < 120) return;
                    } catch(e) {}
                    video.__bloodersNextBound = true;
                    video.addEventListener('ended', function() {
                        try {
                            if (window.BloodersBridge &&
                                window.BloodersBridge.onVideoEnded) {
                                window.BloodersBridge.onVideoEnded();
                            }
                        } catch(e) {}
                    }, true);
                }

                function scan() {
                    try {
                        document.querySelectorAll('video').forEach(bind);
                    } catch(e) {}
                }

                scan();
                try {
                    new MutationObserver(scan).observe(
                        document.documentElement,
                        { childList: true, subtree: true }
                    );
                } catch(e) {}
                setInterval(scan, 2000);
            })();
        """.trimIndent()

        /**
         * Installed in every frame, including cross-origin embeds. Provider
         * players live inside an iframe, so the Activity cannot call their
         * JavaScript; each frame instead polls the native bridge for a
         * pending playback command and applies it to its own <video>.
         * A polling helper is the only reliable way to reach Unlimplay,
         * Vimeus and similar players without knowing their internal API.
         */
        val PLAYER_KEYS_SCRIPT = """
            (function() {
                if (window.__bloodersKeysInstalled) return;
                window.__bloodersKeysInstalled = true;
                window.__bloodersKeysApplied = 0;

                function applyCommand(cmd) {
                    try {
                        var videos = document.querySelectorAll('video');
                        if (!videos.length) {
                            if (cmd === 'toggle' || cmd === 'play') {
                                var button = document.querySelector(
                                    '.vjs-big-play-button, .jw-display-icon-container, ' +
                                    '.plyr__control[data-plyr="play"], [aria-label*="play" i], ' +
                                    '[class*="play-button"], [class*="playButton"]'
                                );
                                if (button) button.click();
                                return !!button;
                            }
                            return false;
                        }
                        for (var i = 0; i < videos.length; i++) {
                            var v = videos[i];
                            if (!v) continue;
                            if (cmd === 'toggle') {
                                if (v.paused) {
                                    var p = v.play();
                                    if (p && p.catch) p.catch(function() {});
                                } else {
                                    v.pause();
                                }
                            } else if (cmd === 'play') {
                                var p2 = v.play();
                                if (p2 && p2.catch) p2.catch(function() {});
                            } else if (cmd === 'pause') {
                                v.pause();
                            } else if (cmd.indexOf('seek:') === 0) {
                                var delta = parseFloat(cmd.substring(5));
                                if (!isFinite(delta)) continue;
                                var max = isFinite(v.duration)
                                    ? v.duration
                                    : v.currentTime + delta;
                                v.currentTime = Math.max(
                                    0,
                                    Math.min(max, v.currentTime + delta)
                                );
                            }
                        }
                        return true;
                    } catch(e) {
                        return false;
                    }
                }

                // 120 ms woke the JS engine ~8x/s in every frame. 320 ms is
                // still well under the Activity's 450 ms fallback deadline.
                setInterval(function() {
                    try {
                        if (!window.BloodersKeys || !window.BloodersKeys.poll) return;
                        var raw = window.BloodersKeys.poll();
                        if (!raw) return;
                        var split = raw.indexOf(':');
                        if (split <= 0) return;
                        var id = raw.substring(0, split);
                        if (id === window.__bloodersKeysLastId) return;
                        // Only a frame that actually had a <video> (or a
                        // recognisable play button) acknowledges the command.
                        // Otherwise the Activity's 450 ms fallback still runs
                        // the old touch/JS path.
                        if (!applyCommand(raw.substring(split + 1))) return;
                        window.__bloodersKeysLastId = id;
                        window.__bloodersKeysApplied++;
                        try {
                            if (window.BloodersKeys && window.BloodersKeys.ack) {
                                window.BloodersKeys.ack(id);
                            }
                        } catch(e) {}
                    } catch(e) {}
                }, 320);
            })();
        """.trimIndent()

        private const val PLAYER_COMMAND_TTL_MS = 1_500L
        private const val EPISODE_SWITCH_COOLDOWN_MS = 700L
        private const val KEYS_TAG = "BloodersKeys"

        private const val DEFAULT_REFERER = "https://nsrplay.space/"
        private fun desktopUserAgent(major: Int): String =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
        private fun mobileUserAgent(major: Int): String =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Mobile Safari/537.36"
        private val SPEEDS = floatArrayOf(1f, 1.25f, 1.5f, 2f)

        /** Two quick Back presses are needed to leave the player. */
        private const val BACK_EXIT_WINDOW_MS = 2_000L
    }

    private lateinit var webView: WebView
    private lateinit var extensionNetworkFilter: ExtensionNetworkFilter
    private var extensions: List<WebExtension> = emptyList()
    private var startUrl: String = ""
    private var referer: String = DEFAULT_REFERER
    private var useIframe: Boolean = false
    private var tmdbNativeSource: TmdbEmbedSource? = null
    private var unlimplayNativeMode: Boolean = false
    private var vimeusNativeMode: Boolean = false
    private var unlimplayEmbedMode: Boolean = false
    private var vimeusEmbedMode: Boolean = false
    private var tukiplayEmbedMode: Boolean = false
    private var vimeusFallbackTried: Boolean = false
    private var blockGamblingAds: Boolean = true
    private var disableBuiltinAdblock: Boolean = false
    private var legacyWebView: Boolean = false
    // Routes remote-control media buttons here; without it Android never sends
    // KEYCODE_MEDIA_* to this activity.
    private var mediaSession: android.media.session.MediaSession? = null
    private var episodeUrls: List<String> = emptyList()
    private var episodeTitles: List<String> = emptyList()
    private var episodeWatchKeys: List<String> = emptyList()
    private var episodeIndex by mutableIntStateOf(-1)
    private var isSeries by mutableStateOf(false)
    private var lastAutoNextAt: Long = 0L
    private var lastEpisodeSwitchAt: Long = 0L
    // Set while the Compose bar (or another Compose button) owns the D-pad,
    // so OK and left/right keep navigating the UI instead of the video.
    private var composeControlFocused: Boolean = false
    // Pending playback command for the per-frame JavaScript bridge.
    private val playerCommandSeq = java.util.concurrent.atomic.AtomicLong(0)
    @Volatile
    private var pendingCommand: PendingCommand? = null
    @Volatile
    private var playerCommandDelivered: Boolean = false

    private class PendingCommand(val id: Long, val text: String, val at: Long)
    private var restoringFromBlank = false
    private var lastGamblingRestoreAt = 0L
    private var chromeMajorVersion: Int = 128
    private var extensionScriptHandler: ScriptHandler? = null
    private var gamblingGuardHandler: ScriptHandler? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var customFitButton: View? = null

    private var controlsVisible by mutableStateOf(true)
    // Incremented by MENU/Back so the Compose bar can move D-pad focus into
    // its first button once the bar has been composed.
    private var controlsFocusRequest by mutableIntStateOf(0)
    private var isPip by mutableStateOf(false)
    private var isLoading by mutableStateOf(true)
    private var loadProgress by mutableIntStateOf(0)
    private var errorMessage by mutableStateOf<String?>(null)
    private var desktopMode by mutableStateOf(false)
    private var playbackSpeed by mutableFloatStateOf(1f)
    private var pageTitle by mutableStateOf("")
    private var isFullscreenVideo by mutableStateOf(false)
    private var pointerMode by mutableStateOf(false)
    private var pointerX by mutableFloatStateOf(0.5f)
    private var pointerY by mutableFloatStateOf(0.5f)
    private var exitHintVisible by mutableStateOf(false)
    private var lastBackPressAt: Long = 0L
    private var exitHintJob: Job? = null
    private var videoFitMode by mutableStateOf(VideoFitMode.AUTO)

    @Volatile
    private var videoFitModeId: String = VideoFitMode.AUTO.id
    private var showVideoFitDialog by mutableStateOf(false)
    private var webVideoPlaying by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        startUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        episodeUrls = intent.getStringArrayListExtra(EXTRA_EPISODE_URLS)
            ?.filter { it.isNotBlank() }
            .orEmpty()
        episodeTitles = intent.getStringArrayListExtra(EXTRA_EPISODE_TITLES).orEmpty()
        episodeWatchKeys = intent.getStringArrayListExtra(EXTRA_EPISODE_WATCH_KEYS).orEmpty()
        episodeIndex = intent.getIntExtra(EXTRA_EPISODE_INDEX, -1)
        if (episodeIndex !in episodeUrls.indices) {
            episodeIndex = episodeUrls.indexOf(startUrl)
        }
        isSeries = intent.getBooleanExtra(EXTRA_IS_SERIES, false)
        markCurrentEpisodeWatched()
        referer = intent.getStringExtra(EXTRA_REFERER).orEmpty().ifBlank { DEFAULT_REFERER }
        useIframe = intent.getBooleanExtra(EXTRA_USE_IFRAME, false)
        // Every provider with a native/embed preference is decided here, not
        // only in the detail screen. This also covers deep links, continue
        // watching and any other entry point that opens PlayerWebActivity.
        val tmdbSource = TmdbEmbedSource.fromEmbedUrl(startUrl)
        tmdbNativeSource = tmdbSource?.takeIf {
            TmdbEmbedConfigStore(applicationContext).playerMode(it.id) ==
                TmdbEmbedConfigStore.PLAYER_MODE_NATIVE
        }
        unlimplayNativeMode = startUrl.isNotBlank() &&
            UnlimplayResolver.supports(startUrl) &&
            UnlimplayConfigStore(this).playerMode() ==
            UnlimplayConfigStore.PLAYER_MODE_NATIVE
        vimeusNativeMode = startUrl.isNotBlank() &&
            isVimeusHost(startUrl) &&
            VimeusConfigStore(this).playerMode() ==
            VimeusConfigStore.PLAYER_MODE_NATIVE
        // Kept for the WebView UI: the provider bar is only shown in embed mode.
        unlimplayEmbedMode = useIframe &&
            UnlimplayResolver.supports(startUrl) && !unlimplayNativeMode
        vimeusEmbedMode = useIframe &&
            isVimeusHost(startUrl) && !vimeusNativeMode
        // TukiPlay now serves a self-contained Clean Player (PelixPlay) that
        // auto-plays its own <video>. Synthetic taps would toggle pause or hit
        // its own controls, so treat it like Unlimplay/Vimeus: let the page
        // run untouched.
        tukiplayEmbedMode = useIframe &&
            TmdbEmbedSource.fromEmbedUrl(startUrl) == TmdbEmbedSource.TUKIPLAY
        blockGamblingAds = getSharedPreferences("blooders_tv_prefs", MODE_PRIVATE)
            .getBoolean("block_gambling_ads", true)
        videoFitMode = VideoFitMode.fromId(
            getSharedPreferences("blooders_tv_prefs", MODE_PRIVATE)
                .getString("video_fit_mode", "auto")
        )
        videoFitModeId = videoFitMode.id
        disableBuiltinAdblock =
            intent.getBooleanExtra(EXTRA_DISABLE_BUILTIN_ADBLOCK, false)
        pageTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        desktopMode = isTelevisionOrLargeScreen()

        extensions = ExtensionEngine.loadExtensions(applicationContext)
        extensionNetworkFilter = ExtensionNetworkFilter(extensions)

        webView = WebView(this)
        if (BuildConfig.DEBUG) {
            // Permite inspeccionar los frames del reproductor con chrome://inspect
            // en compilaciones de desarrollo. El APK perf/release no lo activa.
            try {
                WebView.setWebContentsDebuggingEnabled(true)
            } catch (_: Throwable) {
            }
        }
        webView.addJavascriptInterface(ShieldBridge(), "BloodersShield")
        configureWebView()
        installGamblingGuard()
        val chromeMajor = Regex("Chrome/(\\d+)")
            .find(WebSettings.getDefaultUserAgent(this))
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
        val mode = getSharedPreferences("blooders_tv_prefs", android.content.Context.MODE_PRIVATE)
            .getString("player_mode", "auto") ?: "auto"
        val tvMode = mode == "tv" || (mode == "auto" && isTv)
        legacyWebView = tvMode && chromeMajor in 1..79
        installDocumentStartExtensions()
        setupAutoNext()
        setupVideoFit()
        setupPlayerKeys()
        // Media buttons (play/pause, next, previous...) are delivered through
        // the active media session, not the window, so reuse the same key
        // handler instead of duplicating the logic.
        mediaSession = com.example.player.PlayerMediaSession.create(this) { event ->
            dispatchKeyEvent(event)
        }

        setContent {
            MyApplicationTheme {
                Box(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                PlayerWebScreen(
                    webView = webView,
                    title = pageTitle.ifBlank { "NSRPlay" },
                    isLoading = isLoading,
                    progress = loadProgress,
                    errorMessage = errorMessage,
                    desktopMode = desktopMode,
                    playbackSpeed = playbackSpeed,
                    controlsVisible = controlsVisible,
                    controlsFocusRequest = controlsFocusRequest,
                    isPip = isPip,
                    isFullscreenVideo = isFullscreenVideo,
                    pointerMode = pointerMode,
                    pointerX = pointerX,
                    pointerY = pointerY,
                    shareUrl = startUrl,
                    embeddedPlayer = useIframe,
                    exitHintVisible = exitHintVisible,
                    videoFitMode = videoFitMode,
                    isSeries = isSeries,
                    episodeTitles = episodeTitles,
                    currentEpisodeIndex = episodeIndex,
                    onSelectEpisode = { selectEpisode(it) },
                    onOpenVideoFit = { showVideoFitDialog = true },
                    onBack = { handleBack() },
                    onReload = { retry() },
                    onToggleDesktop = { toggleDesktopMode() },
                    onCycleSpeed = { cycleSpeed() },
                    onEnterPip = { enterPipMode() },
                    onTogglePointer = {
                        togglePointerMode()
                        if (pointerMode) hideControls()
                    },
                    onRetry = { retry() },
                    onShowControls = { controlsVisible = true },
                    onHideControls = { hideControls() },
                    onComposeFocusChanged = { composeControlFocused = it },
                    onClose = { finish() }
                )
                if (showVideoFitDialog) {
                    VideoFitDialog(
                        current = videoFitMode,
                        primaryColor = Color(0xFFCCFF00),
                        onSelect = { changeVideoFitMode(it) },
                        onDismiss = { showVideoFitDialog = false },
                        videoDetected = webVideoPlaying
                    )
                }
                }
            }
        }

        if (startUrl.isBlank()) {
            errorMessage = "No se recibió un enlace de reproducción."
            isLoading = false
        } else {
            val tmdbSourceForNative = tmdbNativeSource
            val videoLimits = PlaybackTuning.videoLimits(applicationContext)
            if (tmdbSourceForNative != null) {
                // FacilitoPlay, MovieMaster and TukiPlay: honour the exact
                // per-source setting even if playback did not start from the
                // detail screen. Only fall back to the iframe when no direct
                // stream could be resolved.
                lifecycleScope.launch {
                    isLoading = true
                    loadProgress = 5
                    val direct = withContext(Dispatchers.IO) {
                        NativeHlsResolver.resolveTmdbEmbed(
                            startUrl,
                            tmdbSourceForNative.baseUrl + "/",
                            videoLimits
                        )
                    }
                    if (!isFinishing && !isDestroyed) {
                        if (direct != null) {
                            startActivity(
                                Intent(
                                    this@PlayerWebActivity,
                                    com.example.player.NativeHlsActivity::class.java
                                )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_URL,
                                        direct.url
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_TITLE,
                                        pageTitle
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_REFERER,
                                        direct.referer
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_USER_AGENT,
                                        direct.userAgent
                                    )
                            )
                            finish()
                        } else {
                            Toast.makeText(
                                this@PlayerWebActivity,
                                "Este proveedor no ofrece enlace directo; se abre el embed.",
                                Toast.LENGTH_SHORT
                            ).show()
                            loadStartUrl()
                            scheduleLoadingFallback()
                        }
                    }
                }
            } else if (UnlimplayResolver.supports(startUrl) &&
                (unlimplayNativeMode || legacyWebView)
            ) {
                // Unlimplay exposes the real HLS list in its embed HTML.
                // Reading it avoids the unresponsive in-iframe play button
                // and gives ExoPlayer native D-pad controls. Embed mode now
                // skips this branch entirely unless the WebView is too old.
                lifecycleScope.launch {
                    isLoading = true
                    loadProgress = 5
                    val native = UnlimplayResolver.resolve(startUrl, videoLimits)
                    if (!isFinishing && !isDestroyed) {
                        if (native != null) {
                            startActivity(
                                Intent(
                                    this@PlayerWebActivity,
                                    com.example.player.NativeHlsActivity::class.java
                                )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_URL,
                                        native.url
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_TITLE,
                                        pageTitle
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_REFERER,
                                        native.referer
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_USER_AGENT,
                                        native.userAgent
                                    )
                            )
                            finish()
                        } else {
                            loadStartUrl()
                            scheduleLoadingFallback()
                        }
                    }
                }
            } else if (
                NativeHlsResolver.supports(startUrl) &&
                (legacyWebView || vimeusNativeMode ||
                    (isVimeusHost(startUrl) && !vimeusEmbedMode))
            ) {
                lifecycleScope.launch {
                    val nativeUrl = NativeHlsResolver.resolve(startUrl, videoLimits)
                    if (nativeUrl != null && !isFinishing) {
                        startActivity(
                            Intent(this@PlayerWebActivity, com.example.player.NativeHlsActivity::class.java)
                                .putExtra(com.example.player.NativeHlsActivity.EXTRA_URL, nativeUrl)
                                .putExtra(com.example.player.NativeHlsActivity.EXTRA_TITLE, pageTitle)
                                .putExtra(
                                    com.example.player.NativeHlsActivity.EXTRA_REFERER,
                                    startUrl.substringBefore("/e/").trimEnd('/') + "/"
                                )
                        )
                        finish()
                    } else {
                        // vimeus.com is gone and vimeus.net currently answers
                        // 503 for both the listing API and its /e/ player.
                        // The same title usually exists in Unlimplay, so use
                        // that stream instead of leaving the user on an error.
                        val fallback = if (isVimeusHost(startUrl)) {
                            resolveVimeusFallback(startUrl)
                        } else {
                            null
                        }
                        if (fallback != null && !isFinishing) {
                            startActivity(
                                Intent(
                                    this@PlayerWebActivity,
                                    com.example.player.NativeHlsActivity::class.java
                                )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_URL,
                                        fallback.url
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_TITLE,
                                        pageTitle
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_REFERER,
                                        fallback.referer
                                    )
                                    .putExtra(
                                        com.example.player.NativeHlsActivity.EXTRA_USER_AGENT,
                                        fallback.userAgent
                                    )
                            )
                            finish()
                        } else {
                            loadStartUrl()
                            scheduleLoadingFallback()
                        }
                    }
                }
            } else {
                loadStartUrl()
                scheduleLoadingFallback()
            }
        }
    }

    private fun isVimeusHost(url: String): Boolean {
        val host = runCatching {
            android.net.Uri.parse(url).host.orEmpty().lowercase()
        }.getOrDefault("")
        return host.endsWith("vimeus.net") || host.endsWith("vimeus.com")
    }

    /**
     * Vimeus' new domain is currently serving 503 for every /e/ page. Until
     * that is fixed, the same TMDB/IMDb title is played from Unlimplay, which
     * already exposes the direct HLS list. This is only a fallback: if the
     * Vimeus player responds, it always wins.
     */
    private suspend fun resolveVimeusFallback(
        pageUrl: String
    ): UnlimplayResolver.NativeStream? {
        return withContext(Dispatchers.IO) {
            val uri = runCatching { android.net.Uri.parse(pageUrl) }.getOrNull()
                ?: return@withContext null
            val path = uri.path.orEmpty()
            val movie = path.startsWith("/e/movie")
            val series = path.startsWith("/e/serie") || path.startsWith("/e/anime")
            if (!movie && !series) return@withContext null
            val tmdbId = uri.getQueryParameter("tmdb")?.toLongOrNull()
                ?: findTmdbId(uri.getQueryParameter("imdb"))
                ?: return@withContext null
            val season = uri.getQueryParameter("se")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val episode = uri.getQueryParameter("ep")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val unlimUrl = if (movie) {
                "https://unlimplay.com/f/embed/movie/$tmdbId"
            } else {
                "https://unlimplay.com/f/embed/tv/$tmdbId/$season/$episode"
            }
            UnlimplayResolver.resolve(
                unlimUrl,
                PlaybackTuning.videoLimits(applicationContext)
            )
        }
    }

    /**
     * If the Vimeus embed is selected but the provider page fails (it has been
     * answering 503), keep the previous behavior: play the same title from
     * Unlimplay with ExoPlayer instead of leaving the user on an error page.
     * Only one attempt is made per player screen.
     */
    private fun fallbackVimeusEmbedIfNeeded() {
        if (!vimeusEmbedMode || vimeusFallbackTried) return
        vimeusFallbackTried = true
        lifecycleScope.launch {
            val fallback = resolveVimeusFallback(startUrl) ?: return@launch
            if (isFinishing || isDestroyed) return@launch
            startActivity(
                Intent(
                    this@PlayerWebActivity,
                    com.example.player.NativeHlsActivity::class.java
                )
                    .putExtra(com.example.player.NativeHlsActivity.EXTRA_URL, fallback.url)
                    .putExtra(com.example.player.NativeHlsActivity.EXTRA_TITLE, pageTitle)
                    .putExtra(
                        com.example.player.NativeHlsActivity.EXTRA_REFERER,
                        fallback.referer
                    )
                    .putExtra(
                        com.example.player.NativeHlsActivity.EXTRA_USER_AGENT,
                        fallback.userAgent
                    )
            )
            finish()
        }
    }

    /**
     * True when the failed request is the provider page itself, not one of the
     * ads, trackers or thumbnails it pulls. Only the embed document failing is
     * worth telling the user about; subresources return 404/403 constantly on
     * these hosts even when the channel plays fine.
     */
    private fun isEmbedFrameRequest(request: WebResourceRequest?): Boolean {
        if (!useIframe || request == null || request.isForMainFrame) return false
        val target = startUrl.substringBefore('#').trimEnd('/')
        val failed = request.url.toString().substringBefore('#').trimEnd('/')
        return failed.equals(target, ignoreCase = true)
    }

    /**
     * Titles a WebView reports for the wrapper documents and for pages that
     * only expose their URL are not useful as the player header.
     */
    private fun isUsablePageTitle(title: String?): Boolean =
        !title.isNullOrBlank() &&
            !title.startsWith("http", ignoreCase = true) &&
            !title.startsWith("about:", ignoreCase = true)

    private fun findTmdbId(imdbId: String?): Long? {
        val key = BuildConfig.UNLIMPLAY_TMDB_API_KEY
        if (imdbId.isNullOrBlank() || key.isBlank()) return null
        val request = okhttp3.Request.Builder()
            .url(
                "https://api.themoviedb.org/3/find/$imdbId" +
                    "?external_source=imdb_id&api_key=$key"
            )
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            com.example.data.network.HttpClients.api.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                val json = org.json.JSONObject(body)
                val movie = json.optJSONArray("movie_results")
                    ?.optJSONObject(0)
                    ?.optLong("id", 0L)
                    ?: 0L
                if (movie > 0L) return movie
                json.optJSONArray("tv_results")
                    ?.optJSONObject(0)
                    ?.optLong("id", 0L)
                    ?.takeIf { it > 0L }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun scheduleLoadingFallback() {
        // Never leave the app's loading overlay on top forever. If the
        // provider's iframe is slow, show its page so the user can retry.
        webView.postDelayed({
            if (!isFinishing && isLoading) isLoading = false
        }, 20_000)
    }

    /**
     * A top-level provider page may only stay on its own host. The wrapper
     * document (iframe mode) is ours, so no HTTP(S) top-level navigation is
     * legitimate there. This stops rotating ad/casino landing domains that
     * are neither in a blocklist nor reported as redirect targets by WebView.
     */
    private fun hostOfUrl(url: String): String = runCatching {
        android.net.Uri.parse(url).host.orEmpty().lowercase()
    }.getOrDefault("")

    private fun isWrapperDocument(url: String): Boolean =
        useIframe && referer.isNotBlank() &&
            url.trimEnd('/').equals(referer.trimEnd('/'), ignoreCase = true)

    private fun isAllowedTopLevelNavigation(url: String): Boolean {
        if (isWrapperDocument(url)) return true
        if (useIframe) return false
        val targetHost = hostOfUrl(url)
        if (targetHost.isBlank()) return false
        val allowedHosts = listOf(hostOfUrl(startUrl), hostOfUrl(referer))
            .filter { it.isNotBlank() }
        return allowedHosts.any { allowed ->
            targetHost == allowed ||
                targetHost.endsWith(".$allowed") ||
                allowed.endsWith(".$targetHost")
        }
    }

    private fun restoreAfterBlockedNavigation() {
        if (!::webView.isInitialized || isFinishing || isDestroyed) return
        if (PlayerAdBlocker.isGamblingBlocked(startUrl, blockGamblingAds)) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastGamblingRestoreAt > 1_500L) {
            lastGamblingRestoreAt = now
            errorMessage = null
            if (useIframe) {
                loadStartUrl()
            } else {
                webView.loadUrl(startUrl, mapOf("Referer" to referer))
            }
        } else if (errorMessage == null) {
            // Do not spin forever if a provider redirects again immediately.
            isLoading = false
            loadProgress = 100
            errorMessage =
                "Se bloqueó una redirección de casino. Pulsa recargar para intentar reproducir de nuevo."
        }
    }

    /**
     * Unlimplay validates its /f/embed page as an iframe. Loading it as a
     * top-level document returns ERR_TOKEN_EXPIRED; this wrapper is the exact
     * iframe usage that works on the provider's example page.
     */
    /**
     * Remote-control support for web players that only expose a touch play
     * button. Media keys always control the video and never need WebView
     * focus; D-pad keys only reach the video while the Compose bar does not
     * own the focus, so the top bar stays navigable.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_MENU ||
                event.keyCode == KeyEvent.KEYCODE_TV_CONTENTS_MENU)
        ) {
            // MENU leaves the pointer if it is active; otherwise it shows or
            // hides the top bar and moves D-pad focus into it, so recargar,
            // compartir, puntero, velocidad, escritorio, PiP and cerrar are
            // reachable with the remote.
            when {
                pointerMode -> {
                    // Leaving the pointer also brings the bar back, so the
                    // next MENU press can use it.
                    togglePointerMode()
                    controlsVisible = true
                    controlsFocusRequest++
                }
                controlsVisible -> hideControls()
                else -> {
                    controlsVisible = true
                    controlsFocusRequest++
                }
            }
            return true
        }
        if (pointerMode) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        movePointer(event.keyCode, event.repeatCount)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        clickAtPointer()
                    }
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        handleBack()
                        return true
                    }
                }
            }
        }
        // A visible error panel has its own buttons; leave its keys alone.
        if (event.action == KeyEvent.ACTION_DOWN && errorMessage == null) {
            val firstPress = event.repeatCount == 0
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (firstPress) sendPlayerCommand("toggle")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    if (firstPress) sendPlayerCommand("play")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (firstPress) sendPlayerCommand("pause")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    if (firstPress) sendPlayerCommand("pause")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    sendPlayerCommand("seek:10")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    sendPlayerCommand("seek:-10")
                    return true
                }
                // Previous/Next change episode inside a series (or source when
                // the playlist has several). Without a queue they fall back to
                // a 10 s seek, which is what the old mapping did.
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (!switchEpisode(1)) sendPlayerCommand("seek:10")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    if (!switchEpisode(-1)) sendPlayerCommand("seek:-10")
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_SPACE -> {
                    if (!composeControlFocused && !controlsVisible) {
                        if (firstPress) sendPlayerCommand("toggle")
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!composeControlFocused && !controlsVisible) {
                        sendPlayerCommand("seek:-10")
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!composeControlFocused && !controlsVisible) {
                        sendPlayerCommand("seek:10")
                        return true
                    }
                }
                // Up/down never change the content in the web player: they
                // open the control bar so its buttons are reachable with the
                // remote (movies, series and channels alike).
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!composeControlFocused && !controlsVisible) {
                        controlsVisible = true
                        controlsFocusRequest++
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Publishes a playback command for the per-frame script. The controller
     * itself lives inside a cross-origin iframe, so a normal
     * evaluateJavascript() would never reach it.
     */
    private fun sendPlayerCommand(command: String) {
        if (!::webView.isInitialized) return
        val pending = PendingCommand(
            id = playerCommandSeq.incrementAndGet(),
            text = command,
            at = SystemClock.uptimeMillis()
        )
        pendingCommand = pending
        playerCommandDelivered = false
        Log.d(KEYS_TAG, "send #${pending.id} $command")
        webView.postDelayed({
            // No frame is running the helper (old WebView or a page that
            // blocks it): keep the previous JS/tap behaviour as a fallback.
            if (playerCommandDelivered || pendingCommand !== pending) return@postDelayed
            if (SystemClock.uptimeMillis() - pending.at > PLAYER_COMMAND_TTL_MS) {
                return@postDelayed
            }
            Log.d(KEYS_TAG, "fallback #${pending.id} $command")
            when {
                command == "seek:10" ->
                    webView.evaluateJavascript(PlayerAdBlocker.seekScript(10), null)
                command == "seek:-10" ->
                    webView.evaluateJavascript(PlayerAdBlocker.seekScript(-10), null)
                useIframe -> tapCenter()
                else -> webView.evaluateJavascript(
                    PlayerAdBlocker.TOGGLE_PLAY_SCRIPT,
                    null
                )
            }
        }, 450)
    }

    /**
     * Moves through the episode/source queue of the current series.
     * Returns false when there is nothing to switch to, so the caller can
     * fall back to a time seek.
     */
    private fun switchEpisode(delta: Int): Boolean {
        if (episodeIndex !in episodeUrls.indices) return false
        val target = episodeIndex + delta
        if (target !in episodeUrls.indices) return false
        val now = SystemClock.elapsedRealtime()
        if (now - lastEpisodeSwitchAt < EPISODE_SWITCH_COOLDOWN_MS) return true
        lastEpisodeSwitchAt = now
        episodeIndex = target
        markCurrentEpisodeWatched()
        startUrl = episodeUrls[episodeIndex]
        pageTitle = episodeTitles.getOrNull(episodeIndex) ?: pageTitle
        isLoading = true
        loadProgress = 0
        errorMessage = null
        loadStartUrl()
        return true
    }

    /** Opens a chapter directly from the series list in the player. */
    private fun selectEpisode(index: Int) {
        if (index !in episodeUrls.indices || index == episodeIndex) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastEpisodeSwitchAt < EPISODE_SWITCH_COOLDOWN_MS) return
        markCurrentEpisodeWatched()
        lastEpisodeSwitchAt = now
        episodeIndex = index
        startUrl = episodeUrls[index]
        pageTitle = episodeTitles.getOrNull(index) ?: pageTitle
        isLoading = true
        loadProgress = 0
        errorMessage = null
        loadStartUrl()
    }

    /**
     * D-pad "mouse" for provider players whose controls live inside a
     * cross-origin iframe and are only reachable with touches (language,
     * server list, settings...). The WebView receives real MotionEvents, so
     * the page behaves exactly as if an external mouse had clicked it.
     */
    private fun movePointer(keyCode: Int, repeatCount: Int) {
        val step = 0.022f * (1 + repeatCount.coerceAtMost(4))
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP ->
                pointerY = (pointerY - step).coerceIn(0.02f, 0.98f)
            KeyEvent.KEYCODE_DPAD_DOWN ->
                pointerY = (pointerY + step).coerceIn(0.02f, 0.98f)
            KeyEvent.KEYCODE_DPAD_LEFT ->
                pointerX = (pointerX - step).coerceIn(0.02f, 0.98f)
            KeyEvent.KEYCODE_DPAD_RIGHT ->
                pointerX = (pointerX + step).coerceIn(0.02f, 0.98f)
        }
    }

    private fun clickAtPointer() {
        val width = webView.width
        val height = webView.height
        if (width <= 0 || height <= 0) return
        dispatchTap(
            (pointerX * width).coerceIn(1f, width - 1f),
            (pointerY * height).coerceIn(1f, height - 1f)
        )
    }

    private fun togglePointerMode() {
        pointerMode = !pointerMode
        if (pointerMode) {
            pointerX = 0.5f
            pointerY = 0.5f
        }
    }

    /**
     * Hides the Compose bar and gives the D-pad back to the WebView, so
     * left/right seek and OK play/pause keep working after using the menu.
     */
    private fun hideControls() {
        controlsVisible = false
        if (::webView.isInitialized) webView.requestFocus()
    }

    private fun changeVideoFitMode(mode: VideoFitMode) {
        videoFitMode = mode
        videoFitModeId = mode.id
        showVideoFitDialog = false
        getSharedPreferences("blooders_tv_prefs", MODE_PRIVATE)
            .edit()
            .putString("video_fit_mode", mode.id)
            .apply()
        webView.evaluateJavascript(
            "window.__bloodersFitTick && window.__bloodersFitTick()",
            null
        )
    }

    @SuppressLint("JavascriptInterface")
    private fun setupVideoFit() {
        webView.addJavascriptInterface(VideoFitBridge(), PlayerVideoFit.BRIDGE_NAME)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                PlayerVideoFit.SCRIPT,
                setOf("*")
            )
        }
    }

    private inner class VideoFitBridge {
        @JavascriptInterface
        fun getMode(): String = videoFitModeId

        @JavascriptInterface
        fun onVideoState(playing: Boolean, width: Int, height: Int) {
            runOnUiThread { webVideoPlaying = playing && width > 0 && height > 0 }
        }
    }

    /**
     * Bridge used by [PLAYER_KEYS_SCRIPT]. Every frame polls it, so commands
     * reach the provider player even when it is inside a cross-origin iframe.
     * Each frame applies a command only once per id.
     */
    @SuppressLint("JavascriptInterface")
    private fun setupPlayerKeys() {
        try {
            webView.addJavascriptInterface(PlayerKeysBridge(), "BloodersKeys")
        } catch (_: Throwable) {
            return
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                PLAYER_KEYS_SCRIPT,
                setOf("*")
            )
        }
    }

    private inner class PlayerKeysBridge {
        @JavascriptInterface
        fun poll(): String {
            val pending = pendingCommand ?: return ""
            if (SystemClock.uptimeMillis() - pending.at > PLAYER_COMMAND_TTL_MS) return ""
            return "${pending.id}:${pending.text}"
        }

        /**
         * Called by a frame only after it applied the command to a video.
         * Without it the command is considered undelivered and the Activity
         * falls back to a touch/JS action after 450 ms.
         */
        @JavascriptInterface
        fun ack(id: String) {
            val pending = pendingCommand ?: return
            if (id == pending.id.toString()) {
                playerCommandDelivered = true
                Log.d(KEYS_TAG, "ack #$id ${pending.text}")
            }
        }
    }

    private fun dispatchTap(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 80, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun tapCenter() {
        val width = webView.width
        val height = webView.height
        if (width <= 0 || height <= 0) return
        dispatchTap(width / 2f, height / 2f)
    }

    private fun tapSkipArea() {
        val width = webView.width
        val height = webView.height
        if (width <= 0 || height <= 0) return
        dispatchTap(width * 0.88f, height * 0.93f)
    }

    @SuppressLint("JavascriptInterface")
    private fun setupAutoNext() {
        if (episodeIndex !in 0 until episodeUrls.lastIndex) return
        webView.addJavascriptInterface(AutoNextBridge(), "BloodersBridge")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                AUTO_NEXT_SCRIPT,
                setOf("*")
            )
        }
    }

    private inner class AutoNextBridge {
        @JavascriptInterface
        fun onVideoEnded() {
            runOnUiThread { playNextEpisode() }
        }
    }

    private inner class ShieldBridge {
        @JavascriptInterface
        fun reportGamblingFrame(url: String) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                // The guard only reports its own frame after checking it;
                // re-check natively so a page cannot force arbitrary reloads.
                if (PlayerAdBlocker.isGamblingBlocked(url, blockGamblingAds)) {
                    restoreAfterBlockedNavigation()
                }
            }
        }
    }

    private fun markCurrentEpisodeWatched() {
        val key = episodeWatchKeys.getOrNull(episodeIndex).orEmpty()
        if (key.isNotBlank()) {
            WebEpisodeWatchStore.mark(this, key)
        }
    }

    private fun playNextEpisode() {
        if (episodeIndex !in 0 until episodeUrls.lastIndex) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastAutoNextAt < 2_500L) return
        lastAutoNextAt = now

        episodeIndex++
        markCurrentEpisodeWatched()
        startUrl = episodeUrls[episodeIndex]
        pageTitle = episodeTitles.getOrNull(episodeIndex)
            ?: pageTitle
        isLoading = true
        loadProgress = 0
        errorMessage = null
        loadStartUrl()
    }

    /**
     * Cosmetic blockers and the popup shim are skipped only for providers
     * that detect them and refuse to start the video (FacilitoPlay's inner
     * player shows "Disable ADBlock plugin and allow pop-ups").
     */
    private val activeExtensions: List<WebExtension>
        get() = if (disableBuiltinAdblock) {
            extensions.filterNot {
                it.isBuiltIn &&
                    (it.id == "ext_ublock_video" || it.id == "ext_popup_redirect_shield")
            }
        } else {
            extensions
        }

    private fun installDocumentStartExtensions() {
        val active = activeExtensions
        if (active.isEmpty()) return
        // Document-start injection is the only way to reach cross-origin
        // provider iframes. Keep it enabled for every supported WebView so
        // ad blocking works on all video sources, including TV boxes.
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val script = ExtensionEngine.generateAllFramesScript(active)
        if (script.isBlank()) return
        extensionScriptHandler = WebViewCompat.addDocumentStartJavaScript(
            webView,
            script,
            setOf("*")
        )
    }

    /**
     * The network filter cannot see a casino overlay created by an unknown
     * ad/tracker script (the creative URL is not the casino domain, only its
     * click target is). Inject the DOM guard in every frame at document-start
     * so it also reaches cross-origin provider iframes, independently of the
     * provider-compatibility mode that disables the cosmetic adblock.
     */
    private fun installGamblingGuard() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        gamblingGuardHandler = WebViewCompat.addDocumentStartJavaScript(
            webView,
            PlayerAdBlocker.gamblingGuardScript(blockGamblingAds, BuildConfig.DEBUG),
            setOf("*")
        )
    }

    private fun loadStartUrl() {
        if (PlayerAdBlocker.isGamblingBlocked(startUrl, blockGamblingAds)) {
            errorMessage = "Enlace de casino bloqueado. Elige otra fuente para reproducir."
            isLoading = false
            loadProgress = 100
            return
        }
        if (useIframe) {
            val safeUrl = startUrl
                .replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1.0">
                  <style>
                    html, body { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; }
                    iframe { position:fixed; inset:0; width:100%; height:100%; border:0; }
                  </style>
                </head>
                <body>
                  <iframe src="$safeUrl"
                    width="100%" height="100%"
                    data-blooders-provider="1"
                    allow="autoplay; fullscreen; encrypted-media; picture-in-picture"
                    allowfullscreen
                    referrerpolicy="origin"></iframe>
                </body>
                </html>
            """.trimIndent()
            webView.loadDataWithBaseURL(referer, html, "text/html", "UTF-8", null)
        } else {
            webView.loadUrl(startUrl, mapOf("Referer" to referer))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        chromeMajorVersion = Regex("Chrome/(\\d+)")
            .find(WebSettings.getDefaultUserAgent(this))
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 128
        webView.setBackgroundColor(AndroidColor.BLACK)
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = when {
                useIframe -> mobileUserAgent(chromeMajorVersion)
                desktopMode -> desktopUserAgent(chromeMajorVersion)
                else -> null
            }
            textZoom = 100
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setAcceptThirdPartyCookies(webView, true)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                if (legacyWebView && request != null &&
                    LegacyWebPatcher.shouldPatch(request)
                ) {
                    LegacyWebPatcher.responseFor(request)?.let { return it }
                }
                // One scan instead of two: this callback runs for every single
                // resource of every page, including large JS bundles.
                val isAd = PlayerAdBlocker.isAdUrl(url, blockGamblingAds)
                val mainFrameAd = request?.isForMainFrame == true && isAd
                // Casino/betting redirects are blocked even when the
                // provider embed disabled the cosmetic adblock: they arrive
                // as full-page subframes that cover the video player. Pin-Up
                // is a hard block; other brands follow the user's toggle.
                val gamblingAd = PlayerAdBlocker.isGamblingBlocked(url, blockGamblingAds)
                val blockedByExtension = !disableBuiltinAdblock &&
                    request?.isForMainFrame == false &&
                    extensionNetworkFilter.shouldBlock(url)
                if (mainFrameAd || gamblingAd ||
                    (!disableBuiltinAdblock && (isAd || blockedByExtension))
                ) {
                    // Neutral stubs instead of empty bodies: a missing/adblocked
                    // resource is exactly what the providers' anti-adblock
                    // scripts look for.
                    return PlayerAdBlocker.createShieldResponse(url)
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return true
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    // intent://, market://, about:blank, data: ... are ad redirects.
                    return true
                }
                val mainFrame = request?.isForMainFrame == true
                if (mainFrame && !isAllowedTopLevelNavigation(url)) {
                    // Ad landings on rotating domains try to replace the
                    // wrapper/provider with a full-screen casino page.
                    return true
                }
                if (PlayerAdBlocker.isAdUrl(url, blockGamblingAds) &&
                    (!disableBuiltinAdblock || mainFrame ||
                        PlayerAdBlocker.isGamblingUrl(url))
                ) {
                    return true
                }
                if (!disableBuiltinAdblock && extensionNetworkFilter.shouldBlock(url)) {
                    return true
                }

                // Extension redirect rules apply to top-level navigations.
                val redirect = extensionNetworkFilter.redirectFor(url)
                if (redirect != null && redirect != url) {
                    view?.loadUrl(redirect)
                    return true
                }
                if (extensionNetworkFilter.shouldUpgradeToHttps(url)) {
                    view?.loadUrl(url.replaceFirst("http://", "https://"))
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                val target = url.orEmpty()
                if ((target.startsWith("http://", true) ||
                        target.startsWith("https://", true)) &&
                    !isAllowedTopLevelNavigation(target)
                ) {
                    // Server-side/JS redirects can commit before the
                    // navigation callback cancels them. Restore our player.
                    view?.stopLoading()
                    restoreAfterBlockedNavigation()
                    return
                }
                if (target.isNotBlank() &&
                    PlayerAdBlocker.isGamblingBlocked(target, blockGamblingAds) &&
                    !PlayerAdBlocker.isGamblingBlocked(startUrl, blockGamblingAds)
                ) {
                    // Some POST/JS redirects bypass shouldOverrideUrlLoading.
                    // Never leave the player on the casino page: restore the
                    // provider page instead (with a small anti-loop guard).
                    view?.stopLoading()
                    restoreAfterBlockedNavigation()
                    return
                }
                if (!useIframe && url == "about:blank" && startUrl.isNotBlank() &&
                    !restoringFromBlank
                ) {
                    // Some providers open a blank ad page and write the ad
                    // into it. Restore the actual player instead.
                    restoringFromBlank = true
                    view?.stopLoading()
                    view?.loadUrl(startUrl)
                    return
                }
                isLoading = true
                loadProgress = 5
                errorMessage = null
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                view?.evaluateJavascript(
                    PlayerAdBlocker.gamblingGuardScript(blockGamblingAds, BuildConfig.DEBUG),
                    null
                )
                if (!disableBuiltinAdblock) {
                    // Early anti-detection pass for WebViews without
                    // DOCUMENT_START_SCRIPT support. Idempotent.
                    view?.evaluateJavascript(AdBlockStealth.SCRIPT, null)
                }
                if (url != null) {
                    val extensionScript =
                        ExtensionEngine.generateInjectionScript(activeExtensions, url)
                    if (extensionScript.isNotBlank()) {
                        view?.evaluateJavascript(extensionScript, null)
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isLoading = false
                loadProgress = 100
                // Fallback for WebViews without document-start scripts.
                view?.evaluateJavascript(
                    PlayerAdBlocker.gamblingGuardScript(blockGamblingAds, BuildConfig.DEBUG),
                    null
                )
                if (!disableBuiltinAdblock) {
                    view?.evaluateJavascript(AdBlockStealth.SCRIPT, null)
                    view?.evaluateJavascript(PlayerAdBlocker.PAGE_SCRIPT, null)
                }
                view?.evaluateJavascript(PlayerAdBlocker.AUTOPLAY_SCRIPT, null)
                view?.evaluateJavascript(PlayerVideoFit.SCRIPT, null)
                // Main-frame fallback for WebViews without document-start
                // scripts; the guard inside the script keeps it idempotent.
                view?.evaluateJavascript(PLAYER_KEYS_SCRIPT, null)
                if (episodeIndex in 0 until episodeUrls.lastIndex) {
                    view?.evaluateJavascript(AUTO_NEXT_SCRIPT, null)
                }
                view?.evaluateJavascript(
                    PlayerAdBlocker.playbackSpeedScript(playbackSpeed),
                    null
                )
                view?.requestFocus()
                if (useIframe) {
                    // TukiPlay's Clean Player auto-plays by itself; synthetic
                    // taps would pause it or hit its own controls.
                    if (!tukiplayEmbedMode) {
                        // Cross-origin iframes cannot be scripted; a synthetic tap
                        // in the centre presses the provider's own play overlay.
                        webView.postDelayed({ tapCenter() }, 1_800)
                        if (!unlimplayEmbedMode && !vimeusEmbedMode) {
                            // Tap the usual lower-right "Saltar anuncio" position
                            // without touching the central play/pause area. Skipped
                            // on provider embeds: that corner is part of their own
                            // bar (idioma, servidores, expandir, PiP).
                            listOf(3_500L, 4_200L, 4_900L, 5_600L, 6_300L, 7_000L, 7_700L)
                                .forEach { delayMs ->
                                    webView.postDelayed({ tapSkipArea() }, delayMs)
                                }
                        }
                    }
                }
                if (url != null) {
                    val extensionScript =
                        ExtensionEngine.generateInjectionScript(activeExtensions, url)
                    if (extensionScript.isNotBlank()) {
                        view?.evaluateJavascript(extensionScript, null)
                    }
                }
                val title = view?.title
                if (isUsablePageTitle(title)) {
                    pageTitle = title!!
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    isLoading = false
                    errorMessage = "No se pudo abrir el reproductor. Revisa tu conexión e inténtalo de nuevo."
                    fallbackVimeusEmbedIfNeeded()
                } else if (isEmbedFrameRequest(request)) {
                    // The wrapper page loaded fine, but the provider's page
                    // inside it did not. Without this the user would only see a
                    // black screen and not know the channel is offline.
                    isLoading = false
                    loadProgress = 100
                    errorMessage =
                        "El canal no está disponible en el proveedor (fallo de red). Prueba con otro canal o reintenta."
                    fallbackVimeusEmbedIfNeeded()
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                val status = errorResponse?.statusCode ?: 0
                if (request?.isForMainFrame == true && status >= 400) {
                    fallbackVimeusEmbedIfNeeded()
                } else if (isEmbedFrameRequest(request) && status >= 400) {
                    isLoading = false
                    loadProgress = 100
                    errorMessage =
                        "El proveedor respondió $status. Ese canal ya no está publicado; prueba con otro."
                    fallbackVimeusEmbedIfNeeded()
                }
            }

            /**
             * A 4K stream decoded inside WebView can exhaust the renderer
             * process on low-RAM TV boxes. Returning true prevents Android's
             * default behavior (killing the whole app) and returns the user to
             * the catalogue with a clear message instead.
             */
            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                if (view !== webView) return true
                Log.e("PlayerWeb", "WebView renderer gone, didCrash=${detail?.didCrash()}")
                runCatching {
                    removeCustomFitButton()
                    customView?.let { custom -> (custom.parent as? ViewGroup)?.removeView(custom) }
                    customView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                }
                if (isFinishing || isDestroyed) return true
                Toast.makeText(
                    applicationContext,
                    "El reproductor web se quedó sin memoria. " +
                        "Vuelve a intentarlo o usa el reproductor nativo.",
                    Toast.LENGTH_LONG
                ).show()
                finish()
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                loadProgress = newProgress
                isLoading = newProgress < 100
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                // The wrapper document has no title of its own and reports
                // "about:blank"; never show that instead of the channel name.
                if (isUsablePageTitle(title)) pageTitle = title!!
            }

            // JS dialogs are answered natively instead of patching
            // window.alert/window.confirm, which anti-adblock scripts detect.
            override fun onJsAlert(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                result?.confirm()
                return true
            }

            override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                result?.cancel()
                return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                result?.cancel()
                return true
            }

            override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
                if (customView != null || view == null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                isFullscreenVideo = true
                controlsVisible = false
                hideSystemBars()

                val decor = window.decorView as? FrameLayout
                decor?.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                view.setBackgroundColor(AndroidColor.BLACK)

                // The provider's native fullscreen view is added above the
                // Compose UI. Keep one small native shortcut above it so the
                // fit controls remain reachable in that state.
                val density = resources.displayMetrics.density
                val fitButton = android.widget.ImageButton(this@PlayerWebActivity).apply {
                    setImageResource(android.R.drawable.ic_menu_crop)
                    setColorFilter(AndroidColor.WHITE)
                    setBackgroundColor(0x99000000.toInt())
                    contentDescription = "Sin barras negras"
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setOnClickListener { showVideoFitDialog = true }
                }
                decor?.addView(
                    fitButton,
                    FrameLayout.LayoutParams(
                        (46 * density).toInt(),
                        (46 * density).toInt(),
                        android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.END
                    ).apply {
                        rightMargin = (12 * density).toInt()
                    }
                )
                customFitButton = fitButton
            }

            override fun onHideCustomView() {
                removeCustomFitButton()
                val view = customView ?: return
                (view.parent as? ViewGroup)?.removeView(view)
                customView = null
                isFullscreenVideo = false
                controlsVisible = true
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                webView.visibility = View.VISIBLE
                hideSystemBars()
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                // Never allow provider pop-unders to create a second window.
                return false
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                request?.deny()
            }
        }
    }

    /**
     * Back never closes the player on the first press: it reveals the icon
     * menu. A second press inside [BACK_EXIT_WINDOW_MS] leaves the player, so
     * a single accidental Back cannot stop the playback.
     */
    private fun removeCustomFitButton() {
        customFitButton?.let { button ->
            (button.parent as? ViewGroup)?.removeView(button)
        }
        customFitButton = null
    }

    private fun handleBack() {
        val now = SystemClock.elapsedRealtime()
        if (showVideoFitDialog) {
            showVideoFitDialog = false
            return
        }
        if (now - lastBackPressAt in 0..BACK_EXIT_WINDOW_MS) {
            lastBackPressAt = 0L
            exitHintVisible = false
            exitHintJob?.cancel()
            finish()
            return
        }
        lastBackPressAt = now

        pointerMode = false
        if (customView != null) {
            removeCustomFitButton()
            val view = customView
            if (view != null) {
                (view.parent as? ViewGroup)?.removeView(view)
            }
            customView = null
            isFullscreenVideo = false
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
        }
        controlsVisible = true
        controlsFocusRequest++
        exitHintVisible = true
        exitHintJob?.cancel()
        exitHintJob = lifecycleScope.launch {
            delay(BACK_EXIT_WINDOW_MS)
            exitHintVisible = false
        }
    }

    private fun retry() {
        errorMessage = null
        if (startUrl.isNotBlank()) {
            loadStartUrl()
        }
    }

    private fun toggleDesktopMode() {
        desktopMode = !desktopMode
        webView.settings.userAgentString = when {
            useIframe -> mobileUserAgent(chromeMajorVersion)
            desktopMode -> desktopUserAgent(chromeMajorVersion)
            else -> null
        }
        webView.reload()
    }

    private fun cycleSpeed() {
        val currentIndex = SPEEDS.indexOfFirst { it == playbackSpeed }.coerceAtLeast(0)
        playbackSpeed = SPEEDS[(currentIndex + 1) % SPEEDS.size]
        webView.evaluateJavascript(
            PlayerAdBlocker.playbackSpeedScript(playbackSpeed),
            null
        )
    }

    private fun enterPipMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        } catch (_: Throwable) {
            // Device without PiP support: keep playing in the normal window.
        }
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun isTelevisionOrLargeScreen(): Boolean {
        val uiMode = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        return uiMode == Configuration.UI_MODE_TYPE_TELEVISION ||
            resources.configuration.screenWidthDp >= 840
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isPip = isInPictureInPictureMode
        controlsVisible = !isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        mediaSession?.isActive = false
        // onStop is not called while in Picture-in-Picture, so video audio keeps
        // playing there. Anywhere else we release WebView timers to save battery.
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode
        if (!inPip && ::webView.isInitialized) {
            webView.onPause()
            webView.pauseTimers()
        }
    }

    override fun onStart() {
        super.onStart()
        mediaSession?.isActive = true
        if (::webView.isInitialized) {
            webView.onResume()
            webView.resumeTimers()
        }
    }

    override fun onDestroy() {
        try {
            mediaSession?.release()
            mediaSession = null
            removeCustomFitButton()
            customView?.let { view -> (view.parent as? ViewGroup)?.removeView(view) }
            customView = null
            if (::webView.isInitialized) {
                webView.stopLoading()
                webView.destroy()
            }
        } catch (_: Throwable) {
            // Nothing else to release.
        }
        super.onDestroy()
    }
}

@Composable
private fun PlayerWebScreen(
    webView: WebView,
    title: String,
    isLoading: Boolean,
    progress: Int,
    errorMessage: String?,
    desktopMode: Boolean,
    playbackSpeed: Float,
    controlsVisible: Boolean,
    controlsFocusRequest: Int,
    isPip: Boolean,
    isFullscreenVideo: Boolean,
    pointerMode: Boolean,
    pointerX: Float,
    pointerY: Float,
    shareUrl: String,
    embeddedPlayer: Boolean,
    exitHintVisible: Boolean,
    videoFitMode: VideoFitMode,
    isSeries: Boolean,
    episodeTitles: List<String>,
    currentEpisodeIndex: Int,
    onSelectEpisode: (Int) -> Unit,
    onOpenVideoFit: () -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onToggleDesktop: () -> Unit,
    onCycleSpeed: () -> Unit,
    onEnterPip: () -> Unit,
    onTogglePointer: () -> Unit,
    onRetry: () -> Unit,
    onShowControls: () -> Unit,
    onHideControls: () -> Unit,
    onComposeFocusChanged: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    var shareVisible by remember { mutableStateOf(false) }
    var pointerHintVisible by remember { mutableStateOf(false) }
    var webControlsHintVisible by remember { mutableStateOf(false) }
    var episodeListVisible by remember { mutableStateOf(false) }
    var selectedEpisode by remember { mutableIntStateOf(currentEpisodeIndex.coerceAtLeast(0)) }
    val episodeListState = rememberLazyListState()
    val episodeListFocusRequester = remember { FocusRequester() }
    val topBarFocusRequester = remember { FocusRequester() }
    var topBarFocused by remember { mutableStateOf(false) }
    var handleFocused by remember { mutableStateOf(false) }
    var handleFocusRequest by remember { mutableIntStateOf(0) }
    val showEpisodeListButton = isSeries && episodeTitles.size > 1

    // The Activity needs to know when a Compose control owns the D-pad: only
    // then OK/left/right must navigate the UI instead of the video.
    LaunchedEffect(topBarFocused, handleFocused, episodeListVisible) {
        onComposeFocusChanged(topBarFocused || handleFocused || episodeListVisible)
    }

    LaunchedEffect(currentEpisodeIndex) {
        if (currentEpisodeIndex >= 0) selectedEpisode = currentEpisodeIndex
    }

    LaunchedEffect(showEpisodeListButton) {
        if (!showEpisodeListButton) episodeListVisible = false
    }

    LaunchedEffect(episodeListVisible) {
        if (episodeListVisible) {
            delay(80)
            runCatching { episodeListFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(selectedEpisode) {
        if (episodeListVisible) {
            runCatching { episodeListState.animateScrollToItem(selectedEpisode) }
        }
    }

    BackHandler {
        when {
            episodeListVisible -> episodeListVisible = false
            shareVisible -> shareVisible = false
            else -> onBack()
        }
    }

    LaunchedEffect(embeddedPlayer, isLoading, pointerMode) {
        if (embeddedPlayer && !isLoading && !pointerMode) {
            webControlsHintVisible = true
            delay(8000)
            webControlsHintVisible = false
        } else if (pointerMode) {
            webControlsHintVisible = false
        }
    }

    // MENU/Back ask the bar to take D-pad focus once it is on screen.
    LaunchedEffect(controlsFocusRequest, controlsVisible) {
        if (controlsFocusRequest > 0 && controlsVisible) {
            // The bar composes in the same frame the request arrives, so the
            // first attempt can fail with "FocusRequester is not initialized".
            // Wait for composition, then retry once if focus did not land.
            delay(140)
            runCatching { topBarFocusRequester.requestFocus() }
            delay(180)
            if (!topBarFocused) {
                runCatching { topBarFocusRequester.requestFocus() }
            }
        }
    }

    // The tiny handle can also be pressed with OK on the remote. Only in that
    // case (not on a touch tap) focus moves into the bar.
    LaunchedEffect(handleFocusRequest) {
        if (handleFocusRequest > 0) {
            runCatching { topBarFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(controlsVisible, topBarFocused) {
        if (!controlsVisible) {
            topBarFocused = false
        } else if (!topBarFocused) {
            // Touch users keep the previous 5 s auto-hide. While the bar owns
            // the D-pad focus it stays until MENU hides it, so navigation
            // never races the timer.
            delay(5000)
            onHideControls()
        }
    }

    LaunchedEffect(pointerMode) {
        if (pointerMode) {
            pointerHintVisible = true
            delay(4000)
            pointerHintVisible = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val cursorHalfPx = with(density) { 16.dp.toPx() }

        AndroidView(
            factory = { webView },
            modifier = Modifier
                .fillMaxSize()
                .testTag("nsrplay_webview")
        )

        if (!isPip && !isFullscreenVideo && controlsVisible) {
            // A compact floating control stays over the provider's own UI. It
            // is separate from the top bar so it does not compete with the web
            // player's language/server controls. It follows the same auto-hide
            // cycle as the bar: it disappears with the controls after the
            // timeout (or with MENU) and comes back when controls are shown,
            // so the yellow "sin barras negras" badge never stays on screen
            // permanently. The same action remains reachable from the bar.
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .border(
                        width = if (videoFitMode.isActive) 2.dp else 1.dp,
                        color = if (videoFitMode.isActive) Color(0xFFCCFF00)
                        else Color(0x55FFFFFF),
                        shape = CircleShape
                    )
                    .focusProperties { canFocus = false }
                    .clickable(onClick = onOpenVideoFit)
                    .testTag("player_video_fit_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AspectRatio,
                    contentDescription = "Sin barras negras: ${videoFitMode.label}",
                    tint = if (videoFitMode.isActive) Color(0xFFCCFF00) else Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        if (isLoading && progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
                color = Color(0xFFCCFF00),
                trackColor = Color(0x33000000)
            )
        }

        if (errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE6000000)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(320.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0F1722))
                        .padding(20.dp)
                ) {
                    Text(
                        text = "No se pudo cargar el reproductor",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = errorMessage,
                        color = Color(0xFF9FB0C0),
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.size(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onClose,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1E2833),
                                contentColor = Color(0xFFC0CAD5)
                            )
                        ) {
                            Text("Cerrar", fontSize = 12.sp)
                        }
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFCCFF00),
                                contentColor = Color.Black
                            )
                        ) {
                            Text("Reintentar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (!isPip && !isFullscreenVideo) {
            if (controlsVisible) {
                PlayerTopBar(
                    title = title,
                    desktopMode = desktopMode,
                    playbackSpeed = playbackSpeed,
                    pointerMode = pointerMode,
                    videoFitMode = videoFitMode,
                    showEpisodeList = showEpisodeListButton,
                    onOpenEpisodeList = { episodeListVisible = true },
                    takeFocus = !episodeListVisible,
                    focusRequester = topBarFocusRequester,
                    onFocusChanged = { topBarFocused = it },
                    onBack = onBack,
                    onReload = onReload,
                    onToggleDesktop = onToggleDesktop,
                    onCycleSpeed = onCycleSpeed,
                    onEnterPip = onEnterPip,
                    onTogglePointer = onTogglePointer,
                    onShare = { shareVisible = true },
                    onOpenVideoFit = onOpenVideoFit,
                    onHide = onHideControls,
                    onClose = onClose
                )
            } else {
                // Tiny always-available handle: tap / D-pad center shows controls.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable {
                            onShowControls()
                            if (handleFocused) handleFocusRequest++
                        }
                        .onFocusChanged { handleFocused = it.hasFocus }
                        .focusable()
                        .onPreviewKeyEvent { event ->
                            val native = event.nativeKeyEvent
                            if (native.action == KeyEvent.ACTION_DOWN &&
                                (native.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                                    native.keyCode == KeyEvent.KEYCODE_DPAD_UP)
                            ) {
                                onShowControls()
                                handleFocusRequest++
                                true
                            } else {
                                false
                            }
                        }
                        .testTag("player_controls_handle"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Mostrar controles",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (episodeListVisible && showEpisodeListButton && !isPip && !isFullscreenVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(300.dp)
                    .background(Color(0xF00B1319))
                    .border(1.dp, Color(0xFF1E2F3F))
                    .padding(12.dp)
                    .focusRequester(episodeListFocusRequester)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        val native = event.nativeKeyEvent
                        if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                        val last = episodeTitles.lastIndex
                        when (native.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                selectedEpisode = if (selectedEpisode <= 0) last else selectedEpisode - 1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                selectedEpisode = if (selectedEpisode >= last) 0 else selectedEpisode + 1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                selectedEpisode = if (selectedEpisode <= 0) last else selectedEpisode - 1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                selectedEpisode = if (selectedEpisode >= last) 0 else selectedEpisode + 1
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                if (native.repeatCount == 0) {
                                    onSelectEpisode(selectedEpisode)
                                    episodeListVisible = false
                                    onHideControls()
                                }
                                true
                            }
                            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE,
                            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                                episodeListVisible = false
                                true
                            }
                            else -> false
                        }
                    }
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Capítulos (${episodeTitles.size})",
                            color = Color(0xFFCCFF00),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        androidx.compose.material3.IconButton(
                            onClick = { episodeListVisible = false }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cerrar lista",
                                tint = Color.White
                            )
                        }
                    }
                    Spacer(modifier = Modifier.size(8.dp))
                    LazyColumn(
                        state = episodeListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(episodeTitles, key = { index, _ -> "ep:$index" }) { index, label ->
                            val current = index == currentEpisodeIndex
                            val focused = index == selectedEpisode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (current) Color(0xFFCCFF00) else Color(0xFF131E28))
                                    .border(
                                        width = if (focused) 2.dp else 1.dp,
                                        color = if (focused) Color(0xFFCCFF00) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable {
                                        onSelectEpisode(index)
                                        episodeListVisible = false
                                        onHideControls()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    color = if (current) Color.Black else Color(0xFF8F9DAA),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(28.dp)
                                )
                                Text(
                                    text = label,
                                    color = if (current) Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (pointerMode && !isPip) {
            val cursorCenterX = pointerX * widthPx
            val cursorCenterY = pointerY * heightPx
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (cursorCenterX - cursorHalfPx).roundToInt(),
                            (cursorCenterY - cursorHalfPx).roundToInt()
                        )
                    }
                    .size(32.dp)
                    .border(2.dp, Color(0xFFCCFF00), CircleShape)
                    .background(Color(0x33CCFF00), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(Color.White, CircleShape)
                )
            }

            if (pointerHintVisible) {
                Text(
                    text = "Puntero: OK = tocar · Atrás = salir · MENÚ = salir",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }

        if (exitHintVisible) {
            Text(
                text = "Pulsa Atrás otra vez para salir",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xE6000000))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        } else if (webControlsHintVisible && !pointerMode) {
            Text(
                text = "MENÚ: barra superior · OK/⏯: pausa · ←/→: 10 s",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC0F1722))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }

        if (isPip) {
            // Keep PiP clean; the system overlay handles going back.
            Spacer(modifier = Modifier.size(0.dp))
        } else if (isLoading && progress == 0) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color(0xFFCCFF00)
            )
        }
    }

    if (shareVisible) {
        VideoShareDialog(
            url = shareUrl,
            title = title,
            onDismiss = { shareVisible = false }
        )
    }
}

@Composable
private fun PlayerTopBar(
    title: String,
    desktopMode: Boolean,
    playbackSpeed: Float,
    pointerMode: Boolean,
    videoFitMode: VideoFitMode,
    showEpisodeList: Boolean,
    onOpenEpisodeList: () -> Unit,
    takeFocus: Boolean,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onToggleDesktop: () -> Unit,
    onCycleSpeed: () -> Unit,
    onEnterPip: () -> Unit,
    onTogglePointer: () -> Unit,
    onShare: () -> Unit,
    onOpenVideoFit: () -> Unit,
    onHide: () -> Unit,
    onClose: () -> Unit
) {
    // The bar keeps the D-pad focus itself and moves an index highlight across
    // its buttons. They are not focusable, so Compose focus search can never
    // leave the bar or lose a key while it is open.
    var selected by remember { mutableIntStateOf(0) }
    val actions: List<() -> Unit> = listOf(
        onBack,
        onReload,
        onShare,
        onTogglePointer,
        onCycleSpeed,
        onOpenVideoFit,
        onToggleDesktop,
        onEnterPip,
        if (showEpisodeList) onOpenEpisodeList else null,
        onClose
    ).filterNotNull()
    val count = actions.size
    val episodeActionIndex = if (showEpisodeList) 8 else -1
    val closeActionIndex = count - 1

    LaunchedEffect(takeFocus) {
        if (!takeFocus) return@LaunchedEffect
        selected = 0
        // FocusRequester needs one composition before it can take focus.
        delay(80)
        if (takeFocus) runCatching { focusRequester.requestFocus() }
    }

    DisposableEffect(Unit) {
        onDispose { onFocusChanged(false) }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xE6000000), Color(0x99000000), Color.Transparent)
                )
            )
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .focusable()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                val firstPress = native.repeatCount == 0
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        selected = (selected - 1 + count) % count
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        selected = (selected + 1) % count
                        true
                    }
                    // Up/down leave the menu and give the D-pad back to the
                    // video (seek with left/right). MENU also hides it.
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        onHide()
                        true
                    }
                    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                        onHide()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (firstPress) actions.getOrNull(selected)?.invoke()
                        true
                    }
                    else -> false
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        ControlIcon(
            icon = Icons.Default.ArrowBack,
            description = "Volver",
            selected = selected == 0,
            onClick = onBack
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp)
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Reproductor NSRPlay",
                color = Color(0xFFB8C6D3),
                fontSize = 10.sp,
                maxLines = 1
            )
        }

        ControlIcon(
            icon = Icons.Default.Refresh,
            description = "Recargar",
            selected = selected == 1,
            onClick = onReload
        )

        // Opens the share sheet (or an external fullscreen player).
        ControlIcon(
            icon = Icons.Default.Share,
            description = "Compartir video",
            selected = selected == 2,
            onClick = onShare
        )

        // D-pad mouse for controls that live inside cross-origin iframes.
        ControlIcon(
            icon = Icons.Default.AdsClick,
            description = "Puntero para controles web",
            selected = selected == 3,
            tint = if (pointerMode) Color(0xFFCCFF00) else Color.White,
            onClick = onTogglePointer
        )

        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(
                    if (selected == 4) Color(0xFFCCFF00).copy(alpha = 0.18f)
                    else Color.Transparent
                )
                .border(
                    width = if (selected == 4) 2.dp else 1.dp,
                    color = if (selected == 4) Color(0xFFCCFF00) else Color.Transparent,
                    shape = CircleShape
                )
                .focusProperties { canFocus = false }
                .clickable(onClick = onCycleSpeed)
                .testTag("player_speed_button"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (playbackSpeed == playbackSpeed.toInt().toFloat()) {
                    "${playbackSpeed.toInt()}x"
                } else {
                    "${playbackSpeed}x"
                },
                color = Color(0xFFCCFF00),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Same "sin barras negras" dialog as the floating shortcut, now
        // reachable with the remote from the bar.
        ControlIcon(
            icon = Icons.Default.AspectRatio,
            description = "Sin barras negras: ${videoFitMode.label}",
            selected = selected == 5,
            tint = if (videoFitMode.isActive) Color(0xFFCCFF00) else Color.White,
            onClick = onOpenVideoFit
        )

        ControlIcon(
            icon = Icons.Default.DesktopWindows,
            description = "Modo escritorio",
            selected = selected == 6,
            tint = if (desktopMode) Color(0xFFCCFF00) else Color.White,
            onClick = onToggleDesktop
        )

        ControlIcon(
            icon = Icons.Default.PictureInPicture,
            description = "Picture in picture",
            selected = selected == 7,
            onClick = onEnterPip
        )

        if (showEpisodeList) {
            ControlIcon(
                icon = Icons.Default.FormatListBulleted,
                description = "Lista de capítulos",
                selected = selected == episodeActionIndex,
                onClick = onOpenEpisodeList
            )
        }

        ControlIcon(
            icon = Icons.Default.Close,
            description = "Cerrar reproductor",
            selected = selected == closeActionIndex,
            onClick = onClose
        )
    }
}

@Composable
private fun ControlIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    selected: Boolean,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(
                if (selected) Color(0xFFCCFF00).copy(alpha = 0.18f)
                else Color.Transparent
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Color(0xFFCCFF00) else Color.Transparent,
                shape = CircleShape
            )
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (selected) Color(0xFFCCFF00) else tint,
            modifier = Modifier.size(19.dp)
        )
    }
}
