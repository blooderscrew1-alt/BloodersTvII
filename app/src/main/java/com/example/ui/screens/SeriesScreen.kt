package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.iptv.IptvSeries
import com.example.data.iptv.IptvSeriesGrouping
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.nsrplay.NsrMedia
import com.example.data.nsrplay.NsrMediaType
import com.example.data.nsrplay.NsrPlayCatalogCache
import com.example.data.nsrplay.NsrPlayRepository
import com.example.data.novatv.Novatv
import com.example.data.novatv.NovatvCard
import com.example.data.novatv.NovatvCatalogCache
import com.example.ui.components.NovatvRow
import com.example.data.repository.IptvRepository
import com.example.data.vimeus.VimeusMedia
import com.example.data.vimeus.VimeusRepository
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayRepository
import com.example.data.unlimplay.UnlimplayType
import com.example.ui.components.ContinueWatchingGrid
import com.example.data.tmdbembed.TmdbEmbedSource
import com.example.data.unlimplay.UnlimplayCatalogCache
import com.example.data.vimeus.VimeusCatalogCache
import com.example.data.vimeus.VimeusType
import com.example.ui.components.IptvBadgeColor
import com.example.ui.components.MovieMasterBadgeColor
import com.example.ui.components.NsrPlayRow
import com.example.ui.components.TmdbEmbedRow
import com.example.ui.components.UnlimplayRow
import com.example.ui.components.VimeusRow
import com.example.ui.components.StandardPosterCard
import com.example.ui.components.contentTypeBadgeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SeriesScreen(
    repository: IptvRepository,
    onPlayItem: (PlaylistItem) -> Unit,
    onPlaySeriesEpisode: ((PlaylistItem, List<com.example.data.iptv.IptvEpisode>) -> Unit)? = null,
    onNavigateToPlaylists: (() -> Unit)? = null,
    primaryColor: Color = Color(0xFFCCFF00),
    modifier: Modifier = Modifier
) {
    val allItems by repository.visibleItems.collectAsState()
    val history by repository.history.collectAsState()
    val watchedEpisodeIds by repository.watchedEpisodeIds.collectAsState()
    val isContentLoaded by repository.isContentLoaded.collectAsState()
    val nsrHistory by repository.nsrHistory.collectAsState()
    val vimeusHistory by repository.vimeusHistory.collectAsState()
    val unlimplayHistory by repository.unlimplayHistory.collectAsState()
    val watchedNsr by repository.watchedNsr.collectAsState()

    val context = LocalContext.current
    val nsrRepository = remember { NsrPlayRepository(context.applicationContext) }
    val vimeusRepository = remember { VimeusRepository(context.applicationContext) }
    val unlimplayRepository = remember { UnlimplayRepository(context.applicationContext) }
    val nsrState by NsrPlayCatalogCache.state(NsrMediaType.SERIES).collectAsState()
    val homeProvider by repository.homeProvider.collectAsState()
    val vimeusState by VimeusCatalogCache.state(VimeusType.SERIES).collectAsState()
    val tmdbState by UnlimplayCatalogCache.state(UnlimplayType.SERIES).collectAsState()
    val videoSources by repository.videoSources.collectAsState()
    val novatvStore = remember { Novatv.config(context.applicationContext) }
    val novatvVersion by novatvStore.version.collectAsState()
    val novatvOn = remember(videoSources, novatvVersion) {
        videoSources.any { it.id == "novatv" && it.enabled } && novatvStore.isVodEnabled()
    }
    val novaState by NovatvCatalogCache.state("series").collectAsState()
    var selectedNovatv by remember { mutableStateOf<NovatvCard?>(null) }
    var selectedTuki by remember { mutableStateOf<UnlimplayMedia?>(null) }
    var selectedMovieMaster by remember { mutableStateOf<UnlimplayMedia?>(null) }
    var selectedNsr by remember { mutableStateOf<NsrMedia?>(null) }
    var selectedVimeus by remember { mutableStateOf<VimeusMedia?>(null) }
    var selectedUnlimplay by remember { mutableStateOf<UnlimplayMedia?>(null) }
    var selectedSeries by remember { mutableStateOf<IptvSeries?>(null) }

    LaunchedEffect(homeProvider, novatvOn) {
        when (homeProvider) {
            "nsr" -> NsrPlayCatalogCache.ensureLoaded(context, NsrMediaType.SERIES)
            "vimeus" -> VimeusCatalogCache.ensureLoaded(context, VimeusType.SERIES)
            "unlimplay", "tukiplay", "moviemaster" ->
                UnlimplayCatalogCache.ensureLoaded(context, UnlimplayType.SERIES)
            "novatv" -> if (novatvOn) NovatvCatalogCache.ensureLoaded(context, "series")
        }
    }

    selectedNovatv?.let { card ->
        NovatvDetailScreen(
            card = card,
            primaryColor = primaryColor,
            onPlay = { item -> onPlayItem(item) },
            onBack = { selectedNovatv = null }
        )
        return
    }

    selectedMovieMaster?.let { media ->
        TmdbEmbedDetailScreen(
            source = TmdbEmbedSource.MOVIEMASTER,
            media = media,
            repository = unlimplayRepository,
            primaryColor = primaryColor,
            onBack = { selectedMovieMaster = null }
        )
        return
    }

    selectedTuki?.let { media ->
        TmdbEmbedDetailScreen(
            source = TmdbEmbedSource.TUKIPLAY,
            media = media,
            repository = unlimplayRepository,
            primaryColor = primaryColor,
            onBack = { selectedTuki = null }
        )
        return
    }

    selectedSeries?.let { series ->
        IptvSeriesDetailScreen(
            series = series,
            primaryColor = primaryColor,
            watchedIds = watchedEpisodeIds,
            onPlayItem = onPlayItem,
            onPlayEpisode = onPlaySeriesEpisode,
            onBack = { selectedSeries = null }
        )
        return
    }

    selectedUnlimplay?.let { media ->
        UnlimplayDetailScreen(
            media = media,
            repository = unlimplayRepository,
            primaryColor = primaryColor,
            onPlayed = { repository.markUnlimplayWatched(it) },
            onBack = { selectedUnlimplay = null }
        )
        return
    }

    selectedVimeus?.let { media ->
        VimeusDetailScreen(
            media = media,
            repository = vimeusRepository,
            primaryColor = primaryColor,
            onPlayed = { repository.markVimeusWatched(it) },
            onBack = { selectedVimeus = null }
        )
        return
    }

    selectedNsr?.let { media ->
        NsrPlayDetailScreen(
            media = media,
            repository = nsrRepository,
            primaryColor = primaryColor,
            onPlayed = { repository.markNsrWatched(it) },
            onBack = { selectedNsr = null }
        )
        return
    }

    val series = remember(allItems) {
        allItems.filter { it.type == ItemType.SERIES && !it.isHidden }
    }

    val seriesHistory = remember(history) {
        history.filter { it.type == ItemType.SERIES }
    }

    val nsrSeriesHistory = remember(nsrHistory) {
        nsrHistory.filter { it.type == NsrMediaType.SERIES }
    }

    val vimeusSeriesHistory = remember(vimeusHistory) {
        vimeusHistory.filter { it.type.section == ItemType.SERIES }
    }

    val unlimplaySeriesHistory = remember(unlimplayHistory) {
        unlimplayHistory.filter { it.type != UnlimplayType.MOVIE }
    }

    if (isContentLoaded && series.isEmpty() && seriesHistory.isEmpty() && nsrSeriesHistory.isEmpty() &&
        vimeusSeriesHistory.isEmpty() && unlimplaySeriesHistory.isEmpty() && nsrState.items.isEmpty() &&
        !nsrState.isLoading && nsrState.error == null && nsrState.loadedAt > 0L &&
        !(homeProvider == "novatv" && novatvOn)
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF090E13))
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF131D27)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Tv,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(38.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "No hay series cargadas",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Tus series de listas IPTV, cuentas Xtream y fuentes de video aparecerán aquí automáticamente.",
                    color = Color(0xFF8F9DAA),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(0.85f)
                )

                if (onNavigateToPlaylists != null) {
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = onNavigateToPlaylists,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryColor,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ir a Listas", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
        return
    }

    var seriesGroups by remember { mutableStateOf<List<IptvSeries>>(emptyList()) }
    var isGrouping by remember { mutableStateOf(false) }
    LaunchedEffect(series) {
        if (series.isEmpty()) {
            seriesGroups = emptyList()
            isGrouping = false
            return@LaunchedEffect
        }
        isGrouping = true
        val grouped = withContext(Dispatchers.Default) {
            IptvSeriesGrouping.groupCached(allItems)
        }
        seriesGroups = grouped
        isGrouping = false
    }
    val seriesByCategory = remember(seriesGroups) {
        seriesGroups.groupBy { it.category }
    }
    val categories = remember(seriesByCategory) { seriesByCategory.keys.toList() }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF090E13)),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Dynamic "Continuar viendo" grid replaces the old hero banner.
        if (isContentLoaded && (seriesHistory.isNotEmpty() || nsrSeriesHistory.isNotEmpty() ||
                vimeusSeriesHistory.isNotEmpty() || unlimplaySeriesHistory.isNotEmpty())
        ) {
            item {
                ContinueWatchingGrid(
                    iptvHistory = seriesHistory,
                    nsrHistory = nsrSeriesHistory,
                    vimeusHistory = vimeusSeriesHistory,
                    unlimplayHistory = unlimplaySeriesHistory,
                    primaryColor = primaryColor,
                    onPlayIptv = { entry ->
                        onPlayItem(
                            PlaylistItem(
                                id = entry.itemId,
                                name = entry.title,
                                streamUrl = entry.streamUrl,
                                logoUrl = entry.posterUrl,
                                type = entry.type,
                                isEmbed = entry.isEmbed
                            )
                        )
                    },
                    onPlayNsr = { entry -> selectedNsr = entry.toMedia() },
                    onPlayVimeus = { entry -> selectedVimeus = entry.toMedia() },
                    onPlayUnlimplay = { entry -> selectedUnlimplay = entry.toMedia() }
                )
            }
        }

        when (homeProvider) {
            "nsr" -> item {
                NsrPlayRow(
                    title = "NSRPlay · Series",
                    state = nsrState,
                    primaryColor = primaryColor,
                    watchedKeys = watchedNsr,
                    onItemClick = { selectedNsr = it },
                    onLoadMore = { NsrPlayCatalogCache.loadMore(context, NsrMediaType.SERIES) },
                    onRetry = {
                        NsrPlayCatalogCache.ensureLoaded(
                            context = context,
                            type = NsrMediaType.SERIES,
                            force = true
                        )
                    }
                )
            }
            "vimeus" -> item {
                VimeusRow(
                    title = "Vimeus · Series",
                    state = vimeusState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedVimeus = it },
                    onLoadMore = { VimeusCatalogCache.loadMore(context, VimeusType.SERIES) },
                    onRetry = {
                        VimeusCatalogCache.ensureLoaded(
                            context, VimeusType.SERIES, force = true
                        )
                    }
                )
            }
            "unlimplay" -> item {
                UnlimplayRow(
                    title = "Unlimplay · Series",
                    state = tmdbState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedUnlimplay = it },
                    onLoadMore = {
                        UnlimplayCatalogCache.loadMore(context, UnlimplayType.SERIES)
                    },
                    onRetry = {
                        UnlimplayCatalogCache.ensureLoaded(
                            context, UnlimplayType.SERIES, force = true
                        )
                    }
                )
            }
            "tukiplay" -> item {
                TmdbEmbedRow(
                    title = "TukiPlay · Series",
                    state = tmdbState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedTuki = it },
                    onLoadMore = {
                        UnlimplayCatalogCache.loadMore(context, UnlimplayType.SERIES)
                    },
                    onRetry = {
                        UnlimplayCatalogCache.ensureLoaded(
                            context, UnlimplayType.SERIES, force = true
                        )
                    }
                )
            }
            "moviemaster" -> item {
                TmdbEmbedRow(
                    title = "MovieMaster · Series",
                    state = tmdbState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedMovieMaster = it },
                    onLoadMore = {
                        UnlimplayCatalogCache.loadMore(context, UnlimplayType.SERIES)
                    },
                    onRetry = {
                        UnlimplayCatalogCache.ensureLoaded(
                            context, UnlimplayType.SERIES, force = true
                        )
                    },
                    badgeText = "MOVIEMASTER",
                    badgeColor = MovieMasterBadgeColor,
                    serviceName = "MovieMaster"
                )
            }
            "novatv" -> if (novatvOn) item {
                NovatvRow(
                    title = "Magis · Series",
                    state = novaState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedNovatv = it },
                    onRetry = {
                        NovatvCatalogCache.ensureLoaded(context, "series", force = true)
                    }
                )
            }
        }

        if (isGrouping) {
            item {
                Row(
                    modifier = Modifier.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = primaryColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Agrupando series...",
                        color = Color(0xFF8F9DAA),
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Section: "■ Destacadas en tus Listas"
        if (seriesGroups.isNotEmpty()) {
            item {
                Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    Box(modifier = Modifier.size(7.dp).background(primaryColor))
                    Text(
                        text = " Destacadas en tus Listas",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(end = 16.dp)
                ) {
                    items(seriesGroups.take(10), key = { it.key }) { group ->
                        StandardPosterCard(
                            title = group.title,
                            posterUrl = group.posterUrl,
                            subtitle = "${group.episodes.size} episodios",
                            badge = "IPTV",
                            badgeColor = IptvBadgeColor,
                            typeBadge = "SERIE",
                            typeBadgeColor = contentTypeBadgeColor(ItemType.SERIES),
                            onClick = { selectedSeries = group },
                            primaryColor = primaryColor
                        )
                    }
                }
            }
            }
        }

        // Categories sections
        categories.take(8).forEach { catName ->
            val catSeries = seriesByCategory[catName].orEmpty()
            if (catSeries.isNotEmpty()) {
                item {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 12.dp)
                        ) {
                            Box(modifier = Modifier.size(7.dp).background(primaryColor))
                            Text(
                                text = " $catName (${catSeries.size})",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(end = 16.dp)
                        ) {
                            items(catSeries.take(15), key = { it.key }) { group ->
                                StandardPosterCard(
                                    title = group.title,
                                    posterUrl = group.posterUrl,
                                    subtitle = "${group.episodes.size} episodios",
                                    badge = "IPTV",
                                    badgeColor = IptvBadgeColor,
                                    typeBadge = "SERIE",
                                    typeBadgeColor = contentTypeBadgeColor(ItemType.SERIES),
                                    onClick = { selectedSeries = group },
                                    primaryColor = primaryColor
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
