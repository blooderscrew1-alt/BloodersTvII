package com.example.webplayer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.delay

/**
 * Muted live preview of an HTML iframe (web) channel inside the TV mini
 * player.
 *
 * The fullscreen player wraps these provider pages in its own iframe and uses
 * the provider's own UI. This preview mirrors that loading model so the
 * channel actually starts, but:
 *
 *  - it never takes focus (the Compose card above owns the D-pad and opens
 *    the fullscreen player),
 *  - every frame is muted through a document-start script, because the user
 *    only wants to see the channel, not hear it next to the native player,
 *  - media keeps playing while the preview is visible, and is paused while
 *    the app goes to background or the fullscreen player opens (a provider
 *    would otherwise see two simultaneous connections for the same channel),
 *  - top-level navigations are dropped: the provider page lives inside the
 *    wrapper iframe, so anything that tries to take over the WebView is an ad
 *    redirect.
 */
@Composable
fun EmbedPreviewView(
    url: String,
    primaryColor: Color,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLoading by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }

    // Reuse one WebView for every previewed channel. Creating and destroying a
    // WebView on each D-pad zap is one of the heaviest things a low-end TV box
    // can do; only the page inside it changes now.
    val holder = remember {
        EmbedPreviewHolder(
            context = context,
            onLoading = {
                isLoading = true
                hasError = false
            },
            onLoaded = { isLoading = false },
            onError = {
                isLoading = false
                hasError = true
            }
        )
    }

    // A short debounce skips channels the user only passes through while
    // zapping, so the provider is not hammered with abandoned page loads.
    LaunchedEffect(url) {
        isLoading = true
        hasError = false
        delay(180)
        holder.load(url)
        // The wrapper document finishes loading well before the provider's
        // page inside the iframe does, so the spinner also has a short timeout
        // of its own instead of waiting for another page event.
        delay(1_500)
        isLoading = false
    }

    DisposableEffect(holder, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> holder.backToForeground()
                Lifecycle.Event.ON_RESUME -> holder.resume()
                Lifecycle.Event.ON_PAUSE -> holder.pause()
                Lifecycle.Event.ON_STOP -> holder.releaseForBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            holder.resume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.destroy()
        }
    }

    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { holder.webView },
            modifier = Modifier.fillMaxSize()
        )

        if (isLoading && !hasError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC0B1117)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = primaryColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Conectando vista previa...",
                        color = Color(0xFF8F9DAA),
                        fontSize = 10.sp
                    )
                }
            }
        }

        if (hasError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xDD0B1117)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Vista previa no disponible",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Toca para abrir el canal",
                        color = Color(0xFF8F9DAA),
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (!hasError && !isLoading) {
            Text(
                text = "Vista previa sin audio",
                color = Color(0xFFC3D1DE),
                fontSize = 9.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0x99000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // A native WebView swallows touches, so a transparent Compose layer
        // above it turns any tap into "open the fullscreen player". It is not
        // focusable on purpose: the parent card keeps the D-pad/OK handling.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(onOpen) {
                    detectTapGestures {
                        holder.pause()
                        onOpen()
                    }
                }
        )
    }
}

