package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.example.data.iptv.IptvEpisode
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.model.VideoFitMode
import com.example.data.player.SmartPlayerManager
import com.example.data.repository.IptvRepository
import com.example.ui.components.VideoFitDialog
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.VideoShareDialog
import com.example.webplayer.PlayerWebActivity
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val IPTV_TAG = "BloodersIptvKeys"

@OptIn(UnstableApi::class)
@Composable
fun FullscreenPlayerScreen(
    currentItem: PlaylistItem,
    repository: IptvRepository,
    playerManager: SmartPlayerManager,
    episodeQueue: List<IptvEpisode> = emptyList(),
    onClose: () -> Unit,
    primaryColor: Color = Color(0xFFCCFF00),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val allItems by repository.items.collectAsState()
    val watchedIds by repository.watchedEpisodeIds.collectAsState()
    val isPlaying by playerManager.isPlaying.collectAsState()
    val videoAspectRatio by playerManager.videoAspectRatio.collectAsState()
    val videoFitMode by repository.videoFitMode.collectAsState()
    val mp2Audio by playerManager.mp2Audio.collectAsState()
    val currentPos by playerManager.currentPosition.collectAsState()
    val duration by playerManager.duration.collectAsState()
    val playbackEnded by playerManager.playbackEnded.collectAsState()
    val hasEpisodeQueue = episodeQueue.isNotEmpty()

    var activeItem by remember { mutableStateOf(currentItem) }
    var showControls by remember { mutableStateOf(true) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var showFitDialog by remember { mutableStateOf(false) }
    var openedVlcFor by remember { mutableStateOf<String?>(null) }
    var showShareDialog by remember { mutableStateOf(false) }
    var exitHintVisible by remember { mutableStateOf(false) }
    var barFocused by remember { mutableStateOf(false) }
    var lastBackPressAt by remember { mutableStateOf(0L) }
    val channelListFocusRequester = remember { FocusRequester() }
    val drawerFocusRequester = remember { FocusRequester() }
    val rootFocusRequester = remember { FocusRequester() }

    val screenAspectRatio = if (configuration.screenHeightDp > 0) {
        configuration.screenWidthDp.toFloat() / configuration.screenHeightDp.toFloat()
    } else {
        16f / 9f
    }
    val autoFill = videoFitMode == VideoFitMode.AUTO &&
        videoAspectRatio > 0f &&
        abs(videoAspectRatio - screenAspectRatio) > 0.06f
    val effectiveResizeMode = when (videoFitMode) {
        VideoFitMode.AUTO ->
            if (autoFill) AspectRatioFrameLayout.RESIZE_MODE_FILL
            else AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoFitMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        VideoFitMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        VideoFitMode.FIT, VideoFitMode.OFF -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    LaunchedEffect(mp2Audio, activeItem.id) {
        if (mp2Audio && openedVlcFor != activeItem.id) {
            openedVlcFor = activeItem.id
            playerManager.openVlcFallback()
        }
    }

    fun switchTo(item: PlaylistItem) {
        // Embed entries are web pages, not HLS streams. Leaving the native
        // fullscreen player and opening the WebView engine avoids ExoPlayer
        // trying to parse the embed URL.
        val embedUrl = item.embedPlaybackUrl
        if (embedUrl != null) {
            playerManager.stop()
            onClose()
            // Chain adjacent embeds so the media keys keep zapping channels
            // or series episodes inside the WebView engine.
            val embedQueue = if (hasEpisodeQueue) {
                episodeQueue.map { it.item }
            } else {
                allItems.filter {
                    it.type == item.type &&
                        it.category == item.category &&
                        it.embedPlaybackUrl != null
                }
            }.filter { it.embedPlaybackUrl != null }
            PlayerWebActivity.openEmbed(
                context = context,
                url = embedUrl,
                title = item.name,
                queueUrls = embedQueue.map { it.embedPlaybackUrl ?: "" },
                queueTitles = embedQueue.map { it.name },
                queueIndex = embedQueue.indexOfFirst { it.id == item.id }
            )
            return
        }
        val resumePosition = if (item.type != ItemType.LIVE) {
            repository.history.value.firstOrNull { it.itemId == item.id }?.positionMs ?: 0L
        } else {
            0L
        }
        activeItem = item
        if (item.type == ItemType.LIVE) {
            repository.rememberTvChannel(item)
        }
        playerManager.playStream(item.streamUrl, resumePosition)
    }

    // Related channels in same category. Series playback uses its episode queue.
    val channelList = remember(allItems, activeItem, hasEpisodeQueue) {
        if (hasEpisodeQueue) {
            emptyList()
        } else {
            allItems.filter { it.type == activeItem.type && it.category == activeItem.category }
                .ifEmpty { allItems.filter { it.type == activeItem.type } }
        }
    }

    fun seekBy(deltaMs: Long) {
        if (deltaMs < 0L) {
            playerManager.seekTo(maxOf(0L, currentPos + deltaMs))
        } else {
            val max = if (duration > 0L) duration else currentPos + deltaMs
            playerManager.seekTo(minOf(max, currentPos + deltaMs))
        }
    }

    /** Next/previous episode, channel or movie in the current list. */
    fun switchRelative(delta: Int): Boolean {
        val items = if (hasEpisodeQueue) {
            episodeQueue.map { it.item }
        } else {
            channelList
        }
        val idx = items.indexOfFirst { it.id == activeItem.id }
        if (idx < 0) return false
        val target = idx + delta
        if (target !in items.indices) return false
        switchTo(items[target])
        return true
    }

    /**
     * Media buttons of the remote. Android routes them through the active
     * media session instead of the window, so the Compose key handlers never
     * see them unless a session forwards them here.
     */
    fun handleMediaButton(keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> playerManager.togglePlayPause()
            KeyEvent.KEYCODE_MEDIA_PLAY -> playerManager.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP ->
                playerManager.pause()
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (activeItem.type != ItemType.LIVE) seekBy(10_000L)
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (activeItem.type != ItemType.LIVE) seekBy(-10_000L)
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (!switchRelative(1) && activeItem.type != ItemType.LIVE) {
                    seekBy(10_000L)
                }
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (!switchRelative(-1) && activeItem.type != ItemType.LIVE) {
                    seekBy(-10_000L)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        val session = com.example.player.PlayerMediaSession.create(context) { event ->
            if (event.action == KeyEvent.ACTION_DOWN) handleMediaButton(event.keyCode)
        }
        session.isActive = true
        onDispose {
            session.isActive = false
            session.release()
        }
    }

    // Continue with the next episode automatically when the current one ends.
    LaunchedEffect(playbackEnded, activeItem.id, episodeQueue) {
        if (playbackEnded && hasEpisodeQueue) {
            val index = episodeQueue.indexOfFirst { it.item.id == activeItem.id }
            if (index >= 0 && index < episodeQueue.lastIndex) {
                switchTo(episodeQueue[index + 1].item)
            }
        }
    }

    // Auto record watch history periodically. Throttled so a 500 ms position
    // tick does not write SharedPreferences twice per second.
    LaunchedEffect(activeItem) {
        if (activeItem.type != ItemType.LIVE) {
            while (true) {
                delay(3000)
                if (duration > 0L) {
                    repository.recordWatchHistory(activeItem, currentPos, duration)
                }
            }
        }
    }

    // Auto hide controls after 4 seconds, but keep them while the channel
    // drawer is open or the bar owns the D-pad focus.
    LaunchedEffect(showControls, showChannelDrawer, barFocused) {
        if (showControls && !showChannelDrawer && !barFocused) {
            delay(4500)
            showControls = false
        }
    }

    LaunchedEffect(showControls, showChannelDrawer) {
        if (showControls && !showChannelDrawer) {
            // AnimatedVisibility needs one frame before its child can take
            // focus on a TV box.
            delay(200)
            runCatching { channelListFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showChannelDrawer) {
        if (showChannelDrawer) {
            delay(100)
            runCatching { drawerFocusRequester.requestFocus() }
        }
    }

    // With the bar hidden there is no button holding the D-pad focus, so the
    // player itself must take it: otherwise media/seek keys never reach
    // onKeyEvent and the remote seems dead. Re-assert it because some boxes
    // drop focus after the bar's exit animation.
    LaunchedEffect(showControls, showChannelDrawer) {
        if (!showControls && !showChannelDrawer) {
            while (true) {
                val focused = runCatching { rootFocusRequester.requestFocus() }.isSuccess
                if (!focused) Log.d(IPTV_TAG, "root focus request failed")
                delay(300)
            }
        }
    }

    // Back always reveals the icon menu. Only a quick second press leaves the
    // player, so an accidental Back cannot interrupt playback.
    BackHandler {
        if (showShareDialog) {
            showShareDialog = false
            return@BackHandler
        }
        if (showFitDialog) {
            showFitDialog = false
            return@BackHandler
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressAt in 0..2_000L) {
            lastBackPressAt = 0L
            exitHintVisible = false
            onClose()
        } else {
            lastBackPressAt = now
            showChannelDrawer = false
            showControls = true
            exitHintVisible = true
            Toast.makeText(
                context,
                "Pulsa Atrás otra vez para salir",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    LaunchedEffect(exitHintVisible) {
        if (exitHintVisible) {
            delay(2_000L)
            exitHintVisible = false
        }
    }

    // Keys that the player owns while the control bar is hidden. They are
    // handled in the preview phase so a leftover focused child cannot swallow
    // them (or activate a button) after the bar animates out.
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .pointerInput(showControls) {
                detectTapGestures { showControls = !showControls }
            }
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                Log.d(
                    IPTV_TAG,
                    "preview key=${native.keyCode} controls=$showControls " +
                        "drawer=$showChannelDrawer focused=$barFocused"
                )
                if (showControls || showChannelDrawer) return@onPreviewKeyEvent false
                val firstPress = native.repeatCount == 0
                when (native.keyCode) {
                    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                        if (firstPress) showControls = true
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (firstPress) playerManager.togglePlayPause()
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        if (firstPress) playerManager.play()
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                        if (firstPress) playerManager.pause()
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (activeItem.type != ItemType.LIVE) seekBy(10_000L)
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (activeItem.type != ItemType.LIVE) seekBy(-10_000L)
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        if (!switchRelative(1) && activeItem.type != ItemType.LIVE) {
                            seekBy(10_000L)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        if (!switchRelative(-1) && activeItem.type != ItemType.LIVE) {
                            seekBy(-10_000L)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (activeItem.type != ItemType.LIVE) {
                            seekBy(-10_000L)
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (activeItem.type != ItemType.LIVE) {
                            seekBy(10_000L)
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (firstPress) playerManager.togglePlayPause()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        switchRelative(-1)
                        showControls = true
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        switchRelative(1)
                        showControls = true
                        true
                    }
                    else -> false
                }
            }
            .onKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    val firstPress = keyEvent.nativeKeyEvent.repeatCount == 0
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                            if (firstPress) {
                                if (showChannelDrawer) {
                                    showChannelDrawer = false
                                    showControls = true
                                } else {
                                    showControls = !showControls
                                }
                            }
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            if (firstPress) playerManager.togglePlayPause()
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            if (firstPress) playerManager.play()
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                            if (firstPress) playerManager.pause()
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            if (activeItem.type != ItemType.LIVE) seekBy(10_000L)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (activeItem.type != ItemType.LIVE) seekBy(-10_000L)
                            true
                        }
                        // Next/Previous: next episode of the series, or the
                        // next channel/movie of the current IPTV list.
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            if (!switchRelative(1) && activeItem.type != ItemType.LIVE) {
                                seekBy(10_000L)
                            }
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            if (!switchRelative(-1) && activeItem.type != ItemType.LIVE) {
                                seekBy(-10_000L)
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (!showControls && !showChannelDrawer &&
                                activeItem.type != ItemType.LIVE
                            ) {
                                seekBy(-10_000L)
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!showControls && !showChannelDrawer &&
                                activeItem.type != ItemType.LIVE
                            ) {
                                seekBy(10_000L)
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            // OK is play/pause while the bar is hidden, like the
                            // remote's own media key. With the bar open the
                            // focused button handles OK, so the menu stays
                            // navigable. MENU still opens the bar.
                            if (!showControls && !showChannelDrawer) {
                                if (firstPress) playerManager.togglePlayPause()
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (showControls || showChannelDrawer) {
                                // Let D-pad navigation reach the menu buttons.
                                false
                            } else {
                                switchRelative(-1)
                                showControls = true
                                true
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (showControls || showChannelDrawer) {
                                false
                            } else {
                                switchRelative(1)
                                showControls = true
                                true
                            }
                        }
                        else -> false
                    }
                } else false
            }
            .testTag("fullscreen_player_container")
    ) {
        // Video Player View
        VideoPlayerView(
            playerManager = playerManager,
            resizeMode = effectiveResizeMode,
            modifier = Modifier.fillMaxSize()
        )

        if (exitHintVisible) {
            Text(
                text = "Pulsa Atrás otra vez para salir",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xE6000000))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }

        // Overlay Controls (Matches Screenshot 2!)
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { barFocused = it.hasFocus }
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xAA000000),
                                Color.Transparent,
                                Color(0xDD000000)
                            )
                        )
                    )
            ) {
                // Top Bar: Back & Title
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .align(Alignment.TopStart),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x66000000))
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Volver",
                            tint = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeItem.name,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeItem.category,
                            color = Color(0xFFB0BEC5),
                            fontSize = 12.sp
                        )
                    }

                    // Share the current video address, or hand it to an
                    // external player that starts its own fullscreen window.
                    IconButton(
                        onClick = { showShareDialog = true },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x66000000))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Compartir video",
                            tint = Color.White
                        )
                    }
                }

                // Center Play/Pause & Rewind/Forward for VOD
                if (activeItem.type != ItemType.LIVE) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { playerManager.seekTo(maxOf(0L, currentPos - 10_000L)) },
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0x66000000))
                        ) {
                            Icon(Icons.Default.FastRewind, contentDescription = "Retroceder 10s", tint = Color.White)
                        }

                        IconButton(
                            onClick = { playerManager.togglePlayPause() },
                            modifier = Modifier.size(64.dp).clip(CircleShape).background(primaryColor)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pausa",
                                tint = Color.Black,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        IconButton(
                            onClick = { playerManager.seekTo(minOf(duration, currentPos + 10_000L)) },
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0x66000000))
                        ) {
                            Icon(Icons.Default.FastForward, contentDescription = "Adelantar 10s", tint = Color.White)
                        }
                    }
                }

                // Bottom Controls Bar (Matches Screenshot 2!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    // Continuous Red line for Live or Slider for VOD
                    if (activeItem.type == ItemType.LIVE) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color(0xFFE50914), RoundedCornerShape(2.dp))
                        )
                    } else {
                        Slider(
                            value = if (duration > 0) currentPos.toFloat() / duration.toFloat() else 0f,
                            onValueChange = { percent ->
                                playerManager.seekTo((percent * duration).toLong())
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = primaryColor,
                                activeTrackColor = primaryColor,
                                inactiveTrackColor = Color(0x66FFFFFF)
                            ),
                            modifier = Modifier.fillMaxWidth().height(16.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Left: "• EN VIVO" + Channel Name
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                        ) {
                            if (activeItem.type == ItemType.LIVE) {
                                Text(
                                    text = "• EN VIVO",
                                    color = Color(0xFFFF2A42),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            }
                            Text(
                                text = activeItem.name,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Right: Horizontally scrollable action buttons
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = if (hasEpisodeQueue) "Lista de episodios" else "Lista de canales",
                                color = Color(0xFFC0CAD5),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clickable { showChannelDrawer = !showChannelDrawer }
                                    .padding(end = 4.dp)
                            )

                            // Quick Channel List button with lime pill accent (Screenshot 2!)
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (showChannelDrawer) primaryColor else primaryColor.copy(alpha = 0.9f))
                                    .focusRequester(channelListFocusRequester)
                                    .focusable()
                                    .clickable { showChannelDrawer = !showChannelDrawer },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FormatListBulleted,
                                    contentDescription = if (hasEpisodeQueue) "Lista de episodios" else "Lista de canales",
                                    tint = Color.Black,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Sin barras negras: abre las opciones de detección
                            // y estirado/relleno del video.
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (videoFitMode.isActive) {
                                            primaryColor.copy(alpha = 0.22f)
                                        } else {
                                            Color(0xFF1E2833)
                                        }
                                    )
                                    .clickable { showFitDialog = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AspectRatio,
                                    contentDescription = "Sin barras negras: ${videoFitMode.label}",
                                    tint = if (videoFitMode.isActive) primaryColor else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // HD badge
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF1E2833))
                                    .padding(horizontal = 7.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "HD",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // PIP / Fullscreen Icon
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF1E2833))
                                    .clickable { onClose() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PictureInPicture,
                                    contentDescription = "Modo Ventana",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showShareDialog) {
            VideoShareDialog(
                url = activeItem.streamUrl,
                title = activeItem.name,
                onDismiss = { showShareDialog = false }
            )
        }

        if (showFitDialog) {
            VideoFitDialog(
                current = videoFitMode,
                primaryColor = primaryColor,
                videoDetected = videoAspectRatio > 0f && isPlaying,
                onSelect = {
                    repository.setVideoFitMode(it)
                    showFitDialog = false
                },
                onDismiss = { showFitDialog = false }
            )
        }

        // Side Drawer Channel List (Matches Screenshot 2 "Lista de canales")
        AnimatedVisibility(
            visible = showChannelDrawer,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(280.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF00B1319))
                    .border(BorderStroke(1.dp, Color(0xFF1E2F3F)))
                    .padding(12.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hasEpisodeQueue) {
                                "Episodios (${episodeQueue.size})"
                            } else {
                                "Canales (${channelList.size})"
                            },
                            color = primaryColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )

                        IconButton(
                            onClick = { showChannelDrawer = false },
                            modifier = Modifier.focusRequester(drawerFocusRequester)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
                        }
                    }

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (hasEpisodeQueue) {
                            items(episodeQueue, key = { it.item.id }) { episode ->
                                val isSelected = episode.item.id == activeItem.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSelected) primaryColor else Color(0xFF131E28))
                                        .clickable {
                                            switchTo(episode.item)
                                            showChannelDrawer = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "T${episode.season}E${episode.episode}",
                                        color = if (isSelected) Color.Black else Color(0xFF8F9DAA),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.width(48.dp)
                                    )
                                    Text(
                                        text = episode.title,
                                        color = if (isSelected) Color.Black else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (watchedIds.contains(episode.item.id)) {
                                        Text(
                                            text = "VISTO",
                                            color = if (isSelected) Color.Black else primaryColor,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.padding(start = 4.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            items(channelList) { ch ->
                                val isSelected = ch.id == activeItem.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSelected) primaryColor else Color(0xFF131E28))
                                        .clickable {
                                            switchTo(ch)
                                            showChannelDrawer = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = (ch.channelNumber ?: "").toString(),
                                        color = if (isSelected) Color.Black else Color(0xFF8F9DAA),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.width(30.dp)
                                    )
                                    Text(
                                        text = ch.name,
                                        color = if (isSelected) Color.Black else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun BorderStroke(dp: androidx.compose.ui.unit.Dp, color: Color) = androidx.compose.foundation.BorderStroke(dp, color)
