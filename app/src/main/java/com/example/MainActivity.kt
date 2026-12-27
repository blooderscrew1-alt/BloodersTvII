package com.example

import android.content.Intent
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.data.iptv.IptvEpisode
import com.example.data.iptv.IptvSeriesGrouping
import com.example.data.model.PlaylistItem
import com.example.data.model.ItemType
import com.example.data.model.WatchHistoryItem
import com.example.data.player.SmartPlayerManager
import com.example.data.repository.IptvRepository
import com.example.data.tv.TvLauncherContent
import com.example.data.tv.TvLauncherSync
import com.example.data.tv.TvLauncherSyncOptions
import com.example.data.tv.TvWebEntry
import com.example.data.tv.TvWebHistory
import com.example.data.tv.TvWebLauncher
import com.example.ui.components.AppTab
import com.example.ui.components.FourKWarningDialog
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var repository: IptvRepository
    private lateinit var playerManager: SmartPlayerManager
    private val deepLinkId = MutableStateFlow<String?>(null)
    // Each launcher card tap bumps this counter. Without it, tapping a second
    // card while the app was already open was ignored as "already consumed".
    private val deepLinkNonce = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        repository = IptvRepository(applicationContext)
        playerManager = SmartPlayerManager(applicationContext)
        // Magis: deja semillas y sesión listas en segundo plano para que la
        // primera búsqueda no espere a la red.
        com.example.data.novatv.Novatv.warmUp()
        deepLinkId.value = TvLauncherContent.itemIdFromDeepLink(intent?.data?.toString())
        deepLinkNonce.value += 1

        setContent {
            val themeAccent by repository.themeAccent.collectAsState()
            val primaryColor = Color(themeAccent.primaryHex)
            val pendingDeepLink by deepLinkId.collectAsState()
            val pendingDeepLinkNonce by deepLinkNonce.collectAsState()

            // La sincronización con el launcher y el precalentado de series se
            // aíslan en su propio composable: el historial se escribe cada 3 s
            // durante la reproducción y antes eso recomponía la raíz entera
            // (incluido el reproductor a pantalla completa).
            LauncherSyncEffect(repository)

            MyApplicationTheme {
                MainApp(
                    repository = repository,
                    playerManager = playerManager,
                    primaryColor = primaryColor,
                    deepLinkId = pendingDeepLink,
                    deepLinkNonce = pendingDeepLinkNonce,
                    onDeepLinkHandled = { deepLinkId.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkId.value = TvLauncherContent.itemIdFromDeepLink(intent.data?.toString())
        deepLinkNonce.value += 1
    }

    override fun onStop() {
        super.onStop()
        if (::playerManager.isInitialized) {
            // Release the hardware decoder and its native buffers whenever the
            // app leaves the foreground (including when the native HLS or web
            // player opens). Position and stream are kept, so pressing Play on
            // return rebuilds playback. Keeping a paused 4K decoder alive while
            // another player starts exhausted the VPU on RK3576 TV boxes.
            playerManager.suspendForBackground()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::playerManager.isInitialized) {
            playerManager.release()
        }
    }
}

/**
 * Efectos secundarios que dependen del historial, favoritos y catálogo.
 *
 * Vive fuera de la raíz para que las actualizaciones frecuentes del historial
 * (una cada 3 s mientras se reproduce un VOD) solo recompongan este nodo sin
 * interfaz y no la pantalla que está debajo.
 */
@Composable
private fun LauncherSyncEffect(repository: IptvRepository) {
    val appContext = LocalContext.current.applicationContext
    val contentLoaded by repository.isContentLoaded.collectAsState()
    val launcherHistory by repository.history.collectAsState()
    val launcherItems by repository.visibleItems.collectAsState()
    val launcherFavorites by repository.favorites.collectAsState()
    val vimeusHistory by repository.vimeusHistory.collectAsState()
    val unlimplayHistory by repository.unlimplayHistory.collectAsState()
    val webHistory = remember(vimeusHistory, unlimplayHistory) {
        TvWebHistory.entries(vimeusHistory, unlimplayHistory)
    }
    val launcherSyncEnabled by repository.tvLauncherSyncEnabled.collectAsState()
    val launcherLiveRowEnabled by repository.tvLauncherLiveRowEnabled.collectAsState()
    val launcherFavoritesRowEnabled by repository.tvLauncherFavoritesRowEnabled.collectAsState()

    // Observe the list without collecting it into Compose state: a
    // favourite toggle used to recompose the whole app root just to
    // warm a cache.
    LaunchedEffect(contentLoaded) {
        if (!contentLoaded) return@LaunchedEffect
        snapshotFlow { repository.visibleItems.value }
            .distinctUntilChanged()
            .collect { items ->
                if (items.isNotEmpty()) {
                    withContext(Dispatchers.Default) {
                        IptvSeriesGrouping.groupCached(items)
                    }
                }
            }
    }

    // Keep the Android TV launcher rows fresh. The delay debounces the
    // bursts of history writes produced while seeking in the player, and the
    // signature check skips the whole TvProvider reconciliation (row queries,
    // updates of every card and the recommendations/live rows) when nothing
    // the launcher actually shows has changed. The watch history is persisted
    // every 15 s while watching; before, each of those writes re-ran the full
    // sync even though only a few seconds of progress differed.
    val lastSyncedSignature = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(
        contentLoaded,
        launcherSyncEnabled,
        launcherLiveRowEnabled,
        launcherFavoritesRowEnabled,
        launcherHistory,
        launcherItems,
        launcherFavorites,
        webHistory
    ) {
        if (!contentLoaded) return@LaunchedEffect
        val options = TvLauncherSyncOptions(
            enabled = launcherSyncEnabled,
            liveRowEnabled = launcherLiveRowEnabled,
            favoritesRowEnabled = launcherFavoritesRowEnabled
        )
        val signature = launcherSyncSignature(
            history = launcherHistory,
            items = launcherItems,
            favorites = launcherFavorites,
            webHistory = webHistory,
            options = options
        )
        if (lastSyncedSignature[0] == signature) return@LaunchedEffect
        delay(700)
        // Re-check after the debounce: a newer recomposition may have already
        // superseded this effect (which would then be cancelled anyway).
        withContext(Dispatchers.IO) {
            TvLauncherSync.sync(
                context = appContext,
                history = launcherHistory,
                items = launcherItems,
                favorites = launcherFavorites,
                options = options,
                webHistory = webHistory
            )
        }
        lastSyncedSignature[0] = signature
    }
}

/** Progress granularity for the launcher "Seguir viendo" bar. */
private const val LAUNCHER_POSITION_BUCKET_MS = 60_000L

/**
 * Fingerprint of everything the Android TV launcher rows are built from.
 * Playback positions are grouped in one-minute buckets and wall-clock
 * timestamps are ignored, so ordinary playback progress does not re-trigger
 * the sync on every history write.
 */
internal fun launcherSyncSignature(
    history: List<WatchHistoryItem>,
    items: List<PlaylistItem>,
    favorites: Set<String>,
    webHistory: List<TvWebEntry>,
    options: TvLauncherSyncOptions
): String {
    val sb = StringBuilder(256)
    sb.append(options.enabled).append('|')
        .append(options.liveRowEnabled).append('|')
        .append(options.favoritesRowEnabled).append('|')
        // The catalogue list keeps its identity while only the history
        // changes, so hashing it on every playback tick is unnecessary.
        .append(items.size).append(':').append(System.identityHashCode(items)).append('|')
        .append(favorites.size).append(':').append(favorites.hashCode()).append('|')
    for (h in history) {
        sb.append(h.itemId).append('@')
            .append(h.positionMs / LAUNCHER_POSITION_BUCKET_MS).append('/')
            .append(h.durationMs / LAUNCHER_POSITION_BUCKET_MS)
            .append(':').append(h.type.name)
            .append(':').append(h.title.hashCode())
            .append(':').append(h.isEmbed)
            .append(':').append(h.posterUrl?.hashCode() ?: 0)
            .append(';')
    }
    sb.append('|')
    for (w in webHistory) {
        sb.append(w.playId).append(':').append(w.title.hashCode())
            .append(':').append(w.isSeries)
            .append(':').append(w.providerLabel.hashCode())
            .append(':').append(w.posterUrl?.hashCode() ?: 0)
            .append(';')
    }
    return sb.toString()
}

@Composable
fun MainApp(
    repository: IptvRepository,
    playerManager: SmartPlayerManager,
    primaryColor: Color,
    deepLinkId: String? = null,
    deepLinkNonce: Int = 0,
    onDeepLinkHandled: () -> Unit = {}
) {
    var currentTab by remember { mutableStateOf(AppTab.PELICULAS) }
    var isSearchOpen by remember { mutableStateOf(false) }
    var fullscreenItem by remember { mutableStateOf<PlaylistItem?>(null) }
    var fullscreenQueue by remember { mutableStateOf<List<IptvEpisode>>(emptyList()) }
    var consumedDeepLinkNonce by remember { mutableIntStateOf(-1) }
    val context = LocalContext.current

    // VOD playback resumes where the watch history left it. Live channels start
    // at the live edge.
    fun startPlayback(item: PlaylistItem, episodeQueue: List<IptvEpisode> = emptyList()) {
        // Continue Watching rebuilds a small stub from history. Resolve the
        // real entry so embeds, categories and source ids survive a restart.
        val resolved = repository.items.value.firstOrNull { it.id == item.id } ?: item
        val allItems = repository.visibleItems.value
        val resolvedQueue = if (episodeQueue.isNotEmpty()) {
            episodeQueue
        } else {
            IptvSeriesGrouping.episodesFor(allItems, resolved)
        }
        val isSeriesPlayback = resolvedQueue.isNotEmpty() || resolved.type == ItemType.SERIES

        // HTML iframe entries cannot be decoded by ExoPlayer; open the WebView
        // player instead.
        val embedUrl = resolved.embedPlaybackUrl
        if (embedUrl != null) {
            playerManager.stop()
            // Only embeds can be chained inside the WebView engine; a native
            // neighbour would need ExoPlayer, which is not running here.
            val embedEpisodes = if (resolvedQueue.isNotEmpty()) {
                resolvedQueue.filter { it.item.embedPlaybackUrl != null }
            } else {
                emptyList()
            }
            val embedItems = if (embedEpisodes.isNotEmpty()) {
                embedEpisodes.map { it.item }
            } else {
                // Channels, movies or sources: walk the same category so the
                // remote's next/previous still changes content.
                val pool = allItems.filter { it.type == resolved.type }
                pool.filter { it.category == resolved.category }.ifEmpty { pool }
            }.filter { it.embedPlaybackUrl != null }
            val queueUrls = embedItems.map { it.embedPlaybackUrl.orEmpty() }
            val queueTitles = if (embedEpisodes.isNotEmpty()) {
                embedEpisodes.map { "T${it.season}E${it.episode} ${it.title}" }
            } else {
                embedItems.map { it.name }
            }
            val index = embedItems.indexOfFirst { it.id == resolved.id }
            PlayerWebActivity.openEmbed(
                context = context,
                url = embedUrl,
                title = resolved.name,
                queueUrls = queueUrls,
                queueTitles = queueTitles,
                queueIndex = index,
                isSeries = isSeriesPlayback
            )
            return
        }
        val resumePosition = if (!resolved.isLiveContent) {
            repository.history.value.firstOrNull { it.itemId == resolved.id }?.positionMs ?: 0L
        } else {
            0L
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
        fullscreenQueue = resolvedQueue
        fullscreenItem = resolved
    }

    // A launcher card launches this activity with an explicit component and a
    // `blooderstv://play?id=` URI. Content is loaded asynchronously, so wait
    // for the repository AND the item list before resolving the id: the old
    // effect consumed the id while items were still empty, so the app opened
    // but the title never started.
    fun openWebDeepLink(rawId: String): Boolean {
        val intent = TvWebLauncher.buildIntent(
            context = context,
            rawId = rawId,
            vimeusHistory = repository.vimeusHistory.value,
            unlimplayHistory = repository.unlimplayHistory.value
        ) ?: return false
        context.startActivity(intent)
        return true
    }

    LaunchedEffect(
        deepLinkId,
        deepLinkNonce,
        repository.isContentLoaded.value,
        repository.items.value.size,
        repository.vimeusHistory.value.size,
        repository.unlimplayHistory.value.size
    ) {
        val id = deepLinkId ?: return@LaunchedEffect
        if (consumedDeepLinkNonce == deepLinkNonce) return@LaunchedEffect
        if (!repository.isContentLoaded.value) return@LaunchedEffect

        if (id.startsWith(TvWebHistory.ID_PREFIX)) {
            if (openWebDeepLink(id)) {
                consumedDeepLinkNonce = deepLinkNonce
                onDeepLinkHandled()
            } else {
                // The provider history no longer contains this title.
                consumedDeepLinkNonce = deepLinkNonce
                onDeepLinkHandled()
            }
            return@LaunchedEffect
        }

        val item = repository.items.value.firstOrNull { it.id == id }
        if (item != null) {
            consumedDeepLinkNonce = deepLinkNonce
            startPlayback(item)
            onDeepLinkHandled()
        } else if (repository.items.value.isNotEmpty()) {
            // Catalogue loaded and the id no longer exists (old launcher card).
            consumedDeepLinkNonce = deepLinkNonce
            onDeepLinkHandled()
        }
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
                            onEnterFullscreen = { item -> startPlayback(item) },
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

    // 4K safety gate: shown above the catalog, the mini player and the
    // fullscreen player alike, because every in-app source goes through
    // SmartPlayerManager.
    FourKPromptHost(
        playerManager = playerManager,
        primaryColor = primaryColor,
        onLeaveFullscreen = {
            fullscreenItem = null
            fullscreenQueue = emptyList()
        }
    )
}

@Composable
private fun FourKPromptHost(
    playerManager: SmartPlayerManager,
    primaryColor: Color,
    onLeaveFullscreen: () -> Unit
) {
    val prompt by playerManager.fourKPrompt.collectAsState()
    val current = prompt ?: return
    FourKWarningDialog(
        title = current.title,
        primaryColor = primaryColor,
        onOpenExternal = {
            playerManager.openFourKExternal()
            onLeaveFullscreen()
        },
        onTryInApp = {
            playerManager.continueFourKPlayback()
        },
        onCancel = {
            playerManager.cancelFourKPlayback()
            onLeaveFullscreen()
        }
    )
}
