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
import androidx.compose.material3.OutlinedTextField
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
import coil.imageLoader
import coil.request.ImageRequest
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
import com.example.data.search.UnifiedSearch
import com.example.data.search.UnifiedSource
import com.example.data.search.UnifiedSourceKind
import com.example.data.tmdbembed.TmdbEmbedSource
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayRepository
import com.example.data.unlimplay.UnlimplayType
import com.example.data.vimeus.VimeusMedia
import com.example.data.vimeus.VimeusRepository
import com.example.data.vimeus.VimeusType
import com.example.ui.components.IptvBadgeColor
import com.example.ui.components.NsrBadgeColor
import com.example.ui.components.SearchPosterCarousel
import com.example.ui.components.SearchPosterItem
import com.example.ui.components.contentTypeLabelColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    // Key of the unified result whose full-screen poster/sources menu is open.
    var selectedUnifiedKey by remember { mutableStateOf<String?>(null) }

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
                // 1) Magis primero: sus resultados se pintan en cuanto responde
                // el portal, sin esperar a MovieZone/Xtream/Archive del resto
                // de conectores NovaTV.
                val fast = withContext(Dispatchers.IO) { Novatv.searchMagis(cleanQuery) }
                if (novatvSubmittedQuery == cleanQuery && fast.isNotEmpty()) {
                    novatvResults = fast
                    novatvError = null
                }
                // 2) Resto de conectores NovaTV (en paralelo dentro del hub);
                // Magis sale de la caché de búsqueda y no se vuelve a pedir.
                val result = withContext(Dispatchers.IO) { Novatv.search(cleanQuery) }
                if (novatvSubmittedQuery == cleanQuery) {
                    novatvResults = result
                    novatvError = null
                }
            } catch (e: Throwable) {
                if (novatvSubmittedQuery == cleanQuery && novatvResults.isEmpty()) {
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
        selectedUnifiedKey = null
        // All providers start at once: searches are network-bound and Magis no
        // longer waits behind NSRPlay/Vimeus/Unlimplay (nor behind the other
        // NovaTV connectors, see submitNovatvSearch).
        submitNovatvSearch()
        submitNsrSearch()
        submitUnlimplaySearch()
        submitVimeusSearch()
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

    // ---------------------------------------------------------------------
    // Result flags and per-provider filtering. Computed before the detail
    // screens so the unified result menu stays live while sources arrive.
    // ---------------------------------------------------------------------
    val embedSourceIds = remember(enabledSources) {
        listOf("facilitoplay", "moviemaster", "tukiplay").filter { it in enabledSources }
    }
    val catalogProviderOn = "unlimplay" in enabledSources || embedSourceIds.isNotEmpty()

    val showNovatv = novatvOn && selectedFilter != "Canales" &&
        novatvSubmittedQuery.isNotBlank() &&
        novatvSubmittedQuery == query.trim()

    val showNsr = "nsr" in enabledSources && selectedFilter != "Canales" &&
        nsrSubmittedQuery.isNotBlank() &&
        nsrSubmittedQuery == query.trim()

    val showVimeus = "vimeus" in enabledSources && selectedFilter != "Canales" &&
        vimeusSubmittedQuery.isNotBlank() &&
        vimeusSubmittedQuery == query.trim()

    // Unlimplay, FacilitoPlay, MovieMaster and TukiPlay share the same TMDB
    // catalog search (unlimplayResults); the flag is true when any of them is
    // enabled in Ajustes.
    val showCatalog = catalogProviderOn && selectedFilter != "Canales" &&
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

    val catalogVisibleResults = remember(unlimplayResults, selectedFilter) {
        when (selectedFilter) {
            "Películas" -> unlimplayResults.filter { it.type == UnlimplayType.MOVIE }
            "Series" -> unlimplayResults.filter { it.type != UnlimplayType.MOVIE }
            else -> unlimplayResults
        }
    }

    val novatvVisibleResults = remember(novatvResults, selectedFilter) {
        when (selectedFilter) {
            "Películas" -> novatvResults.filter { !it.isSeriesLike }
            "Series" -> novatvResults.filter { it.isSeriesLike }
            else -> novatvResults
        }
    }

    // Magis: calienta en segundo plano las primeras portadas de los resultados
    // para que el carrusel no espere a la red al desplazarse.
    LaunchedEffect(novatvVisibleResults) {
        val urls = novatvVisibleResults.asSequence()
            .map { it.poster }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinct()
            .take(10)
            .toList()
        if (urls.isEmpty()) return@LaunchedEffect
        val loader = context.imageLoader
        for (url in urls) {
            loader.enqueue(
                ImageRequest.Builder(context.applicationContext)
                    .data(url)
                    .size(240, 340)
                    .build()
            )
        }
    }

    val iptvResults = remember(filteredItems) {
        IptvSeriesGrouping.mergeSearchResults(filteredItems)
    }

    val noLocal = iptvResults.isEmpty()
    val iptvReady = iptvSubmittedQuery.isNotBlank() && iptvSubmittedQuery == query.trim()

    // One single result per movie/series across all non-IPTV sources, with the
    // sources of each title in the order/favourites configured in Ajustes.
    val unifiedItems = remember(
        videoSources, enabledSources, showNsr, showVimeus, showCatalog, showNovatv,
        nsrVisibleResults, vimeusVisibleResults, catalogVisibleResults, novatvVisibleResults,
        watchedNsr, watchedVimeus, watchedUnlimplay
    ) {
        UnifiedSearch.build(
            videoSources = videoSources,
            enabledIds = enabledSources,
            nsrEnabled = "nsr" in enabledSources,
            nsrResults = if (showNsr) nsrVisibleResults else emptyList(),
            vimeusResults = if (showVimeus) vimeusVisibleResults else emptyList(),
            unlimplayResults = if (showCatalog) catalogVisibleResults else emptyList(),
            magisResults = if (showNovatv) novatvVisibleResults else emptyList(),
            watchedNsr = watchedNsr,
            watchedVimeus = watchedVimeus,
            watchedUnlimplay = watchedUnlimplay
        )
    }
    val anyProviderOn = showNsr || showVimeus || showCatalog || showNovatv
    val anyProviderLoading = (showNsr && nsrLoading) ||
        (showVimeus && vimeusLoading) ||
        (showCatalog && unlimplayLoading) ||
        (showNovatv && novatvLoading)
    val noProviders = !anyProviderOn || (unifiedItems.isEmpty() && !anyProviderLoading)

    // ---------------------------------------------------------------------
    // Detail screens (each one replaces the search UI while open)
    // ---------------------------------------------------------------------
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
            onBack = { selectedNovatv = null },
            unifiedLaunch = true
        )
        return
    }

    selectedNsr?.let { media ->
        NsrPlayDetailScreen(
            media = media,
            repository = nsrRepository,
            primaryColor = primaryColor,
            onPlayed = { repository.markNsrWatched(it) },
            onBack = { selectedNsr = null },
            unifiedLaunch = true
        )
        return
    }

    selectedVimeus?.let { media ->
        VimeusDetailScreen(
            media = media,
            repository = vimeusRepository,
            primaryColor = primaryColor,
            onPlayed = { repository.markVimeusWatched(it) },
            onBack = { selectedVimeus = null },
            unifiedLaunch = true
        )
        return
    }

    selectedEmbed?.let { (source, media) ->
        TmdbEmbedDetailScreen(
            source = source,
            media = media,
            repository = unlimplayRepository,
            primaryColor = primaryColor,
            onBack = { selectedEmbed = null },
            unifiedLaunch = true
        )
        return
    }

    selectedUnlimplay?.let { media ->
        UnlimplayDetailScreen(
            media = media,
            repository = unlimplayRepository,
            primaryColor = primaryColor,
            onPlayed = { repository.markUnlimplayWatched(it) },
            onBack = { selectedUnlimplay = null },
            unifiedLaunch = true
        )
        return
    }

    // Unified result menu: full-screen poster + source tiles at the bottom.
    // Movies start playing right away after picking a source; series show
    // that source's seasons/episodes list instead. Back from either one
    // (selected* = null) shows this menu again.
    val selectedUnified = selectedUnifiedKey?.let { key ->
        unifiedItems.firstOrNull { it.key == key }
    }
    if (selectedUnified != null) {
        UnifiedSearchDetailScreen(
            item = selectedUnified,
            primaryColor = primaryColor,
            onSelectSource = { source: UnifiedSource ->
                when (source.kind) {
                    UnifiedSourceKind.NSRPLAY -> selectedNsr = source.nsr
                    UnifiedSourceKind.VIMEUS -> selectedVimeus = source.vimeus
                    UnifiedSourceKind.UNLIMPLAY -> selectedUnlimplay = source.unlimplay
                    UnifiedSourceKind.EMBED -> {
                        val media = source.unlimplay
                        val embed = source.embed
                        if (media != null && embed != null) selectedEmbed = embed to media
                    }
                    UnifiedSourceKind.MAGIS -> selectedNovatv = source.magis
                }
            },
            onBack = { selectedUnifiedKey = null }
        )
        return
    }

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

    val unifiedPosterItems = remember(unifiedItems) {
        unifiedItems.map { item ->
            val first = item.sources.firstOrNull()
            SearchPosterItem(
                key = item.key,
                title = item.title,
                posterUrl = item.posterUrl,
                typeLabel = item.typeLabel,
                typeColor = contentTypeLabelColor(item.typeLabel),
                subtitle = item.subtitle,
                isWatched = item.isWatched,
                sourceLabel = if (item.sources.size > 1) {
                    "${item.sources.size} FUENTES"
                } else {
                    first?.label
                },
                sourceColor = first?.let { unifiedSourceColor(it) } ?: primaryColor
            )
        }
    }

    val providerErrors = buildList {
        if (showNsr) nsrError?.let { add(ProviderErrorUi("nsr", "NSRPlay", it) { submitNsrSearch() }) }
        if (showVimeus) vimeusError?.let { add(ProviderErrorUi("vimeus", "Vimeus", it) { submitVimeusSearch() }) }
        if (showCatalog) unlimplayError?.let {
            add(ProviderErrorUi("unlimplay", "Unlimplay y fuentes TMDB", it) { submitUnlimplaySearch() })
        }
        if (showNovatv) novatvError?.let { add(ProviderErrorUi("novatv", "Magis", it) { submitNovatvSearch() }) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF090E13))
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        if (isSearchBarVisible) {
            // Classic OutlinedTextField on purpose: the content search box is
            // excluded from the deferred-keyboard wrapper so the physical remote
            // can always select it with the D-pad.
            OutlinedTextField(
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
                    "Buscar películas, series y canales...",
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
                            contentDescription = "Buscar",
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
                .focusRequester(searchFieldFocusRequester)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        focusManager.clearFocus(force = true)
                        runCatching { filterFocusRequester.requestFocus() }
                        true
                    } else {
                        false
                    }
                }
                .testTag("iptv_search_input")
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
                    "Pulsa OK o la lupa para buscar en tus listas IPTV y en tus fuentes de video"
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
                        text = "Escribe y pulsa OK o la lupa para buscar en tus listas IPTV y en todas tus fuentes de video: los títulos repetidos se unen en una sola ficha con sus fuentes disponibles.",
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
        } else if (noLocal && noProviders) {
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
                        text = if (anyProviderOn) {
                            "No se encontraron coincidencias para \"$query\" en tus listas ni en las fuentes de video."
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
                                text = if (anyProviderOn) {
                                    "Reintentar búsqueda en proveedores"
                                } else {
                                    "Buscar también en las fuentes de video"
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

                // All non-IPTV sources are merged into one single result per
                // title. Opening it shows the full-screen poster menu with the
                // available sources as cover tiles at the bottom.
                if (unifiedPosterItems.isNotEmpty()) {
                    item(key = "unified_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(primaryColor)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "FUENTES",
                                    color = Color.Black,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (unifiedItems.size == 1) {
                                    "Películas y series · 1 resultado"
                                } else {
                                    "Películas y series · ${unifiedItems.size} resultados"
                                },
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    item(key = "unified_carousel") {
                        SearchPosterCarousel(
                            items = unifiedPosterItems,
                            accentColor = primaryColor,
                            posterScale = posterScale,
                            onOpen = { index ->
                                keyboard?.hide()
                                selectedUnifiedKey = unifiedItems[index].key
                            }
                        )
                    }
                }

                if (anyProviderLoading) {
                    item(key = "providers_loading") {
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
                                "Buscando en las fuentes de video...",
                                color = Color(0xFF8F9DAA),
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                providerErrors.forEach { error ->
                    item(key = "provider_error_${error.id}") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Text(
                                text = error.message,
                                color = Color(0xFFFF8A96),
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = error.onRetry) {
                                Text("Reintentar", color = primaryColor, fontSize = 10.sp)
                            }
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

private data class ProviderErrorUi(
    val id: String,
    val label: String,
    val error: String,
    val onRetry: () -> Unit
) {
    val message: String
        get() = "$label: $error"
}