private class EmbedPreviewHolder(
    context: Context,
    private val onLoading: () -> Unit,
    private val onLoaded: () -> Unit,
    private val onError: () -> Unit
) {
    private val bridge = PreviewControlBridge()
    val webView: WebView = WebView(context)
    private var destroyed = false
    private var embedUrl: String = ""
    private var blockGamblingAds: Boolean = true
    // True between ON_STOP and ON_START: the WebView was emptied so the
    // hardware video decoder is released while another player is in front.
    private var released = false

    init {
        configure(context)
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun configure(context: Context) {
        blockGamblingAds = context.getSharedPreferences(
            "blooders_tv_prefs",
            Context.MODE_PRIVATE
        ).getBoolean("block_gambling_ads", true)
        webView.setBackgroundColor(AndroidColor.BLACK)
        // The preview is display-only: keys stay on the Compose card.
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false
        webView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        webView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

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
            // Same mobile UA the fullscreen embed player uses: providers
            // serve their touch player for it.
            userAgentString = previewUserAgent(context)
            textZoom = 100
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        try {
            webView.addJavascriptInterface(bridge, PREVIEW_BRIDGE_NAME)
        } catch (_: Throwable) {
            // Preview keeps working without the pause hook.
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                PREVIEW_SCRIPT,
                setOf("*")
            )
            // Mini previews load the same provider embeds as the fullscreen
            // player. Shield them from the Pin-Up overlay too, otherwise the
            // casino page covers the channel while the user zaps.
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                PlayerAdBlocker.gamblingGuardScript(blockGamblingAds),
                setOf("*")
            )
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val target = request?.url?.toString() ?: return null
                if (PlayerAdBlocker.isGamblingBlocked(target, blockGamblingAds)) {
                    return PlayerAdBlocker.createShieldResponse(target)
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val target = request?.url?.toString() ?: return true
                if (!target.startsWith("http://") && !target.startsWith("https://")) {
                    return true
                }
                // Only the wrapper document may own the WebView. The channel
                // lives in the wrapper's iframe, so a top-level navigation is
                // an ad/login redirect the preview must not follow.
                return request?.isForMainFrame == true
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                view?.evaluateJavascript(
                    PlayerAdBlocker.gamblingGuardScript(blockGamblingAds),
                    null
                )
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                onLoaded()
                view?.evaluateJavascript(PREVIEW_SCRIPT, null)
                view?.evaluateJavascript(
                    PlayerAdBlocker.gamblingGuardScript(blockGamblingAds),
                    null
                )
                // WebViews without document-start scripts cannot run the
                // script inside the cross-origin iframe; the main frame is
                // still muted here as a best effort.
                if (!WebViewFeature.isFeatureSupported(
                        WebViewFeature.DOCUMENT_START_SCRIPT
                    )
                ) {
                    view?.evaluateJavascript(SILENCE_SCRIPT, null)
                }
                // The provider's play overlay lives inside the cross-origin
                // iframe, where JavaScript cannot reach it. The fullscreen
                // player presses it with a synthetic tap; do the same.
                webView.postDelayed({ tapCenter() }, 1_800)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                val failed = request?.url?.toString() ?: return
                if (failed == embedUrl || failed.trimEnd('/') == embedUrl.trimEnd('/')) {
                    onError()
                }
            }

            /**
             * A 4K preview renderer that runs out of memory must not take the
             * whole app down. Destroy the dead WebView, show the preview error
             * state and let the caller open the channel in the full player.
             */
            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                if (view !== webView) return true
                destroy()
                onError()
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(
                view: View?,
                callback: CustomViewCallback?
            ) {
                // Never let the provider take over the mini player with its
                // own fullscreen surface; the user opens fullscreen himself.
                callback?.onCustomViewHidden()
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                return false
            }
        }
    }

    fun load(url: String) {
        if (destroyed || url.isBlank()) return
        if (url == embedUrl && !released && webView.url != null) {
            // Same channel selected again: keep the already decoded frame.
            return
        }
        embedUrl = url
        released = false
        onLoading()
        runCatching { webView.stopLoading() }
        val safeUrl = url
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
        // Keep the request same-origin with the embed host, exactly like the
        // fullscreen player: some providers reject a foreign referer.
        webView.loadDataWithBaseURL(previewReferer(embedUrl), html, "text/html", "UTF-8", null)
    }

    fun pause() {
        bridge.paused = true
        if (destroyed) return
        webView.onPause()
        webView.evaluateJavascript(PAUSE_SCRIPT, null)
    }

    fun resume() {
        bridge.paused = false
        if (destroyed) return
        if (released) {
            load(embedUrl)
            return
        }
        webView.onResume()
        webView.evaluateJavascript(SILENCE_SCRIPT, null)
    }

    /**
     * The screen was covered by the fullscreen player or the app went to the
     * background. Empty the WebView so its `MediaCodec` instance is freed:
     * many TV boxes only allow one or two simultaneous hardware decoders and
     * the fullscreen player needs one right now. [resume] reloads the embed.
     */
    fun releaseForBackground() {
        if (destroyed || released) return
        released = true
        bridge.paused = true
        webView.onPause()
        runCatching {
            webView.stopLoading()
            webView.loadUrl("about:blank")
        }
    }

    /** Called from ON_START, before ON_RESUME, to start reloading early. */
    fun backToForeground() {
        if (destroyed || !released) return
        bridge.paused = false
        load(embedUrl)
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        bridge.paused = true
        runCatching {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.removeAllViews()
            webView.destroy()
        }
    }

    private fun tapCenter() {
        if (destroyed || bridge.paused) return
        val width = webView.width
        val height = webView.height
        if (width <= 0 || height <= 0) return
        val now = SystemClock.uptimeMillis()
        val x = width / 2f
        val y = height / 2f
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 70, MotionEvent.ACTION_UP, x, y, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private class PreviewControlBridge {
        @Volatile
        var paused: Boolean = false

        @JavascriptInterface
        fun isPaused(): Boolean = paused
    }

    private companion object {
        const val PREVIEW_BRIDGE_NAME = "BloodersPreview"
        private val CHROME_VERSION = Regex("Chrome/(\\d+)")

        fun previewUserAgent(context: Context): String {
            val chrome = CHROME_VERSION
                .find(WebSettings.getDefaultUserAgent(context))
                ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 128
            return "Mozilla/5.0 (Linux; Android 13; Pixel 7) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/$chrome.0.0.0 Mobile Safari/537.36"
        }

        fun previewReferer(url: String): String = runCatching {
            val uri = android.net.Uri.parse(url)
            val scheme = uri.scheme ?: return@runCatching null
            val host = uri.host ?: return@runCatching null
            "$scheme://$host/"
        }.getOrNull() ?: "https://localhost/"

        /**
         * Runs in every frame, including the cross-origin provider iframe.
         * Mutes the player, starts it if it is paused, and stops touching the
         * video once the preview is paused (app in background or fullscreen
         * playing the same channel).
         */
        val PREVIEW_SCRIPT = """
            (function() {
                if (window.__bloodersPreviewInstalled) return;
                window.__bloodersPreviewInstalled = true;

                function isPaused() {
                    try {
                        return !!(window.BloodersPreview &&
                            window.BloodersPreview.isPaused &&
                            window.BloodersPreview.isPaused());
                    } catch (e) { return false; }
                }

                function silence() {
                    try {
                        var videos = document.querySelectorAll('video');
                        for (var i = 0; i < videos.length; i++) {
                            var v = videos[i];
                            v.muted = true;
                            try { v.volume = 0; } catch (e) {}
                            // Keep the stream embedded: never ask for the
                            // device's fullscreen surface from the preview.
                            try { v.setAttribute('playsinline', ''); } catch (e) {}
                            try {
                                if (isPaused()) {
                                    v.pause();
                                } else if (v.paused) {
                                    var p = v.play();
                                    if (p && p.catch) p.catch(function() {});
                                }
                            } catch (e) {}
                        }
                        var audios = document.querySelectorAll('audio');
                        for (var j = 0; j < audios.length; j++) {
                            var a = audios[j];
                            a.muted = true;
                            try { a.volume = 0; } catch (e) {}
                            if (isPaused()) {
                                try { a.pause(); } catch (e) {}
                            }
                        }
                    } catch (e) {}
                }

                function pressPlay() {
                    if (isPaused()) return;
                    try {
                        var first = document.querySelector('video');
                        if (first && !first.paused) return;
                        var selectors = [
                            '.vjs-big-play-button',
                            '.jw-display-icon-container',
                            '.plyr__control[data-plyr="play"]',
                            '[aria-label*="play" i]',
                            '[aria-label*="reproducir" i]',
                            '[class*="play-button"]',
                            '[class*="playButton"]'
                        ];
                        for (var i = 0; i < selectors.length; i++) {
                            var button = document.querySelector(selectors[i]);
                            if (button) { button.click(); return; }
                        }
                    } catch (e) {}
                }

                silence();
                var tries = 0;
                var starter = setInterval(function() {
                    silence();
                    pressPlay();
                    tries++;
                    var video = document.querySelector('video');
                    if (tries > 12 || (video && !video.paused)) clearInterval(starter);
                }, 800);
                setInterval(silence, 2_000);
                try {
                    var observer = new MutationObserver(function() {
                        silence();
                        // Once the player exists the periodic pass is enough;
                        // observing every DOM mutation was very costly on TV boxes.
                        try {
                            if (document.querySelector('video')) observer.disconnect();
                        } catch (e) {}
                    });
                    observer.observe(
                        document.documentElement,
                        { childList: true, subtree: true }
                    );
                } catch (e) {}
                document.addEventListener('visibilitychange', silence, true);
                document.addEventListener('click', function() {
                    setTimeout(silence, 0);
                }, true);
            })();
        """.trimIndent()

        val SILENCE_SCRIPT = """
            (function() {
                try {
                    var videos = document.querySelectorAll('video');
                    for (var i = 0; i < videos.length; i++) {
                        videos[i].muted = true;
                        try { videos[i].volume = 0; } catch (e) {}
                    }
                    var audios = document.querySelectorAll('audio');
                    for (var j = 0; j < audios.length; j++) {
                        audios[j].muted = true;
                        try { audios[j].volume = 0; } catch (e) {}
                    }
                } catch (e) {}
            })();
        """.trimIndent()

        val PAUSE_SCRIPT = """
            (function() {
                try {
                    var videos = document.querySelectorAll('video');
                    for (var i = 0; i < videos.length; i++) {
                        try { videos[i].pause(); } catch (e) {}
                    }
                    var audios = document.querySelectorAll('audio');
                    for (var j = 0; j < audios.length; j++) {
                        try { audios[j].pause(); } catch (e) {}
                    }
                } catch (e) {}
            })();
        """.trimIndent()
    }
}
