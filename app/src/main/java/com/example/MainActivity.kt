package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.data.iptv.IptvEpisode
import com.example.data.iptv.IptvSeriesGrouping
import com.example.data.model.PlaylistItem
import com.example.data.model.ItemType
import com.example.data.player.SmartPlayerManager
import com.example.data.repository.IptvRepository
import com.example.ui.components.AppTab
import com.example.ui.components.TopHeaderBar
import com.example.ui.screens.AdultScreen
import com.example.ui.screens.FullscreenPlayerScreen
import com.example.ui.screens.MoviesScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SeriesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TelevisionScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.webplayer.PlayerWebActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var repository: IptvRepository
    private lateinit var playerManager: SmartPlayerManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        repository = IptvRepository(applicationContext)
        playerManager = SmartPlayerManager(applicationContext)

        setContent {
            val themeAccent by repository.themeAccent.collectAsState()
            val primaryColor = Color(themeAccent.primaryHex)
            val allItems by repository.items.collectAsState()
            val contentLoaded by repository.isContentLoaded.collectAsState()

            LaunchedEffect(contentLoaded, allItems) {
                if (contentLoaded && allItems.isNotEmpty()) {
                    // Warm the Series grouping once, after the first frame, so
                    // opening the Series tab does not pay the grouping cost.
                    withContext(Dispatchers.Default) {
                        IptvSeriesGrouping.groupCached(allItems)
                    }
                }
            }

            MyApplicationTheme {
                MainApp(
                    repository = repository,
                    playerManager = playerManager,
                    primaryColor = primaryColor
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (::playerManager.isInitialized) {
            playerManager.stop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::playerManager.isInitialized) {
            playerManager.releasePlayer()
        }
    }
}

@Composable
fun MainApp(
    repository: IptvRepository,
    playerManager: SmartPlayerManager,
    primaryColor: Color
) {
    var currentTab by remember { mutableStateOf(AppTab.PELICULAS) }
    var isSearchOpen by remember { mutableStateOf(false) }
    var fullscreenItem by remember { mutableStateOf<PlaylistItem?>(null) }
    var fullscreenQueue by remember { mutableStateOf<List<IptvEpisode>>(emptyList()) }
    val context = LocalContext.current

    // VOD playback resumes where the watch history left it. Live channels start
    // at the live edge.
    fun startPlayback(item: PlaylistItem, episodeQueue: List<IptvEpisode> = emptyList()) {
        // HTML iframe entries cannot be decoded by ExoPlayer; open the WebView
        // player instead.
        val embedUrl = item.embedPlaybackUrl
        if (embedUrl != null) {
            playerManager.stop()
            // Only embeds can be chained inside the WebView engine; a native
            // neighbour would need ExoPlayer, which is not running here.
            val embedQueue = episodeQueue.filter { it.item.embedPlaybackUrl != null }
            val index = embedQueue.indexOfFirst { it.item.id == item.id }
            PlayerWebActivity.openEmbed(
                context = context,
                url = embedUrl,
                title = item.name,
                queueUrls = embedQueue.map { it.item.embedPlaybackUrl ?: "" },
                queueTitles = embedQueue.map { it.title },
                queueIndex = index
            )
            return
        }
        val resumePosition = if (item.type != ItemType.LIVE) {
            repository.history.value.firstOrNull { it.itemId == item.id }?.positionMs ?: 0L
        } else {
            0L
        }
        playerManager.playStream(item.streamUrl, resumePosition)
        fullscreenQueue = episodeQueue
        fullscreenItem = item
    }

    if (fullscreenItem != null) {
        // Fullscreen video player takes over entire screen
        FullscreenPlayerScreen(
            currentItem = fullscreenItem!!,
            repository = repository,
            playerManager = playerManager,
            episodeQueue = fullscreenQueue,
            onClose = {
                fullscreenItem = null
                fullscreenQueue = emptyList()
            },
            primaryColor = primaryColor
        )
    } else {
        // If search is open, pressing back closes search
        if (isSearchOpen) {
            BackHandler {
                isSearchOpen = false
            }
        }

        Scaffold(
            topBar = {
                TopHeaderBar(
                    currentTab = currentTab,
                    onTabSelected = {
                        isSearchOpen = false
                        currentTab = it
                    },
                    onSearchClick = {
                        isSearchOpen = !isSearchOpen
                    },
                    primaryColor = primaryColor
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF090E13))
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(Color(0xFF090E13))
            ) {
                if (isSearchOpen) {
                    SearchScreen(
                        repository = repository,
                        onPlayItem = { item -> startPlayback(item) },
                        onPlaySeriesEpisode = { item, queue -> startPlayback(item, queue) },
                        primaryColor = primaryColor
                    )
                } else {
                    // Direct switch: Crossfade kept both tab trees composed during
                    // the animation, which reloaded images and dropped frames on
                    // low-end devices.
                    val tab = currentTab
                    when (tab) {
                        AppTab.TELEVISION -> TelevisionScreen(
                            repository = repository,
                            playerManager = playerManager,
                            onEnterFullscreen = { item ->
                                val embedUrl = item.embedPlaybackUrl
                                if (embedUrl != null) {
                                    playerManager.stop()
                                    PlayerWebActivity.openEmbed(context, embedUrl, item.name)
                                } else {
                                    fullscreenQueue = emptyList()
                                    fullscreenItem = item
                                }
                            },
                            onNavigateToPlaylists = {
                                currentTab = AppTab.PLAYLISTS
                            },
                            primaryColor = primaryColor
                        )
                        AppTab.PELICULAS -> MoviesScreen(
                            repository = repository,
                            onPlayItem = { item -> startPlayback(item) },
                            onNavigateToPlaylists = {
                                currentTab = AppTab.PLAYLISTS
                            },
                            primaryColor = primaryColor
                        )
                        AppTab.SERIES -> SeriesScreen(
                            repository = repository,
                            onPlayItem = { item -> startPlayback(item) },
                            onPlaySeriesEpisode = { item, queue -> startPlayback(item, queue) },
                            onNavigateToPlaylists = {
                                currentTab = AppTab.PLAYLISTS
                            },
                            primaryColor = primaryColor
                        )
                        AppTab.ADULT -> AdultScreen(
                            repository = repository,
                            onPlayItem = { item -> startPlayback(item) },
                            primaryColor = primaryColor
                        )
                        AppTab.PLAYLISTS -> PlaylistsScreen(
                            repository = repository,
                            primaryColor = primaryColor
                        )
                        AppTab.AJUSTES -> SettingsScreen(
                            repository = repository,
                            playerManager = playerManager,
                            primaryColor = primaryColor
                        )
                    }
                }
            }
        }
    }
}
