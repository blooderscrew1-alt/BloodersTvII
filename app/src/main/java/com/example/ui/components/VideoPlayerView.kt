package com.example.ui.components

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.player.ExternalPlayerManager
import com.example.data.player.SmartPlayerManager

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerView(
    playerManager: SmartPlayerManager,
    modifier: Modifier = Modifier,
    showNativeControls: Boolean = false,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT
) {
    val context = LocalContext.current
    val isBuffering by playerManager.isBuffering.collectAsState()
    val errorMessage by playerManager.errorMessage.collectAsState()
    val isMp2Audio by playerManager.mp2Audio.collectAsState()
    val streamUrl by playerManager.streamUrl.collectAsState()
    val streamTitle by playerManager.streamTitle.collectAsState()
    val activePlayer by playerManager.player.collectAsState()

    // Reading SharedPreferences inside composition performed disk I/O on every
    // recomposition (up to once per second in the fullscreen player).
    val ambilightFix = remember(context) {
        context.getSharedPreferences("blooders_tv_prefs", 0)
            .getBoolean("ambilight_fix", false)
    }
    val playerView = remember(ambilightFix, showNativeControls) {
        val view = if (ambilightFix) {
            LayoutInflater.from(context)
                .inflate(com.example.R.layout.view_player_texture, null) as PlayerView
        } else {
            PlayerView(context)
        }
        view.apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            useController = showNativeControls
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER) // handled in compose
            setResizeMode(resizeMode)
            if (ambilightFix) {
                setLayerType(View.LAYER_TYPE_NONE, null)
            }
        }
    }

    LaunchedEffect(playerView, resizeMode) {
        playerView.setResizeMode(resizeMode)
    }

    // The manager releases the ExoPlayer/decoder when the app goes to the
    // background and builds a fresh one on resume. Re-attaching here keeps the
    // surface on the live player instead of a released instance.
    LaunchedEffect(playerView, activePlayer) {
        if (playerView.player !== activePlayer) {
            playerView.player = activePlayer
        }
    }

    DisposableEffect(playerView) {
        onDispose {
            // Detach the surface so the decoder is released when this player
            // view leaves the composition (tab change / navigation).
            playerView.player = null
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            factory = { playerView },
            modifier = Modifier.fillMaxSize()
        )

        if (isMp2Audio) {
            Text(
                text = "Audio MP2 · usa «Otra app» para escucharlo",
                color = Color(0xFFFFD54F),
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .background(Color(0x99000000))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        if (isBuffering) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x55000000)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = Color(0xFFCCFF00),
                    modifier = Modifier.size(42.dp),
                    strokeWidth = 3.dp
                )
            }
        }

        if (errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = errorMessage ?: "Error de transmisión",
                        color = Color(0xFFFF5252),
                        fontSize = 13.sp
                    )
                    if (!streamUrl.isNullOrBlank()) {
                        Text(
                            text = "Abrir en otra app",
                            color = Color(0xFFCCFF00),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xCC1B2836))
                                .focusProperties { canFocus = false }
                                .clickable {
                                    playerManager.pause()
                                    ExternalPlayerManager.open(
                                        context,
                                        streamUrl!!,
                                        streamTitle ?: "Video",
                                        manual = true
                                    )
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}
