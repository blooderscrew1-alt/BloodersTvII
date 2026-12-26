package com.example.ui.screens


import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.iptv.IptvSearchResult
import com.example.data.iptv.IptvSeries
import com.example.data.iptv.IptvSeriesGrouping
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.nsrplay.NsrMedia
import com.example.data.nsrplay.NsrMediaType
import com.example.data.nsrplay.NsrPlayException
import com.example.data.nsrplay.NsrPlayRepository
import com.example.data.nsrplay.watchKey
import com.example.data.novatv.Novatv
import com.example.data.novatv.NovatvCard
import com.example.data.repository.IptvRepository
import com.example.data.tmdbembed.TmdbEmbedSource
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayRepository
import com.example.data.unlimplay.UnlimplayType
import com.example.data.vimeus.VimeusMedia
import com.example.data.vimeus.VimeusRepository
import com.example.data.vimeus.VimeusType
import com.example.ui.components.IptvBadgeColor
import com.example.ui.components.MovieMasterBadgeColor
import com.example.ui.components.NovatvBadgeColor
import com.example.ui.components.NsrBadgeColor
import com.example.ui.components.SearchPosterCarousel
import com.example.ui.components.SearchPosterItem
import com.example.ui.components.UnlimplayBadgeColor
import com.example.ui.components.VimeusBadgeColor
import com.example.ui.components.contentTypeLabelColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.ui.components.TvOutlinedTextField

