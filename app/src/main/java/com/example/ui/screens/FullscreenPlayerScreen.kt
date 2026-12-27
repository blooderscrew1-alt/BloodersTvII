package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.SystemClock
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.example.data.iptv.IptvEpisode
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.model.VideoFitMode
import com.example.data.player.ExternalPlayerManager
import com.example.data.player.SmartPlayerManager
import com.example.data.repository.IptvRepository
import com.example.ui.components.ServerSelectionDialog
import com.example.ui.components.TrackSelectionDialog
import com.example.ui.components.VideoFitDialog
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.VideoShareDialog
import com.example.webplayer.PlayerWebActivity
import kotlinx.coroutines.delay
import kotlin.math.abs

/** How often the playback position is persisted while watching (seconds). */
private const val PLAYBACK_HISTORY_INTERVAL_SECONDS = 15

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
    val allItems by repository.visibleItems.collectAsState()
    val watchedIds by repository.watchedEpisodeIds.collectAsState()
    val isPlaying by playerManager.isPlaying.collectAsState()
    val videoAspectRatio by playerManager.videoAspectRatio.collectAsState()
    val videoFitMode by repository.videoFitMode.collectAsState()
    val mp2Audio by playerManager.mp2Audio.collectAsState()
    val trackState by playerManager.tracksState.collectAsState()
    val serverOptions by playerManager.serverOptions.collectAsState()
    // Position/duration are collected only by the small progress bar below.
    // Collecting them here recomposed the whole player tree every second.
    val playbackEnded by playerManager.playbackEnded.collectAsState()
    val hasEpisodeQueue = episodeQueue.isNotEmpty()

    var activeItem by remember { mutableStateOf(currentItem) }
    val isSeriesContent = activeItem.type == ItemType.SERIES
    var showControls by remember { mutableStateOf(true) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var showServersDialog by remember { mutableStateOf(false) }
    var showFitDialog by remember { mutableStateOf(false) }
    var openedExternalFor by remember { mutableStateOf<String?>(null) }
    var showShareDialog by remember { mutableStateOf(false) }
    var exitHintVisible by remember { mutableStateOf(false) }
    var controlsInteraction by remember { mutableIntStateOf(0) }
    var selectedRow by remember { mutableIntStateOf(0) }
    var selectedCol by remember { mutableIntStateOf(0) }
    var lastBackPressAt by remember { mutableStateOf(0L) }
    val drawerFocusRequester = remember { FocusRequester() }
    val rootFocusRequester = remember { FocusRequester() }

    val hasCenterRow = !activeItem.isLiveContent
    // Row 0: Back/Share, row 1: seeking/play (VOD only),
    // last row: list/other app/servers/tracks/fit/close.
    val rowSizes = if (hasCenterRow) intArrayOf(2, 3, 6) else intArrayOf(2, 6)
    val bottomRow = rowSizes.lastIndex

    // Badge of the bottom bar: the current resolution ("1080p", "4K"...) when
    // known, falling back to the historic "HD" label for unknown metadata.
    val qualityBadge = trackState.currentQualityLabel
        ?.takeIf { it.endsWith("p") || it.endsWith("K") }
        ?: "HD"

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
        if (mp2Audio && openedExternalFor != activeItem.id) {
            openedExternalFor = activeItem.id
            playerManager.openExternalFallback()
        }
    }

    /** Sends the current channel/movie/series to the secondary player. */
    fun openExternalPlayer() {
        playerManager.pause()
        ExternalPlayerManager.open(
            context,
            activeItem.streamUrl,
            activeItem.name,
            manual = true
        )
    }

    fun switchTo(item: PlaylistItem) {
        val resolved = repository.items.value.firstOrNull { it.id == item.id } ?: item
        // Embed entries are web pages, not HLS streams. Leaving the native
        // fullscreen player and opening the WebView engine avoids ExoPlayer
        // trying to parse the embed URL.
        val embedUrl = resolved.embedPlaybackUrl
        if (embedUrl != null) {
            playerManager.stop()
            onClose()
            // Chain adjacent embeds so the media keys keep zapping channels
            // or series chapters inside the WebView engine.
            val embedEpisodes = if (hasEpisodeQueue) {
                episodeQueue.filter { it.item.embedPlaybackUrl != null }
            } else {
                emptyList()
            }
            val embedQueue = if (embedEpisodes.isNotEmpty()) {
                embedEpisodes.map { it.item }
            } else {
                allItems.filter {
                    it.type == resolved.type &&
                        it.category == resolved.category &&
                        it.embedPlaybackUrl != null
                }
            }.filter { it.embedPlaybackUrl != null }
            val queueTitles = if (embedEpisodes.isNotEmpty()) {
                embedEpisodes.map { "T${it.season}E${it.episode} ${it.title}" }
            } else {
                embedQueue.map { it.name }
            }
            PlayerWebActivity.openEmbed(
                context = context,
                url = embedUrl,
                title = resolved.name,
                queueUrls = embedQueue.map { it.embedPlaybackUrl.orEmpty() },
                queueTitles = queueTitles,
                queueIndex = embedQueue.indexOfFirst { it.id == resolved.id },
                isSeries = hasEpisodeQueue || resolved.type == ItemType.SERIES
            )
            return
        }
        val resumePosition = if (!resolved.isLiveContent) {
            repository.history.value.firstOrNull { it.itemId == resolved.id }?.positionMs ?: 0L
        } else {
            0L
        }
        activeItem = resolved
        if (resolved.isLiveContent) {
            repository.rememberTvChannel(resolved)
        }
        playerManager.playStream(
            url = resolved.streamUrl,
            startPositionMs = resumePosition,
            isLive = resolved.isLiveContent,
            title = resolved.name,
            headers = resolved.headers,
            backups = resolved.backupStreams,
            category = resolved.category
        )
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

    // Built once per queue change instead of mapping on every D-pad press.
    val relativeItems = remember(channelList, episodeQueue, hasEpisodeQueue) {
        if (hasEpisodeQueue) episodeQueue.map { it.item } else channelList
    }

    fun seekBy(deltaMs: Long) {
        // Read the latest tick directly instead of capturing a second-old
        // recomposition value.
        val currentPos = playerManager.currentPosition.value
        val duration = playerManager.duration.value
        if (deltaMs < 0L) {
            playerManager.seekTo(maxOf(0L, currentPos + deltaMs))
        } else {
            val max = if (duration > 0L) duration else currentPos + deltaMs
            playerManager.seekTo(minOf(max, currentPos + deltaMs))
        }
    }

    /** Moves the highlighted menu button inside the control bar. */
    fun moveSelection(dx: Int, dy: Int) {
        controlsInteraction++
        if (dy != 0) {
            selectedRow = (selectedRow + dy + rowSizes.size) % rowSizes.size
            if (selectedCol >= rowSizes[selectedRow]) {
                selectedCol = rowSizes[selectedRow] - 1
            }
        }
        if (dx != 0) {
            val size = rowSizes[selectedRow]
            selectedCol = (selectedCol + dx + size) % size
        }
    }

    /** OK/Enter on the highlighted button of the control bar. */
    fun activateSelection() {
        when {
            selectedRow == 0 && selectedCol == 0 -> onClose()
            selectedRow == 0 && selectedCol == 1 -> showShareDialog = true
            selectedRow == 1 && hasCenterRow -> when (selectedCol) {
                0 -> seekBy(-10_000L)
                1 -> playerManager.togglePlayPause()
                2 -> seekBy(10_000L)
            }
            selectedRow == bottomRow -> when (selectedCol) {
                0 -> showChannelDrawer = true
                1 -> openExternalPlayer()
                2 -> showServersDialog = true
                3 -> showTracksDialog = true
                4 -> showFitDialog = true
                5 -> onClose()
            }
        }
    }

    /** Next/previous episode, channel or movie in the current list. */
    fun switchRelative(delta: Int): Boolean {
        val items = relativeItems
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
                if (!activeItem.isLiveContent) seekBy(10_000L)
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (!activeItem.isLiveContent) seekBy(-10_000L)
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (!switchRelative(1) && !activeItem.isLiveContent) {
                    seekBy(10_000L)
                }
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (!switchRelative(-1) && !activeItem.isLiveContent) {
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

    // Auto record watch history periodically. The 1 s position tick only keeps
    // an in-memory snapshot (so the exact position is saved on exit); the
    // history itself is persisted every 15 s. Writing it every 3 s re-ran the
    // Android TV launcher sync (provider queries + row updates) and a JSON
    // serialisation of the whole history several times per minute while
    // playing, which kept CPU and IO busy on low-end boxes for no benefit.
    val playbackSnapshot = remember { mutableStateOf<Pair<PlaylistItem, Long>?>(null) }
    LaunchedEffect(activeItem) {
        playbackSnapshot.value = null
        if (activeItem.isLiveContent) return@LaunchedEffect
        var ticksSinceSave = 0
        while (true) {
            delay(1000)
            val position = playerManager.currentPosition.value
            if (position > 0L) playbackSnapshot.value = activeItem to position
            ticksSinceSave++
            if (ticksSinceSave >= PLAYBACK_HISTORY_INTERVAL_SECONDS) {
                val duration = playerManager.duration.value
                if (duration > 0L && position > 0L) {
                    ticksSinceSave = 0
                    repository.recordWatchHistory(activeItem, position, duration)
                }
            }
        }
    }
    // Final save when the player closes or switches to another episode, so the
    // 15 s persistence interval never loses the exact resume position.
    DisposableEffect(activeItem.id) {
        onDispose {
            val snapshot = playbackSnapshot.value ?: return@onDispose
            val duration = playerManager.duration.value
            if (snapshot.first.id == activeItem.id &&
                !snapshot.first.isLiveContent &&
                duration > 0L &&
                snapshot.second > 0L
            ) {
                repository.recordWatchHistory(snapshot.first, snapshot.second, duration)
            }
        }
    }

    // Auto hide controls after a few idle seconds. Every D-pad press inside
    // the bar bumps controlsInteraction, so navigation never races the timer.
    // The tracks dialog pauses the timer so closing it does not leave the bar
    // hidden and the remote without a target.
    LaunchedEffect(
        showControls, showChannelDrawer, showTracksDialog, showServersDialog,
        controlsInteraction
    ) {
        if (showControls && !showChannelDrawer && !showTracksDialog && !showServersDialog) {
            delay(6000)
            showControls = false
        }
    }

    // The bar is driven by the container itself (index-based selection), so
    // the root keeps the D-pad focus. The drawer and dialogs keep real Compose
    // focus; when the tracks dialog closes the root takes it back.
    LaunchedEffect(showControls, showChannelDrawer, showTracksDialog, showServersDialog) {
        when {
            showTracksDialog || showServersDialog -> Unit
            showChannelDrawer -> {
                delay(100)
                runCatching { drawerFocusRequester.requestFocus() }
            }
            showControls -> {
                // Start on the safest action: Play/Pausa on VOD, channel list on
                // live, so a stray OK does not leave the player.
                selectedRow = if (hasCenterRow) 1 else bottomRow
                selectedCol = if (hasCenterRow) 1 else 0
                delay(80)
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
    }

    LaunchedEffect(hasCenterRow) {
        if (selectedRow >= rowSizes.size) {
            selectedRow = rowSizes.size - 1
            selectedCol = 0
        }
    }

    // With the bar hidden there is no button holding the D-pad focus, so the
    // player itself must take it: otherwise media/seek keys never reach
    // onKeyEvent and the remote seems dead. Re-assert it because some boxes
    // drop focus after the bar's exit animation.
    LaunchedEffect(showControls, showChannelDrawer) {
        if (!showControls && !showChannelDrawer) {
            // One delayed reaffirmation is enough after the exit animation;
            // a permanent 300 ms loop kept waking the main thread forever.
            delay(150)
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    // Back always reveals the icon menu. Only a quick second press leaves the
    // player, so an accidental Back cannot interrupt playback.
    BackHandler {
        if (showTracksDialog) {
            showTracksDialog = false
            return@BackHandler
        }
        if (showServersDialog) {
            showServersDialog = false
            return@BackHandler
        }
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
            .focusProperties { canFocus = !showChannelDrawer }
            .focusable()
            .pointerInput(showControls) {
                detectTapGestures { showControls = !showControls }
            }
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                // The drawer uses real Compose focus navigation.
                if (showChannelDrawer) return@onPreviewKeyEvent false
                val firstPress = native.repeatCount == 0
                if (showControls) {
                    controlsInteraction++
                    when (native.keyCode) {
                        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                            if (firstPress) showControls = false
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            moveSelection(-1, 0)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            moveSelection(1, 0)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            moveSelection(0, -1)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            moveSelection(0, 1)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (firstPress) activateSelection()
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
                            if (!activeItem.isLiveContent) seekBy(10_000L)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (!activeItem.isLiveContent) seekBy(-10_000L)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            if (!switchRelative(1) && !activeItem.isLiveContent) {
                                seekBy(10_000L)
                            }
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            if (!switchRelative(-1) && !activeItem.isLiveContent) {
                                seekBy(-10_000L)
                            }
                            true
                        }
                        else -> false
                    }
                } else {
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
                            if (!activeItem.isLiveContent) seekBy(10_000L)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (!activeItem.isLiveContent) seekBy(-10_000L)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            if (!switchRelative(1) && !activeItem.isLiveContent) {
                                seekBy(10_000L)
                            }
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            if (!switchRelative(-1) && !activeItem.isLiveContent) {
                                seekBy(-10_000L)
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (!activeItem.isLiveContent) {
                                seekBy(-10_000L)
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!activeItem.isLiveContent) {
                                seekBy(10_000L)
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (firstPress) playerManager.togglePlayPause()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            // Only live TV zaps with up/down. On movies and
                            // series the arrows open the control bar so the
                            // remote can navigate its buttons.
                            if (activeItem.isLiveContent) switchRelative(-1)
                            showControls = true
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (activeItem.isLiveContent) switchRelative(1)
                            showControls = true
                            true
                        }
                        else -> false
                    }
                }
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
                    PlayerMenuButton(
                        icon = Icons.Default.ArrowBack,
                        description = "Volver",
                        selected = selectedRow == 0 && selectedCol == 0,
                        primaryColor = primaryColor,
                        onClick = onClose
                    )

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
                    PlayerMenuButton(
                        icon = Icons.Default.Share,
                        description = "Compartir video",
                        selected = selectedRow == 0 && selectedCol == 1,
                        primaryColor = primaryColor,
                        onClick = { showShareDialog = true }
                    )
                }

                // Center Play/Pause & Rewind/Forward for VOD
                if (hasCenterRow) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerMenuButton(
                            icon = Icons.Default.FastRewind,
                            description = "Retroceder 10s",
                            selected = selectedRow == 1 && selectedCol == 0,
                            primaryColor = primaryColor,
                            onClick = { seekBy(-10_000L) },
                            diameter = 50.dp
                        )

                        PlayerMenuButton(
                            icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            description = "Play/Pausa",
                            selected = selectedRow == 1 && selectedCol == 1,
                            primaryColor = primaryColor,
                            onClick = { playerManager.togglePlayPause() },
                            diameter = 64.dp,
                            iconSize = 34.dp,
                            filled = true
                        )

                        PlayerMenuButton(
                            icon = Icons.Default.FastForward,
                            description = "Adelantar 10s",
                            selected = selectedRow == 1 && selectedCol == 2,
                            primaryColor = primaryColor,
                            onClick = { seekBy(10_000L) },
                            diameter = 50.dp
                        )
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
                    if (activeItem.isLiveContent) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color(0xFFE50914), RoundedCornerShape(2.dp))
                        )
                    } else {
                        PlaybackProgressBar(
                            playerManager = playerManager,
                            primaryColor = primaryColor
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
                            if (activeItem.isLiveContent) {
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

                        // Right: action buttons (D-pad driven by the container)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (isSeriesContent) "Lista de capítulos" else "Lista de canales",
                                color = Color(0xFFC0CAD5),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .focusProperties { canFocus = false }
                                    .clickable { showChannelDrawer = !showChannelDrawer }
                                    .padding(end = 4.dp)
                            )

                            // Quick Channel List button with lime pill accent
                            PlayerMenuButton(
                                icon = Icons.Default.FormatListBulleted,
                                description = if (isSeriesContent) {
                                    "Lista de capítulos"
                                } else {
                                    "Lista de canales"
                                },
                                selected = selectedRow == bottomRow && selectedCol == 0,
                                primaryColor = primaryColor,
                                onClick = { showChannelDrawer = true },
                                diameter = 36.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp),
                                filled = showChannelDrawer
                            )

                            // Secondary player, right next to the channel list.
                            Text(
                                text = "Otra app",
                                color = Color(0xFFC0CAD5),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .focusProperties { canFocus = false }
                                    .clickable { openExternalPlayer() }
                                    .padding(end = 4.dp)
                            )

                            PlayerMenuButton(
                                icon = Icons.Default.OpenInNew,
                                description = "Abrir en otra app",
                                selected = selectedRow == bottomRow && selectedCol == 1,
                                primaryColor = primaryColor,
                                onClick = { openExternalPlayer() },
                                diameter = 36.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp)
                            )

                            // Servers offered by the selected source (primary
                            // plus mirror backups). Opens the server selector.
                            Text(
                                text = "Servidores",
                                color = Color(0xFFC0CAD5),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .focusProperties { canFocus = false }
                                    .clickable { showServersDialog = true }
                                    .padding(end = 4.dp)
                            )

                            PlayerMenuButton(
                                icon = Icons.Default.Dns,
                                description = "Elegir otro servidor",
                                selected = selectedRow == bottomRow && selectedCol == 2,
                                primaryColor = primaryColor,
                                onClick = { showServersDialog = true },
                                diameter = 36.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp),
                                filled = showServersDialog
                            )

                            // Audio track and video quality of the current
                            // stream (only really applies when the source
                            // offers alternatives; the dialog says so when not).
                            PlayerMenuButton(
                                icon = Icons.Default.Tune,
                                description = "Pistas de audio y calidad de vídeo",
                                selected = selectedRow == bottomRow && selectedCol == 3,
                                primaryColor = primaryColor,
                                onClick = { showTracksDialog = true },
                                diameter = 36.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp),
                                filled = showTracksDialog
                            )

                            // Sin barras negras: abre las opciones de detección
                            // y estirado/relleno del video.
                            PlayerMenuButton(
                                icon = Icons.Default.AspectRatio,
                                description = "Sin barras negras: ${videoFitMode.label}",
                                selected = selectedRow == bottomRow && selectedCol == 4,
                                primaryColor = primaryColor,
                                onClick = { showFitDialog = true },
                                diameter = 36.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp),
                                filled = videoFitMode.isActive
                            )

                            // Quality badge: shows the rendition being played
                            // ("1080p", "4K"...) and falls back to "HD".
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF1E2833))
                                    .padding(horizontal = 7.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = qualityBadge,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // PIP / Fullscreen Icon
                            PlayerMenuButton(
                                icon = Icons.Default.PictureInPicture,
                                description = "Cerrar pantalla completa",
                                selected = selectedRow == bottomRow && selectedCol == 5,
                                primaryColor = primaryColor,
                                onClick = onClose,
                                diameter = 36.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(6.dp)
                            )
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

        if (showTracksDialog) {
            TrackSelectionDialog(
                state = trackState,
                primaryColor = primaryColor,
                onSelectAudio = { playerManager.selectAudioTrack(it) },
                onSelectVideo = { playerManager.selectVideoTrack(it) },
                onDismiss = { showTracksDialog = false }
            )
        }

        if (showServersDialog) {
            ServerSelectionDialog(
                options = serverOptions,
                primaryColor = primaryColor,
                onSelect = { index ->
                    showServersDialog = false
                    playerManager.selectServer(index)
                },
                onDismiss = { showServersDialog = false }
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
                            text = if (isSeriesContent) {
                                "Capítulos (${episodeQueue.size})"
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
                            items(channelList, key = { it.id }) { ch ->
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

/**
 * Isolated progress bar: the once-per-second position tick only recomposes
 * this leaf instead of the controls overlay, the drawer and the video view.
 */
@Composable
private fun PlaybackProgressBar(
    playerManager: SmartPlayerManager,
    primaryColor: Color
) {
    val currentPos by playerManager.currentPosition.collectAsState()
    val duration by playerManager.duration.collectAsState()
    Slider(
        value = if (duration > 0L) currentPos.toFloat() / duration.toFloat() else 0f,
        onValueChange = { percent ->
            playerManager.seekTo((percent * duration).toLong())
        },
        colors = SliderDefaults.colors(
            thumbColor = primaryColor,
            activeTrackColor = primaryColor,
            inactiveTrackColor = Color(0x66FFFFFF)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp)
    )
}

/**
 * Menu button of the fullscreen control bar. The container owns the D-pad
 * focus and the selection index, so these boxes are clickable for touch but
 * never take focus themselves; [selected] draws the remote highlight.
 */
@Composable
private fun PlayerMenuButton(
    icon: ImageVector,
    description: String,
    selected: Boolean,
    primaryColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    shape: Shape = CircleShape,
    filled: Boolean = false
) {
    Box(
        modifier = modifier
            .size(diameter)
            .clip(shape)
            .background(
                when {
                    selected -> primaryColor.copy(alpha = 0.26f)
                    filled -> primaryColor
                    else -> Color(0x66000000)
                }
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) primaryColor else Color(0x33FFFFFF),
                shape = shape
            )
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = when {
                selected -> primaryColor
                filled -> Color.Black
                else -> Color.White
            },
            modifier = Modifier.size(iconSize)
        )
    }
}
