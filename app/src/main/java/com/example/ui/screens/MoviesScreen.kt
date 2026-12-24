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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.example.data.vimeus.VimeusCatalogCache
import com.example.data.vimeus.VimeusMedia
import com.example.data.vimeus.VimeusRepository
import com.example.data.vimeus.VimeusType
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayRepository
import com.example.data.unlimplay.UnlimplayType
import com.example.ui.components.ContinueWatchingGrid
import com.example.data.tmdbembed.TmdbEmbedSource
import com.example.data.unlimplay.UnlimplayCatalogCache
import com.example.ui.components.IptvBadgeColor
import com.example.ui.components.MovieMasterBadgeColor
import com.example.ui.components.NsrPlayRow
import com.example.ui.components.TmdbEmbedRow
import com.example.ui.components.UnlimplayRow
import com.example.ui.components.VimeusRow
import com.example.ui.components.NumberedPosterCard
import com.example.ui.components.StandardPosterCard
import com.example.ui.components.contentTypeBadge
import com.example.ui.components.contentTypeBadgeColor

@Composable
fun MoviesScreen(
    repository: IptvRepository,
    onPlayItem: (PlaylistItem) -> Unit,
    onNavigateToPlaylists: (() -> Unit)? = null,
    primaryColor: Color = Color(0xFFCCFF00),
    modifier: Modifier = Modifier
) {
    val allItems by repository.visibleItems.collectAsState()
    val history by repository.history.collectAsState()
    val isContentLoaded by repository.isContentLoaded.collectAsState()
    val nsrHistory by repository.nsrHistory.collectAsState()
    val vimeusHistory by repository.vimeusHistory.collectAsState()
    val unlimplayHistory by repository.unlimplayHistory.collectAsState()
    val watchedNsr by repository.watchedNsr.collectAsState()
    val watchedIds = remember(history) { history.map { it.itemId }.toSet() }

    val context = LocalContext.current
    val nsrRepository = remember { NsrPlayRepository(context.applicationContext) }
    val vimeusRepository = remember { VimeusRepository(context.applicationContext) }
    val unlimplayRepository = remember { UnlimplayRepository(context.applicationContext) }
    val nsrState by NsrPlayCatalogCache.state(NsrMediaType.MOVIE).collectAsState()
    val homeProvider by repository.homeProvider.collectAsState()
    val vimeusState by VimeusCatalogCache.state(VimeusType.MOVIE).collectAsState()
    val tmdbState by UnlimplayCatalogCache.state(UnlimplayType.MOVIE).collectAsState()
    val videoSources by repository.videoSources.collectAsState()
    val novatvStore = remember { Novatv.config(context.applicationContext) }
    val novatvVersion by novatvStore.version.collectAsState()
    val novatvOn = remember(videoSources, novatvVersion) {
        videoSources.any { it.id == "novatv" && it.enabled } && novatvStore.isVodEnabled()
    }
    val novaState by NovatvCatalogCache.state("movies").collectAsState()
    var selectedNovatv by remember { mutableStateOf<NovatvCard?>(null) }
    var selectedTuki by remember { mutableStateOf<UnlimplayMedia?>(null) }
    var selectedMovieMaster by remember { mutableStateOf<UnlimplayMedia?>(null) }
    var selectedNsr by remember { mutableStateOf<NsrMedia?>(null) }
    var selectedVimeus by remember { mutableStateOf<VimeusMedia?>(null) }
    var selectedUnlimplay by remember { mutableStateOf<UnlimplayMedia?>(null) }

    LaunchedEffect(homeProvider, novatvOn) {
        when (homeProvider) {
            "nsr" -> NsrPlayCatalogCache.ensureLoaded(context, NsrMediaType.MOVIE)
            "vimeus" -> VimeusCatalogCache.ensureLoaded(context, VimeusType.MOVIE)
            "unlimplay", "tukiplay", "moviemaster" ->
                UnlimplayCatalogCache.ensureLoaded(context, UnlimplayType.MOVIE)
            "novatv" -> if (novatvOn) NovatvCatalogCache.ensureLoaded(context, "movies")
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

    val movies = remember(allItems) {
        allItems.filter { it.type == ItemType.MOVIE && !it.isHidden }
    }

    val movieHistory = remember(history) {
        history.filter { it.type == ItemType.MOVIE }
    }

    val nsrMovieHistory = remember(nsrHistory) {
        nsrHistory.filter { it.type == NsrMediaType.MOVIE }
    }

    val vimeusMovieHistory = remember(vimeusHistory) {
        vimeusHistory.filter { it.type == VimeusType.MOVIE }
    }

    val unlimplayMovieHistory = remember(unlimplayHistory) {
        unlimplayHistory.filter { it.type == UnlimplayType.MOVIE }
    }

    if (isContentLoaded && movies.isEmpty() && movieHistory.isEmpty() && nsrMovieHistory.isEmpty() &&
        vimeusMovieHistory.isEmpty() && unlimplayMovieHistory.isEmpty() &&
        nsrState.items.isEmpty() &&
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
                        imageVector = Icons.Default.Movie,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(38.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "No hay pelÃ­culas cargadas",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Tus pelÃ­culas de listas IPTV, cuentas Xtream y fuentes de video aparecerÃ¡n aquÃ­ automÃ¡ticamente.",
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

    val moviesByCategory = remember(movies) {
        movies.groupBy { it.category }
    }
    val categories = remember(moviesByCategory) { moviesByCategory.keys.toList() }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF090E13)),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Dynamic "Continuar viendo" grid replaces the old hero banner.
        if (isContentLoaded && (movieHistory.isNotEmpty() || nsrMovieHistory.isNotEmpty() ||
                vimeusMovieHistory.isNotEmpty() || unlimplayMovieHistory.isNotEmpty())
        ) {
            item {
                ContinueWatchingGrid(
                    iptvHistory = movieHistory,
                    nsrHistory = nsrMovieHistory,
                    vimeusHistory = vimeusMovieHistory,
                    unlimplayHistory = unlimplayMovieHistory,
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
                    title = "NSRPlay Â· PelÃ­culas",
                    state = nsrState,
                    primaryColor = primaryColor,
                    watchedKeys = watchedNsr,
                    onItemClick = { selectedNsr = it },
                    onLoadMore = { NsrPlayCatalogCache.loadMore(context, NsrMediaType.MOVIE) },
                    onRetry = {
                        NsrPlayCatalogCache.ensureLoaded(
                            context = context,
                            type = NsrMediaType.MOVIE,
                            force = true
                        )
                    }
                )
            }
            "vimeus" -> item {
                VimeusRow(
                    title = "Vimeus Â· PelÃ­culas",
                    state = vimeusState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedVimeus = it },
                    onLoadMore = { VimeusCatalogCache.loadMore(context, VimeusType.MOVIE) },
                    onRetry = {
                        VimeusCatalogCache.ensureLoaded(
                            context, VimeusType.MOVIE, force = true
                        )
                    }
                )
            }
            "unlimplay" -> item {
                UnlimplayRow(
                    title = "Unlimplay Â· PelÃ­culas",
                    state = tmdbState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedUnlimplay = it },
                    onLoadMore = {
                        UnlimplayCatalogCache.loadMore(context, UnlimplayType.MOVIE)
                    },
                    onRetry = {
                        UnlimplayCatalogCache.ensureLoaded(
                            context, UnlimplayType.MOVIE, force = true
                        )
                    }
                )
            }
            "tukiplay" -> item {
                TmdbEmbedRow(
                    title = "TukiPlay · Películas",
                    state = tmdbState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedTuki = it },
                    onLoadMore = {
                        UnlimplayCatalogCache.loadMore(context, UnlimplayType.MOVIE)
                    },
                    onRetry = {
                        UnlimplayCatalogCache.ensureLoaded(
                            context, UnlimplayType.MOVIE, force = true
                        )
                    }
                )
            }
            "moviemaster" -> item {
                TmdbEmbedRow(
                    title = "MovieMaster · Películas",
                    state = tmdbState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedMovieMaster = it },
                    onLoadMore = {
                        UnlimplayCatalogCache.loadMore(context, UnlimplayType.MOVIE)
                    },
                    onRetry = {
                        UnlimplayCatalogCache.ensureLoaded(
                            context, UnlimplayType.MOVIE, force = true
                        )
                    },
                    badgeText = "MOVIEMASTER",
                    badgeColor = MovieMasterBadgeColor,
                    serviceName = "MovieMaster"
                )
            }
            "novatv" -> if (novatvOn) item {
                NovatvRow(
                    title = "Magis · Películas",
                    state = novaState,
                    primaryColor = primaryColor,
                    onItemClick = { selectedNovatv = it },
                    onRetry = {
                        NovatvCatalogCache.ensureLoaded(context, "movies", force = true)
                    }
                )
            }
        }

        // Section: "â–  Destacadas hoy"
        if (movies.isNotEmpty()) {
            item {
                Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(primaryColor)
                    )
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
                    itemsIndexed(movies.take(10), key = { _, movie -> movie.id }) { index, movie ->
                        NumberedPosterCard(
                            item = movie,
                            rank = index + 1,
                            isWatched = watchedIds.contains(movie.id),
                            badge = "IPTV",
                            badgeColor = IptvBadgeColor,
                            typeBadge = contentTypeBadge(movie),
                            typeBadgeColor = contentTypeBadgeColor(movie),
                            onClick = { onPlayItem(movie) },
                            primaryColor = primaryColor
                        )
                    }
                }
            }
            }
        }

        // Sections per category in IPTV list
        categories.take(8).forEach { catName ->
            val catMovies = moviesByCategory[catName].orEmpty()
            if (catMovies.isNotEmpty()) {
                item {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(primaryColor)
                            )
                            Text(
                                text = " $catName (${catMovies.size})",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(end = 16.dp)
                        ) {
                            items(catMovies.take(15), key = { it.id }) { movie ->
                                StandardPosterCard(
                                    title = movie.name,
                                    posterUrl = movie.logoUrl,
                                    subtitle = movie.category,
                                    badge = "IPTV",
                                    badgeColor = IptvBadgeColor,
                                    typeBadge = contentTypeBadge(movie),
                                    typeBadgeColor = contentTypeBadgeColor(movie),
                                    isWatched = watchedIds.contains(movie.id),
                                    onClick = { onPlayItem(movie) },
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