@Composable
fun SearchScreen(
    repository: IptvRepository,
    onPlayItem: (PlaylistItem) -> Unit,
    onPlaySeriesEpisode: ((PlaylistItem, List<com.example.data.iptv.IptvEpisode>) -> Unit)? = null,
    primaryColor: Color = Color(0xFFCCFF00),
    modifier: Modifier = Modifier
) {
    val allItems by repository.visibleItems.collectAsState()
    val history by repository.history.collectAsState()
    val watchedNsr by repository.watchedNsr.collectAsState()
    val watchedVimeus by repository.vimeusWatched.collectAsState()
    val watchedUnlimplay by repository.unlimplayWatched.collectAsState()
    val videoSources by repository.videoSources.collectAsState()
    val searchHistory by repository.searchHistory.collectAsState()
    val enabledSources = remember(videoSources) {
        videoSources.filter { it.enabled }.map { it.id }.toSet()
    }
    val watchedIds = remember(history) { history.map { it.itemId }.toSet() }
    val watchedEpisodeIds by repository.watchedEpisodeIds.collectAsState()
    val context = LocalContext.current
    val nsrRepository = remember { NsrPlayRepository(context.applicationContext) }
    val vimeusRepository = remember { VimeusRepository(context.applicationContext) }
    val unlimplayRepository = remember { UnlimplayRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val filterFocusRequester = remember { FocusRequester() }
    val searchFieldFocusRequester = remember { FocusRequester() }

    var query by remember { mutableStateOf("") }
    var iptvSubmittedQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("Todo") }
    var isSearchBarVisible by rememberSaveable { mutableStateOf(true) }
    var shouldFocusSearchField by remember { mutableStateOf(false) }

    var nsrSubmittedQuery by remember { mutableStateOf("") }
    var nsrResults by remember { mutableStateOf<List<NsrMedia>>(emptyList()) }
    var nsrLoading by remember { mutableStateOf(false) }
    var nsrError by remember { mutableStateOf<String?>(null) }
    var selectedNsr by remember { mutableStateOf<NsrMedia?>(null) }

    var vimeusSubmittedQuery by remember { mutableStateOf("") }
    var vimeusResults by remember { mutableStateOf<List<VimeusMedia>>(emptyList()) }
    var vimeusLoading by remember { mutableStateOf(false) }
    var vimeusError by remember { mutableStateOf<String?>(null) }
    var selectedVimeus by remember { mutableStateOf<VimeusMedia?>(null) }

    var unlimplaySubmittedQuery by remember { mutableStateOf("") }
    var unlimplayResults by remember { mutableStateOf<List<UnlimplayMedia>>(emptyList()) }
    var unlimplayLoading by remember { mutableStateOf(false) }
    var unlimplayError by remember { mutableStateOf<String?>(null) }
    var selectedUnlimplay by remember { mutableStateOf<UnlimplayMedia?>(null) }
    var selectedEmbed by remember { mutableStateOf<Pair<TmdbEmbedSource, UnlimplayMedia>?>(null) }
    var selectedIptvSeries by remember { mutableStateOf<IptvSeries?>(null) }

    val novatvStore = remember { Novatv.config(context.applicationContext) }
    val novatvVersion by novatvStore.version.collectAsState()
    val novatvOn = remember(enabledSources, novatvVersion) {
        "novatv" in enabledSources && novatvStore.isVodEnabled()
    }
    var novatvSubmittedQuery by remember { mutableStateOf("") }
    var novatvResults by remember { mutableStateOf<List<NovatvCard>>(emptyList()) }
    var novatvLoading by remember { mutableStateOf(false) }
    var novatvError by remember { mutableStateOf<String?>(null) }
    var selectedNovatv by remember { mutableStateOf<NovatvCard?>(null) }

    fun submitNsrSearch() {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2 || selectedFilter == "Canales") return
        if (cleanQuery == nsrSubmittedQuery && nsrLoading) return

        nsrSubmittedQuery = cleanQuery
        nsrLoading = true
        nsrError = null
        nsrResults = emptyList()
        keyboard?.hide()

        scope.launch {
            try {
                val result = nsrRepository.searchWithCatalogFallback(
                    query = cleanQuery,
                    preferredType = when (selectedFilter) {
                        "Películas" -> NsrMediaType.MOVIE
                        "Series" -> NsrMediaType.SERIES
                        else -> null
                    }
                )
                if (nsrSubmittedQuery == cleanQuery) {
                    nsrResults = result
                    nsrError = null
                }
            } catch (e: NsrPlayException) {
                if (nsrSubmittedQuery == cleanQuery) {
                    nsrError = e.message ?: "NSRPlay rechazó la búsqueda."
                }
            } catch (_: Throwable) {
                if (nsrSubmittedQuery == cleanQuery) {
                    nsrError = "No se pudo buscar en NSRPlay."
                }
            } finally {
                if (nsrSubmittedQuery == cleanQuery) {
                    nsrLoading = false
                }
            }
        }
    }

    fun submitVimeusSearch() {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2 || selectedFilter == "Canales") return
        if (cleanQuery == vimeusSubmittedQuery && vimeusLoading) return

        vimeusSubmittedQuery = cleanQuery
        vimeusLoading = true
        vimeusError = null
        vimeusResults = emptyList()

        scope.launch {
            try {
                val result = vimeusRepository.search(
                    query = cleanQuery,
                    preferredType = when (selectedFilter) {
                        "Películas" -> VimeusType.MOVIE
                        "Series" -> VimeusType.SERIES
                        else -> null
                    }
                )
                if (vimeusSubmittedQuery == cleanQuery) {
                    vimeusResults = result
                    vimeusError = null
                }
            } catch (e: Exception) {
                if (vimeusSubmittedQuery == cleanQuery) {
                    vimeusError = e.message ?: "Vimeus rechazó la búsqueda."
                }
            } finally {
                if (vimeusSubmittedQuery == cleanQuery) {
                    vimeusLoading = false
                }
            }
        }
    }

    fun submitUnlimplaySearch() {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2 || selectedFilter == "Canales") return
        if (cleanQuery == unlimplaySubmittedQuery && unlimplayLoading) return

        unlimplaySubmittedQuery = cleanQuery
        unlimplayLoading = true
        unlimplayError = null
        unlimplayResults = emptyList()

        scope.launch {
            try {
                val result = unlimplayRepository.search(
                    query = cleanQuery,
                    preferredType = when (selectedFilter) {
                        "Películas" -> UnlimplayType.MOVIE
                        "Series" -> UnlimplayType.SERIES
                        else -> null
                    }
                )
                if (unlimplaySubmittedQuery == cleanQuery) {
                    unlimplayResults = result
                    unlimplayError = null
                }
            } catch (e: Exception) {
                if (unlimplaySubmittedQuery == cleanQuery) {
                    unlimplayError = e.message ?: "Unlimplay rechazó la búsqueda."
                }
            } finally {
                if (unlimplaySubmittedQuery == cleanQuery) {
                    unlimplayLoading = false
                }
            }
        }
    }

    fun submitNovatvSearch() {
        val cleanQuery = query.trim()
        if (!novatvOn || cleanQuery.length < 2 || selectedFilter == "Canales") return
        if (cleanQuery == novatvSubmittedQuery && novatvLoading) return

        novatvSubmittedQuery = cleanQuery
        novatvLoading = true
        novatvError = null
        novatvResults = emptyList()

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { Novatv.search(cleanQuery) }
                if (novatvSubmittedQuery == cleanQuery) {
                    novatvResults = result
                    novatvError = null
                }
            } catch (e: Throwable) {
                if (novatvSubmittedQuery == cleanQuery) {
                    novatvError = e.message?.takeIf { it.isNotBlank() }
                        ?: "Magis rechazó la búsqueda."
                }
            } finally {
                if (novatvSubmittedQuery == cleanQuery) {
                    novatvLoading = false
                }
            }
        }
    }

    fun runSearch(searchText: String = query) {
        if (query != searchText) {
            query = searchText
        }
        val cleanQuery = searchText.trim()
        iptvSubmittedQuery = if (cleanQuery.length >= 2) cleanQuery else ""
        submitNsrSearch()
        // Stagger the remaining providers so a low-end TV box is not
        // saturated by three searches plus page loading at the same time.
        scope.launch {
            delay(300)
            if (query.trim() == cleanQuery) submitUnlimplaySearch()
            delay(300)
            if (query.trim() == cleanQuery) submitVimeusSearch()
            delay(300)
            if (query.trim() == cleanQuery) submitNovatvSearch()
        }
        keyboard?.hide()
        if (cleanQuery.length >= 2) {
            repository.addSearchHistory(cleanQuery)
            isSearchBarVisible = false
        }
    }

    LaunchedEffect(shouldFocusSearchField, isSearchBarVisible) {
        if (shouldFocusSearchField && isSearchBarVisible) {
            searchFieldFocusRequester.requestFocus()
            shouldFocusSearchField = false
        }
    }

    LaunchedEffect(isSearchBarVisible) {
        if (!isSearchBarVisible) {
            runCatching { filterFocusRequester.requestFocus() }
        }
    }

    val filteredItems = remember(iptvSubmittedQuery, allItems, selectedFilter) {
        val submitted = iptvSubmittedQuery
        if (submitted.isBlank()) emptyList()
        else {
            allItems.filter { item ->
                if (item.isHidden || item.type == ItemType.ADULT) return@filter false
                val matchesQuery = item.name.contains(submitted, ignoreCase = true) ||
                        item.category.contains(submitted, ignoreCase = true)

                val matchesType = when (selectedFilter) {
                    "Canales" -> item.type == ItemType.LIVE
                    "Películas" -> item.type == ItemType.MOVIE
                    "Series" -> item.type == ItemType.SERIES
                    else -> true
                }
                matchesQuery && matchesType
            }.take(150)
        }
    }

    selectedIptvSeries?.let { series ->
        IptvSeriesDetailScreen(
            series = series,
            primaryColor = primaryColor,
            watchedIds = watchedEpisodeIds,
            onPlayItem = onPlayItem,
            onPlayEpisode = onPlaySeriesEpisode,
            onBack = { selectedIptvSeries = null }
        )
        return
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

    selectedEmbed?.let { (source, media) ->
        TmdbEmbedDetailScreen(
            source = source,
            media = media,
            repository = unlimplayRepository,
            primaryColor = primaryColor,
            onBack = { selectedEmbed = null }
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

    val showNovatv = novatvOn && selectedFilter != "Canales" &&
        novatvSubmittedQuery.isNotBlank() &&
        novatvSubmittedQuery == query.trim()

    val showNsr = "nsr" in enabledSources && selectedFilter != "Canales" &&
        nsrSubmittedQuery.isNotBlank() &&
        nsrSubmittedQuery == query.trim()

    val showVimeus = "vimeus" in enabledSources && selectedFilter != "Canales" &&
        vimeusSubmittedQuery.isNotBlank() &&
        vimeusSubmittedQuery == query.trim()

    val showUnlimplay = "unlimplay" in enabledSources && selectedFilter != "Canales" &&
        unlimplaySubmittedQuery.isNotBlank() &&
        unlimplaySubmittedQuery == query.trim()

    val nsrVisibleResults = remember(nsrResults, selectedFilter) {
        when (selectedFilter) {
            "Películas" -> nsrResults.filter { it.type == NsrMediaType.MOVIE }
            "Series" -> nsrResults.filter { it.type == NsrMediaType.SERIES }
            else -> nsrResults
        }
    }

    val vimeusVisibleResults = remember(vimeusResults, selectedFilter) {
        when (selectedFilter) {
            "Películas" -> vimeusResults.filter { it.type == VimeusType.MOVIE }
            "Series" -> vimeusResults.filter { it.type != VimeusType.MOVIE }
            else -> vimeusResults
        }
    }

    val unlimplayVisibleResults = remember(unlimplayResults, selectedFilter) {
        when (selectedFilter) {
            "Películas" -> unlimplayResults.filter { it.type == UnlimplayType.MOVIE }
            "Series" -> unlimplayResults.filter { it.type != UnlimplayType.MOVIE }
            else -> unlimplayResults
        }
    }

    val iptvResults = remember(filteredItems) {
        IptvSeriesGrouping.mergeSearchResults(filteredItems)
    }

    val noLocal = iptvResults.isEmpty()
    val iptvReady = iptvSubmittedQuery.isNotBlank() && iptvSubmittedQuery == query.trim()
    val novatvVisibleResults = remember(novatvResults, selectedFilter) {
        when (selectedFilter) {
            "Películas" -> novatvResults.filter { !it.isSeriesLike }
            "Series" -> novatvResults.filter { it.isSeriesLike }
            else -> novatvResults
        }
    }
    val noNovatv = !showNovatv ||
        (novatvVisibleResults.isEmpty() && !novatvLoading && novatvError == null)
    val noNsr = !showNsr || (nsrVisibleResults.isEmpty() && !nsrLoading && nsrError == null)
    val noVimeus = !showVimeus ||
        (vimeusVisibleResults.isEmpty() && !vimeusLoading && vimeusError == null)
    val noUnlimplay = !showUnlimplay ||
        (unlimplayVisibleResults.isEmpty() && !unlimplayLoading && unlimplayError == null)

    val savedPosterScale by repository.searchPosterScale.collectAsState()
    var posterScale by remember { mutableFloatStateOf(savedPosterScale) }
    LaunchedEffect(savedPosterScale) {
        posterScale = savedPosterScale
    }

    val iptvPosterItems = remember(iptvResults, watchedIds) {
        iptvResults.map { result ->
            when (result) {
                is IptvSearchResult.Single -> {
                    // A single search hit of a series is one episode/chapter;
                    // grouped results are the series itself.
                    val typeLabel = when (result.item.type) {
                        ItemType.LIVE -> "Canal"
                        ItemType.MOVIE -> "Película"
                        ItemType.SERIES -> "Capítulo"
                        ItemType.ADULT -> "Adulto"
                    }
                    SearchPosterItem(
                        key = "iptv:${result.item.id}",
                        title = result.item.name,
                        posterUrl = result.item.logoUrl,
                        typeLabel = typeLabel,
                        typeColor = contentTypeLabelColor(typeLabel),
                        subtitle = result.item.category,
                        isWatched = watchedIds.contains(result.item.id),
                        sourceLabel = "IPTV",
                        sourceColor = IptvBadgeColor
                    )
                }
                is IptvSearchResult.SeriesGroup -> SearchPosterItem(
                    key = "iptv:series:${result.series.key}",
                    title = result.series.title,
                    posterUrl = result.series.posterUrl,
                    typeLabel = "Serie",
                    typeColor = contentTypeLabelColor("Serie"),
                    subtitle = "${result.series.episodes.size} episodios · ${result.series.category}",
                    isWatched = false,
                    sourceLabel = "IPTV",
                    sourceColor = IptvBadgeColor
                )
            }
        }
    }

    val vimeusPosterItems = remember(showVimeus, vimeusVisibleResults, watchedVimeus) {
        if (!showVimeus) emptyList() else vimeusVisibleResults.map { media ->
            val typeLabel = when (media.type) {
                VimeusType.MOVIE -> "Película"
                VimeusType.SERIES -> "Serie"
                VimeusType.ANIME -> "Anime"
            }
            SearchPosterItem(
                key = "vimeus:${media.id}",
                title = media.title,
                posterUrl = media.posterUrl,
                typeLabel = typeLabel,
                typeColor = contentTypeLabelColor(typeLabel),
                subtitle = listOfNotNull(
                    media.year,
                    media.totalSeasons.takeIf { it > 0 }?.let { "${it} temp." }
                ).joinToString(" · ").ifBlank { null },
                isWatched = watchedVimeus.contains(media.watchKey()),
                sourceLabel = "VIMEUS",
                sourceColor = VimeusBadgeColor
            )
        }
    }

    val unlimplayPosterItems = remember(showUnlimplay, unlimplayVisibleResults, watchedUnlimplay) {
        if (!showUnlimplay) emptyList() else unlimplayVisibleResults.map { media ->
            val typeLabel = when (media.type) {
                UnlimplayType.MOVIE -> "Película"
                UnlimplayType.SERIES -> "Serie"
                UnlimplayType.ANIME -> "Anime"
            }
            SearchPosterItem(
                key = "unlimplay:${media.id}",
                title = media.title,
                posterUrl = media.posterUrl,
                typeLabel = typeLabel,
                typeColor = contentTypeLabelColor(typeLabel),
                subtitle = listOfNotNull(
                    media.year,
                    media.rating?.let { "★. %.1f".format(it) }
                ).joinToString(" · ").ifBlank { null },
                isWatched = watchedUnlimplay.contains(media.watchKey()),
                sourceLabel = "UNLIMPLAY",
                sourceColor = UnlimplayBadgeColor
            )
        }
    }

    val showFacilitoplay = showUnlimplay && "facilitoplay" in enabledSources
    val showMovieMaster = showUnlimplay && "moviemaster" in enabledSources
    val showTukiplay = showUnlimplay && "tukiplay" in enabledSources
    val facilitoplayBadgeColor = Color(0xFF00C2A8)
    val facilitoplayPosterItems = remember(showFacilitoplay, unlimplayVisibleResults) {
        if (!showFacilitoplay) emptyList() else unlimplayVisibleResults.map { media ->
            val typeLabel = when (media.type) {
                UnlimplayType.MOVIE -> "Película"
                UnlimplayType.SERIES -> "Serie"
                UnlimplayType.ANIME -> "Anime"
            }
            SearchPosterItem(
                key = "facilitoplay:${media.id}",
                title = media.title,
                posterUrl = media.posterUrl,
                typeLabel = typeLabel,
                typeColor = contentTypeLabelColor(typeLabel),
                subtitle = listOfNotNull(
                    media.year,
                    media.rating?.let { "★. %.1f".format(it) }
                ).joinToString(" · ").ifBlank { null },
                isWatched = false,
                sourceLabel = "FACILITOPLAY",
                sourceColor = facilitoplayBadgeColor
            )
        }
    }

    val movieMasterBadgeColor = MovieMasterBadgeColor
    val movieMasterPosterItems = remember(showMovieMaster, unlimplayVisibleResults) {
        if (!showMovieMaster) emptyList() else unlimplayVisibleResults.map { media ->
            val typeLabel = when (media.type) {
                UnlimplayType.MOVIE -> "Película"
                UnlimplayType.SERIES -> "Serie"
                UnlimplayType.ANIME -> "Anime"
            }
            SearchPosterItem(
                key = "moviemaster:${media.id}",
                title = media.title,
                posterUrl = media.posterUrl,
                typeLabel = typeLabel,
                typeColor = contentTypeLabelColor(typeLabel),
                subtitle = listOfNotNull(
                    media.year,
                    media.rating?.let { "★ %.1f".format(it) }
                ).joinToString(" · ").ifBlank { null },
                isWatched = false,
                sourceLabel = "MOVIEMASTER",
                sourceColor = movieMasterBadgeColor
            )
        }
    }

    val tukiplayBadgeColor = Color(0xFFFFB300)
    val tukiplayPosterItems = remember(showTukiplay, unlimplayVisibleResults) {
        if (!showTukiplay) emptyList() else unlimplayVisibleResults.map { media ->
            val typeLabel = when (media.type) {
                UnlimplayType.MOVIE -> "Película"
                UnlimplayType.SERIES -> "Serie"
                UnlimplayType.ANIME -> "Anime"
            }
            SearchPosterItem(
                key = "tukiplay:${media.id}",
                title = media.title,
                posterUrl = media.posterUrl,
                typeLabel = typeLabel,
                typeColor = contentTypeLabelColor(typeLabel),
                subtitle = listOfNotNull(
                    media.year,
                    media.rating?.let { "★ %.1f".format(it) }
                ).joinToString(" · ").ifBlank { null },
                isWatched = false,
                sourceLabel = "TUKIPLAY",
                sourceColor = tukiplayBadgeColor
            )
        }
    }

    val nsrPosterItems = remember(showNsr, nsrVisibleResults, watchedNsr) {
        if (!showNsr) emptyList() else nsrVisibleResults.map { media ->
            val typeLabel = if (media.type == NsrMediaType.SERIES) "Serie" else "Película"
            SearchPosterItem(
                key = "nsr:${media.slug}",
                title = media.title,
                posterUrl = media.posterOrNull,
                typeLabel = typeLabel,
                typeColor = contentTypeLabelColor(typeLabel),
                subtitle = listOfNotNull(
                    media.year,
                    media.rating?.let { "★. $it" }
                ).joinToString(" · ").ifBlank { null },
                isWatched = watchedNsr.contains(media.watchKey()),
                sourceLabel = "NSRPLAY",
                sourceColor = NsrBadgeColor
            )
        }
    }

    val novatvPosterItems = remember(showNovatv, novatvVisibleResults) {
        if (!showNovatv) emptyList() else novatvVisibleResults.map { card ->
            val typeLabel = when (card.kind) {
                "series" -> "Serie"
                "anime" -> "Anime"
                "kids" -> "Infantil"
                "live" -> "Canal"
                else -> "Película"
            }
            SearchPosterItem(
                key = "novatv:${card.id}",
                title = card.title,
                posterUrl = card.poster.takeIf { it.isNotBlank() },
                typeLabel = typeLabel,
                typeColor = contentTypeLabelColor(typeLabel),
                subtitle = listOfNotNull(
                    card.year.takeIf { it.isNotBlank() },
                    card.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
                ).joinToString(" · ").ifBlank { null },
                isWatched = false,
                sourceLabel = "MAGIS",
                sourceColor = NovatvBadgeColor
            )
        }
    }

    val providerSections = buildList {
        if (showNovatv) add(
            ProviderSectionUi(
                id = "novatv",
                label = "Magis",
                badgeColor = NovatvBadgeColor,
                items = novatvPosterItems,
                resultCount = novatvVisibleResults.size,
                isLoading = novatvLoading,
                error = novatvError,
                emptyMessage = "Magis no devolvió títulos para \"$novatvSubmittedQuery\".",
                onRetry = { submitNovatvSearch() },
                onOpen = { index -> selectedNovatv = novatvVisibleResults[index] }
            )
        )
        if (showNsr) add(
            ProviderSectionUi(
                id = "nsr",
                label = "NSRPlay",
                badgeColor = Color(0xFF00D5FF),
                items = nsrPosterItems,
                resultCount = nsrVisibleResults.size,
                isLoading = nsrLoading,
                error = nsrError,
                emptyMessage = "NSRPlay no devolvió títulos para \"$nsrSubmittedQuery\".",
                onRetry = { submitNsrSearch() },
                onOpen = { index -> selectedNsr = nsrVisibleResults[index] }
            )
        )
        if (showVimeus) add(
            ProviderSectionUi(
                id = "vimeus",
                label = "Vimeus",
                badgeColor = VimeusBadgeColor,
                items = vimeusPosterItems,
                resultCount = vimeusVisibleResults.size,
                isLoading = vimeusLoading,
                error = vimeusError,
                emptyMessage = "Vimeus no devolvió títulos para \"$vimeusSubmittedQuery\".",
                onRetry = { submitVimeusSearch() },
                onOpen = { index -> selectedVimeus = vimeusVisibleResults[index] }
            )
        )
        if (showUnlimplay) add(
            ProviderSectionUi(
                id = "unlimplay",
                label = "Unlimplay",
                badgeColor = UnlimplayBadgeColor,
                items = unlimplayPosterItems,
                resultCount = unlimplayVisibleResults.size,
                isLoading = unlimplayLoading,
                error = unlimplayError,
                emptyMessage = "Unlimplay no devolvió títulos para \"$unlimplaySubmittedQuery\".",
                onRetry = { submitUnlimplaySearch() },
                onOpen = { index -> selectedUnlimplay = unlimplayVisibleResults[index] }
            )
        )
        if (showFacilitoplay) add(
            ProviderSectionUi(
                id = "facilitoplay",
                label = "FacilitoPlay",
                badgeColor = facilitoplayBadgeColor,
                items = facilitoplayPosterItems,
                resultCount = unlimplayVisibleResults.size,
                isLoading = unlimplayLoading,
                error = unlimplayError,
                emptyMessage = "FacilitoPlay no devolvió títulos para \"$unlimplaySubmittedQuery\".",
                onRetry = { submitUnlimplaySearch() },
                onOpen = { index ->
                    selectedEmbed = TmdbEmbedSource.FACILITOPLAY to unlimplayVisibleResults[index]
                }
            )
        )
        if (showMovieMaster) add(
            ProviderSectionUi(
                id = "moviemaster",
                label = "MovieMaster",
                badgeColor = movieMasterBadgeColor,
                items = movieMasterPosterItems,
                resultCount = unlimplayVisibleResults.size,
                isLoading = unlimplayLoading,
                error = unlimplayError,
                emptyMessage = "MovieMaster no devolvió títulos para \"$unlimplaySubmittedQuery\".",
                onRetry = { submitUnlimplaySearch() },
                onOpen = { index ->
                    selectedEmbed = TmdbEmbedSource.MOVIEMASTER to unlimplayVisibleResults[index]
                }
            )
        )
        if (showTukiplay) add(
            ProviderSectionUi(
                id = "tukiplay",
                label = "TukiPlay",
                badgeColor = tukiplayBadgeColor,
                items = tukiplayPosterItems,
                resultCount = unlimplayVisibleResults.size,
                isLoading = unlimplayLoading,
                error = unlimplayError,
                emptyMessage = "TukiPlay no devolvió títulos para \"$unlimplaySubmittedQuery\".",
                onRetry = { submitUnlimplaySearch() },
                onOpen = { index ->
                    selectedEmbed = TmdbEmbedSource.TUKIPLAY to unlimplayVisibleResults[index]
                }
            )
        )
    }.sortedBy { section ->
        videoSources.indexOfFirst { it.id == section.id }.let { if (it < 0) 99 else it }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF090E13))
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        if (isSearchBarVisible) {
            TvOutlinedTextField(
            value = query,
            onValueChange = { newValue ->
                query = newValue
                iptvSubmittedQuery = ""
                if (newValue.trim() != nsrSubmittedQuery) {
                    nsrResults = emptyList()
                    nsrError = null
                    nsrLoading = false
                }
                if (newValue.trim() != vimeusSubmittedQuery) {
                    vimeusResults = emptyList()
                    vimeusError = null
                    vimeusLoading = false
                }
                if (newValue.trim() != unlimplaySubmittedQuery) {
                    unlimplayResults = emptyList()
                    unlimplayError = null
                    unlimplayLoading = false
                }
            },
            placeholder = {
                Text(
                    "Buscar en IPTV, Vimeus, Unlimplay y MovieMaster...",
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotBlank()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Limpiar búsqueda",
                                tint = Color(0xFF8F9DAA),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            runSearch()
                        },
                        modifier = Modifier.testTag("search_nsrplay_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Buscar en NSRPlay y Vimeus",
                            tint = primaryColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                runSearch()
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = primaryColor,
                unfocusedBorderColor = Color(0xFF22303E),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF0F1722),
                unfocusedContainerColor = Color(0xFF0F1722),
                cursorColor = primaryColor
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .widthIn(max = 900.dp)
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        focusManager.clearFocus(force = true)
                        runCatching { filterFocusRequester.requestFocus() }
                        true
                    } else {
                        false
                    }
                }
                .testTag("iptv_search_input"),
            // Focuses the field (without opening the keyboard) when the
            // search bar is reopened from the results header.
            focusRequester = searchFieldFocusRequester
        )
        }

        if (isSearchBarVisible && query.isBlank() && searchHistory.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Búsquedas recientes",
                    color = Color(0xFF8F9DAA),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { repository.clearSearchHistory() },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("Borrar todo", color = Color(0xFFFF8A96), fontSize = 10.sp)
                }
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(searchHistory, key = { it }) { term ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF141F2B))
                            .border(1.dp, Color(0xFF233242), RoundedCornerShape(50))
                            .padding(start = 11.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = term,
                            color = Color(0xFFD8E2EC),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clickable {
                                    query = term
                                    iptvSubmittedQuery = ""
                                    nsrResults = emptyList()
                                    nsrError = null
                                    nsrLoading = false
                                    vimeusResults = emptyList()
                                    vimeusError = null
                                    vimeusLoading = false
                                    unlimplayResults = emptyList()
                                    unlimplayError = null
                                    unlimplayLoading = false
                                    runSearch(term)
                                }
                                .padding(vertical = 7.dp, horizontal = 2.dp)
                        )
                        IconButton(
                            onClick = { repository.removeSearchHistory(term) },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Quitar $term del historial",
                                tint = Color(0xFF8F9DAA),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (isSearchBarVisible) {
            Spacer(modifier = Modifier.height(10.dp))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (!isSearchBarVisible) {
                IconButton(
                    onClick = {
                        isSearchBarVisible = true
                        shouldFocusSearchField = true
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("search_reopen_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Editar búsqueda",
                        tint = primaryColor,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(listOf("Todo", "Canales", "Películas", "Series"), key = { it }) { filter ->
                    val isSelected = selectedFilter == filter
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedFilter = filter
                            if (filter == "Canales") {
                                nsrResults = emptyList()
                                nsrError = null
                                nsrLoading = false
                            }
                        },
                        modifier = if (filter == "Todo") {
                            Modifier.focusRequester(filterFocusRequester)
                        } else {
                            Modifier
                        },
                        label = {
                            Text(
                                text = filter,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = primaryColor,
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF141F2B),
                            labelColor = Color(0xFF9FB0C0)
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            borderColor = if (isSelected) primaryColor else Color(0xFF233242),
                            enabled = true,
                            selected = isSelected
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "A",
                color = Color(0xFF8F9DAA),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
            PosterScaleSlider(
                initialScale = posterScale,
                primaryColor = primaryColor,
                onCommit = { scale ->
                    posterScale = scale
                    repository.setSearchPosterScale(scale)
                }
            )
            Text(
                text = "A",
                color = Color(0xFFB8C6D3),
                fontSize = 14.sp,
                fontWeight = FontWeight.Black
            )
        }

        if (query.trim().isNotBlank() && !iptvReady) {
            Text(
                text = if (query.trim().length < 2) {
                    "Escribe al menos 2 letras y pulsa OK para buscar"
                } else {
                    "Pulsa OK o la lupa para buscar en IPTV, NSRPlay, Vimeus y Unlimplay"
                },
                color = Color(0xFF7F8F9F),
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (query.isBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF131D28)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Búsqueda unificada",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "Escribe y pulsa OK o la lupa para buscar en tus listas IPTV, NSRPlay, Vimeus, Unlimplay y MovieMaster.",
                        color = Color(0xFF8F9DAA),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (!iptvReady) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (query.trim().length < 2) {
                            "Escribe al menos 2 letras"
                        } else {
                            "Pulsa OK para buscar"
                        },
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = "Los resultados aparecerán después de confirmar la búsqueda, no mientras escribes.",
                        color = Color(0xFF8F9DAA),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (noLocal && noNsr && noVimeus && noUnlimplay && noNovatv) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Sin resultados",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (showNsr || showVimeus || showUnlimplay) {
                            "No se encontraron coincidencias para \"$query\" en tus listas, NSRPlay, Vimeus, Unlimplay ni MovieMaster."
                        } else {
                            "No se encontraron coincidencias para \"$query\" en tus listas IPTV."
                        },
                        color = Color(0xFF8F9DAA),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )

                    if (selectedFilter != "Canales" && query.trim().length >= 2) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = { runSearch() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryColor,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = if (showNsr || showVimeus || showUnlimplay) {
                                    "Reintentar búsqueda en proveedores"
                                } else {
                                    "Buscar también en NSRPlay y Vimeus"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                if (iptvResults.isNotEmpty()) {
                    item(key = "iptv_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(NsrBadgeColor)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "IPTV",
                                    color = Color.Black,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "En tus listas IPTV · ${iptvResults.size} resultados",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    item(key = "iptv_carousel") {
                        SearchPosterCarousel(
                            items = iptvPosterItems,
                            accentColor = NsrBadgeColor,
                            posterScale = posterScale,
                            onOpen = { index ->
                            when (val result = iptvResults[index]) {
                                is IptvSearchResult.Single -> {
                                    keyboard?.hide()
                                    onPlayItem(result.item)
                                }
                                is IptvSearchResult.SeriesGroup -> {
                                    keyboard?.hide()
                                    selectedIptvSeries = result.series
                                }
                            }
                        }
                        )
                    }
                }

                providerSections.forEach { section ->
                    item(key = "${section.id}_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(section.badgeColor)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = section.label.uppercase(),
                                    color = Color.Black,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (section.resultCount > 0) {
                                    "${section.label} · ${section.resultCount} resultados"
                                } else {
                                    section.label
                                },
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            TextButton(onClick = section.onRetry) {
                                Text("Actualizar", color = primaryColor, fontSize = 10.sp)
                            }
                        }
                    }

                    if (section.isLoading) {
                        item(key = "${section.id}_loading") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = primaryColor,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Buscando en ${section.label}...",
                                    color = Color(0xFF8F9DAA),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    section.error?.let { message ->
                        item(key = "${section.id}_error") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = message,
                                    color = Color(0xFFFF8A96),
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = section.onRetry) {
                                    Text("Reintentar", color = primaryColor, fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    if (!section.isLoading && section.error == null && section.resultCount == 0) {
                        item(key = "${section.id}_empty") {
                            Text(
                                text = section.emptyMessage,
                                color = Color(0xFF7F8F9F),
                                fontSize = 10.sp
                            )
                        }
                    }

                    if (section.items.isNotEmpty()) {
                        item(key = "${section.id}_carousel") {
                            SearchPosterCarousel(
                                items = section.items,
                                accentColor = section.badgeColor,
                                posterScale = posterScale,
                                onOpen = { index ->
                                    keyboard?.hide()
                                    section.onOpen(index)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}





/**
 * Keeps the drag value local so sliding it does not recompose every search
 * result section; the parent only sees the committed value.
 */
@Composable
private fun PosterScaleSlider(
    initialScale: Float,
    primaryColor: Color,
    onCommit: (Float) -> Unit
) {
    var draftScale by remember { mutableFloatStateOf(initialScale) }
    LaunchedEffect(initialScale) { draftScale = initialScale }
    Slider(
        value = draftScale,
        onValueChange = { draftScale = it },
        onValueChangeFinished = { onCommit(draftScale) },
        valueRange = 0f..1f,
        colors = SliderDefaults.colors(
            thumbColor = primaryColor,
            activeTrackColor = primaryColor,
            inactiveTrackColor = Color(0xFF2A3947)
        ),
        modifier = Modifier
            .width(116.dp)
            .testTag("search_poster_size_slider")
    )
}

private data class ProviderSectionUi(
    val id: String,
    val label: String,
    val badgeColor: Color,
    val items: List<SearchPosterItem>,
    val resultCount: Int,
    val isLoading: Boolean,
    val error: String?,
    val emptyMessage: String,
    val onRetry: () -> Unit,
    val onOpen: (Int) -> Unit
)
