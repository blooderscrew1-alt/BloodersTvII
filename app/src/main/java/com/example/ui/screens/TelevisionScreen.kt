package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.model.StreamCandidate
import com.example.data.novatv.Novatv
import com.example.data.novatv.NovatvChannel
import com.example.data.novatv.NovatvLiveFavorites
import com.example.data.novatv.NovatvLiveSubcategory
import com.example.data.player.SmartPlayerManager
import com.example.data.repository.IptvRepository
import com.example.ui.components.ParentalPinDialog
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.rememberSizedImageRequest
import com.example.webplayer.EmbedPreviewView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TelevisionScreen(
    repository: IptvRepository,
    playerManager: SmartPlayerManager,
    onEnterFullscreen: (PlaylistItem) -> Unit,
    onNavigateToPlaylists: (() -> Unit)? = null,
    primaryColor: Color = Color(0xFFCCFF00),
    modifier: Modifier = Modifier
) {
    val allItems by repository.visibleItems.collectAsState()
    val isContentLoaded by repository.isContentLoaded.collectAsState()
    val favorites by repository.favorites.collectAsState()
    val lockedCategories by repository.lockedCategories.collectAsState()
    val parentalPin by repository.parentalPin.collectAsState()

    // Available categories in live TV
    val liveItems = remember(allItems) {
        allItems.filter { it.type == ItemType.LIVE && !it.isHidden }
    }
    val playlists by repository.playlists.collectAsState()

    // NovaTV live TV (Magis, TvPlus, TV Mundial, Addons, Xtream/M3U propios).
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val videoSources by repository.videoSources.collectAsState()
    val novatvStore = remember { Novatv.config(context.applicationContext) }
    val novatvVersion by novatvStore.version.collectAsState()
    val novatvTvOn = remember(novatvVersion, videoSources) {
        videoSources.any { it.id == "novatv" && it.enabled } && novatvStore.isTvEnabled()
    }
    val novaCategories = remember(novatvTvOn, novatvVersion) {
        if (!novatvTvOn) emptyList() else try {
            Novatv.liveCategories()
        } catch (_: Throwable) {
            emptyList()
        }
    }
    var novaChannels by remember { mutableStateOf<List<PlaylistItem>>(emptyList()) }
    val novaRawById = remember { mutableStateMapOf<String, NovatvChannel>() }
    val novaFavStore = remember(context) {
        NovatvLiveFavorites.get(context.applicationContext)
    }
    val novaFavs by novaFavStore.favorites.collectAsState()
    val novaFavoriteItems = remember(novaFavs) {
        novaFavs.map { fav ->
            val ch = fav.channel
            PlaylistItem(
                id = fav.itemId,
                name = ch.name,
                streamUrl = "",
                logoUrl = ch.logo.takeIf { it.isNotBlank() },
                category = fav.category.ifBlank { "Magis" },
                type = ItemType.LIVE,
                overview = listOfNotNull(
                    ch.group.takeIf { it.isNotBlank() },
                    ch.source.takeIf { it.isNotBlank() }
                ).joinToString(" \u00b7 ").ifBlank { fav.category.ifBlank { "Magis" } },
                sourceId = "novatv"
            )
        }
    }
    LaunchedEffect(novaFavs) {
        novaFavs.forEach { fav -> novaRawById[fav.itemId] = fav.channel }
    }
    var novaSubcategories by remember { mutableStateOf<List<NovatvLiveSubcategory>>(emptyList()) }
    var novaLoading by remember { mutableStateOf(false) }
    var novaError by remember { mutableStateOf<String?>(null) }
    var novaOffset by remember { mutableStateOf(0) }
    var novaHasMore by remember { mutableStateOf(false) }

    if (!isContentLoaded) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF090E13)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = primaryColor, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.height(12.dp))
                Text("Cargando canales...", color = Color(0xFF8F9DAA), fontSize = 12.sp)
            }
        }
        return
    }

    if (liveItems.isEmpty() && novaCategories.isEmpty()) {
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
                    text = "No hay canales de televisión",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Aún no tienes canales sincronizados. Agrega una lista M3U o Xtream Codes en la sección 'Listas' para comenzar a ver televisión en vivo.",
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

    // Fila 1: fuentes de TV. Primero las fuentes NovaTV (Magis, TvPlus, TV
    // Mundial, Addons, Xtream/M3U propios) y luego cada lista IPTV guardada
    // por el usuario, usando el nombre de la lista.
    val tvSources = remember(liveItems, playlists, novaCategories) {
        val out = ArrayList<TvSourceRow>()
        // Primera tarjeta: canales favoritos marcados en las listas IPTV.
        out.add(TvSourceRow(id = "favorites", name = "Favoritos", favorites = true))
        novaCategories.forEach { out.add(TvSourceRow(id = "nova:$it", name = it, nova = it)) }
        val known = playlists.associateBy { it.id }
        val bySource = liveItems.groupBy { it.sourceId }
        val orderedIds = ArrayList<String>()
        for (p in playlists) {
            if (!p.isHidden && bySource.containsKey(p.id)) orderedIds.add(p.id)
        }
        for (sid in bySource.keys) {
            if (!known.containsKey(sid)) orderedIds.add(sid)
        }
        for (sid in orderedIds) {
            val rawName = known[sid]?.name?.trim().orEmpty()
            val name = rawName.ifEmpty {
                when (sid) {
                    "default", "user", "" -> "Lista IPTV"
                    else -> sid
                }
            }
            out.add(TvSourceRow(id = "pl:$sid", name = name, playlistId = sid))
        }
        out
    }

    var selectedSourceId by remember { mutableStateOf("") }
    val selectedSource = tvSources.firstOrNull { it.id == selectedSourceId }
        ?: tvSources.firstOrNull { !it.favorites }
        ?: tvSources.firstOrNull()
    val activeSourceId = selectedSource?.id.orEmpty()
    val isNovaSource = selectedSource?.nova != null
    val isFavoritesSource = selectedSource?.favorites == true

    // Fila 2: categoría/subcategoría activa dentro de la fuente seleccionada.
    var selectedSubId by remember { mutableStateOf("") }
    var selectedChannel by remember { mutableStateOf<PlaylistItem?>(null) }
    var showPinDialogForCategory by remember { mutableStateOf<String?>(null) }
    var unlockedCategories by remember { mutableStateOf(setOf<String>()) }
    var restoredLastChannel by remember { mutableStateOf(false) }

    val legacySourceItems = remember(
        liveItems, activeSourceId, tvSources, favorites, isFavoritesSource,
        novaFavoriteItems
    ) {
        val src = tvSources.firstOrNull { it.id == activeSourceId } ?: return@remember emptyList()
        if (src.favorites) {
            // Favoritos de las listas IPTV + favoritos de Magis/TvPlus/TV Mundial/etc.
            liveItems.filter { favorites.contains(it.id) } +
                novaFavoriteItems.filter { favorites.contains(it.id) }
        } else {
            val pid = src.playlistId ?: return@remember emptyList()
            liveItems.filter { it.sourceId == pid }
        }
    }
    val legacyCategories = remember(legacySourceItems) {
        legacySourceItems.map { it.category }.distinct()
    }
    val categoryOptions: List<TvCategoryOption> = if (isNovaSource) {
        novaSubcategories.map { TvCategoryOption(it.id, it.name) }
    } else if (isFavoritesSource) {
        // "Todos" (id vacío) muestra todos los favoritos; el resto filtra por categoría.
        if (legacyCategories.isEmpty()) emptyList()
        else listOf(TvCategoryOption("", "Todos")) + legacyCategories.map { TvCategoryOption(it, it) }
    } else {
        legacyCategories.map { TvCategoryOption(it, it) }
    }

    // HTML iframe entries (M3U embeds) have no HLS stream for ExoPlayer.
    // Selecting one stops the native player and shows the muted web preview
    // in the mini player; the fullscreen WebView player only opens when the
    // preview (or the "Expandir" button) is pressed.
    fun playChannel(item: PlaylistItem) {
        if (item.embedPlaybackUrl != null) {
            playerManager.stop()
        } else if (item.streamUrl.isNotBlank()) {
            playerManager.playStream(
                url = item.streamUrl,
                isLive = true,
                title = item.name,
                headers = item.headers,
                backups = item.backupStreams,
                category = item.category
            )
        }
    }

    // Canales de la fuente + categoría seleccionadas.
    val currentChannels = remember(
        liveItems, novaChannels, activeSourceId, selectedSubId,
        isNovaSource, isFavoritesSource, legacySourceItems
    ) {
        when {
            isNovaSource -> novaChannels
            isFavoritesSource && selectedSubId.isEmpty() -> legacySourceItems
            selectedSubId.isEmpty() -> emptyList()
            else -> legacySourceItems.filter { it.category.equals(selectedSubId, ignoreCase = true) }
        }
    }

    fun loadNovaChannels(sourceName: String, append: Boolean, subId: String = selectedSubId) {
        val base = sourceName
        val sub = subId
        val sourceKey = activeSourceId
        val offset = if (append) novaOffset else 0
        novaLoading = true
        if (!append) novaError = null
        scope.launch {
            try {
                val pair = withContext(Dispatchers.IO) {
                    Novatv.liveChannels(base, offset = offset, limit = 60, subcategoryId = sub)
                }
                if (activeSourceId == sourceKey && selectedSubId == sub) {
                    val list = pair.first
                    val mapped = list.mapIndexed { index, ch ->
                        val rawId = ch.id.ifEmpty { ch.name + "_" + (offset + index) }
                        val id = "novatv:$base:$sub:$rawId"
                        novaRawById[id] = ch
                        PlaylistItem(
                            id = id,
                            name = ch.name,
                            streamUrl = "",
                            logoUrl = ch.logo.takeIf { it.isNotBlank() },
                            category = base,
                            type = ItemType.LIVE,
                            overview = listOfNotNull(
                                ch.group.takeIf { it.isNotBlank() },
                                ch.source.takeIf { it.isNotBlank() }
                            ).joinToString(" \u00b7 ").ifBlank { base },
                            sourceId = "novatv"
                        )
                    }
                    novaChannels = if (append) novaChannels + mapped else mapped
                    novaOffset = offset + list.size
                    novaHasMore = pair.second
                    novaError = null
                }
            } catch (e: Throwable) {
                if (activeSourceId == sourceKey && selectedSubId == sub) {
                    novaError = e.message?.takeIf { it.isNotBlank() }
                        ?: "No se pudieron cargar los canales."
                    if (!append) novaChannels = emptyList()
                }
            } finally {
                if (activeSourceId == sourceKey && selectedSubId == sub) novaLoading = false
            }
        }
    }

    fun applySubcategory(id: String) {
        selectedSubId = id
        val src = tvSources.firstOrNull { it.id == activeSourceId } ?: return
        val nova = src.nova ?: return
        novaChannels = emptyList()
        novaOffset = 0
        novaHasMore = false
        novaError = null
        loadNovaChannels(nova, append = false, subId = id)
    }

    fun selectTvSource(source: TvSourceRow) {
        if (activeSourceId == source.id) return
        selectedSourceId = source.id
        selectedSubId = ""
    }

    fun selectSubcategory(option: TvCategoryOption) {
        if (selectedSubId == option.id) return
        val isLocked = !isNovaSource && lockedCategories.contains(option.id) &&
            !unlockedCategories.contains(option.id)
        if (isLocked) showPinDialogForCategory = option.id else applySubcategory(option.id)
    }

    fun toggleFavoriteChannel(channel: PlaylistItem) {
        val willBeFavorite = !favorites.contains(channel.id)
        repository.toggleFavorite(channel.id)
        if (channel.sourceId == "novatv") {
            if (willBeFavorite) {
                val raw = novaRawById[channel.id]
                    ?: novaFavs.firstOrNull { it.itemId == channel.id }?.channel
                    ?: return
                novaFavStore.add(
                    itemId = channel.id,
                    category = channel.category.ifBlank { "Magis" },
                    channel = raw
                )
            } else {
                novaFavStore.remove(channel.id)
            }
        }
    }

    fun selectAndPlay(channel: PlaylistItem) {
        if (channel.sourceId == "novatv") {
            // Already resolved and playing: don't restart the same channel.
            if (selectedChannel?.id == channel.id && !selectedChannel?.streamUrl.isNullOrBlank()) return
            if (selectedChannel?.id != channel.id) playerManager.stop()
            selectedChannel = channel
            val raw = novaRawById[channel.id]
                ?: novaFavs.firstOrNull { it.itemId == channel.id }?.channel
                ?: return
            scope.launch {
                try {
                    val stream = withContext(Dispatchers.IO) { Novatv.resolveLive(raw) }
                    if (selectedChannel?.id == channel.id) {
                        val resolved = channel.copy(
                            streamUrl = stream.url,
                            headers = stream.headers,
                            backupStreams = stream.backups.map { StreamCandidate(it.url, it.headers) },
                            overview = channel.overview
                        )
                        selectedChannel = resolved
                        novaError = null
                        playChannel(resolved)
                    }
                } catch (e: Throwable) {
                    if (selectedChannel?.id == channel.id) {
                        novaError = e.message?.takeIf { it.isNotBlank() }
                            ?: "No se pudo abrir el canal."
                    }
                }
            }
            return
        }
        selectedChannel = channel
        playChannel(channel)
        repository.rememberTvChannel(channel, selectedSubId)
    }

    // Al cambiar de fuente: si es NovaTV se cargan sus subcategorías y los
    // canales de la primera; si es una lista IPTV, se elige su primera categoría.
    LaunchedEffect(activeSourceId, tvSources) {
        val sourceKey = activeSourceId
        val src = tvSources.firstOrNull { it.id == sourceKey } ?: return@LaunchedEffect
        val nova = src.nova
        if (nova != null) {
            novaChannels = emptyList()
            novaOffset = 0
            novaHasMore = false
            novaError = null
            novaSubcategories = emptyList()
            novaLoading = true
            val subs = try {
                withContext(Dispatchers.IO) { Novatv.liveSubcategories(nova) }
            } catch (_: Throwable) {
                emptyList()
            }
            if (activeSourceId != sourceKey) return@LaunchedEffect
            novaSubcategories = subs
            val firstSub = subs.firstOrNull()?.id ?: ""
            selectedSubId = firstSub
            loadNovaChannels(nova, append = false, subId = firstSub)
        } else {
            novaChannels = emptyList()
            novaSubcategories = emptyList()
            novaLoading = false
            novaError = null
            novaHasMore = false
            novaOffset = 0
            if (src.favorites) {
                // "Todos" al entrar a Favoritos.
                selectedSubId = ""
            } else {
                val cats = liveItems.filter { it.sourceId == src.playlistId }.map { it.category }.distinct()
                if (selectedSubId.isEmpty() || cats.none { it.equals(selectedSubId, ignoreCase = true) }) {
                    selectedSubId = cats.firstOrNull().orEmpty()
                }
            }
        }
    }

    // Restore the last live channel before the generic "first channel" fallback.
    LaunchedEffect(liveItems, tvSources) {
        if (restoredLastChannel) return@LaunchedEffect
        val saved = repository.lastTvChannelId?.let { id ->
            liveItems.firstOrNull { it.id == id }
        }
        if (saved != null) {
            selectedChannel = saved
            tvSources.firstOrNull { it.playlistId == saved.sourceId }?.let { src ->
                selectedSourceId = src.id
                if (saved.category.isNotBlank()) selectedSubId = saved.category
            }
            // Web embeds now preview muted inside the mini player, so
            // restoring one does not launch the fullscreen player at start.
            if (saved.embedPlaybackUrl == null) {
                playerManager.playStream(
                    url = saved.streamUrl,
                    isLive = true,
                    title = saved.name,
                    headers = saved.headers,
                    backups = saved.backupStreams,
                    category = saved.category
                )
            } else {
                playerManager.stop()
            }
        }
        restoredLastChannel = true
    }

    // Auto select first channel only when there is no remembered channel.
    LaunchedEffect(currentChannels, restoredLastChannel) {
        if (!restoredLastChannel) return@LaunchedEffect
        if (selectedChannel == null) {
            val first = currentChannels.firstOrNull()
            if (first != null) {
                selectedChannel = first
                // Preselect only: the embed is previewed muted in the mini
                // player instead of launching the WebView player when the TV
                // tab opens.
                if (first.sourceId == "novatv") {
                    // NovaTV channels resolve their signed URL on demand.
                    selectAndPlay(first)
                } else if (first.embedPlaybackUrl == null && first.streamUrl.isNotBlank()) {
                    playerManager.playStream(
                        url = first.streamUrl,
                        isLive = true,
                        title = first.name,
                        headers = first.headers,
                        backups = first.backupStreams,
                        category = first.category
                    )
                } else if (first.embedPlaybackUrl != null) {
                    playerManager.stop()
                }
                repository.rememberTvChannel(first, selectedSubId)
            }
        }
    }

    // Parental PIN Dialog
    showPinDialogForCategory?.let { cat ->
        ParentalPinDialog(
            correctPin = parentalPin,
            title = "Categoría Protegida ($cat)",
            onSuccess = {
                unlockedCategories = unlockedCategories + cat
                applySubcategory(cat)
                showPinDialogForCategory = null
            },
            onDismiss = {
                showPinDialogForCategory = null
            },
            primaryColor = primaryColor
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF090E13))
            .padding(8.dp)
    ) {
        val isPortrait = maxWidth < 650.dp

        if (isPortrait) {
            // PORTRAIT (Vertical) MODE: Stacked Layout (Player on top, Categories middle, Channels bottom)
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Live Player (16:9)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black)
                        .clickable { selectedChannel?.let { onEnterFullscreen(it) } }
                ) {
                    val previewChannel = selectedChannel
                    val previewEmbedUrl = previewChannel?.embedPlaybackUrl
                    if (previewChannel != null && previewEmbedUrl != null) {
                        EmbedPreviewView(
                            url = previewEmbedUrl,
                            primaryColor = primaryColor,
                            modifier = Modifier.fillMaxSize(),
                            onOpen = { onEnterFullscreen(previewChannel) }
                        )
                    } else {
                        VideoPlayerView(playerManager = playerManager, modifier = Modifier.fillMaxSize())
                    }

                    // Live indicator
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xDDFB163B))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(text = "• EN VIVO", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }

                    // Fullscreen hint button
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x99000000))
                            .clickable { selectedChannel?.let { onEnterFullscreen(it) } }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Fullscreen, contentDescription = null, tint = primaryColor, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Expandir", color = Color.White, fontSize = 10.sp)
                        }
                    }
                }

                // Channel Info Bar underneath Player
                selectedChannel?.let { ch ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = ch.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(text = ch.overview ?: ch.category, color = Color(0xFF8F9DAA), fontSize = 10.sp, maxLines = 1)
                        }

                        val isFav = favorites.contains(ch.id)
                        IconButton(onClick = { toggleFavoriteChannel(ch) }) {
                            Icon(
                                imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Favorito",
                                tint = if (isFav) Color(0xFFFF334B) else Color(0xFF90A1B2)
                            )
                        }
                    }
                }

                // Fila 1: fuentes de TV (Magis, TvPlus, TV Mundial, listas IPTV...)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    items(tvSources, key = { it.id }) { source ->
                        CategoryPill(
                            category = source.name,
                            isSelected = activeSourceId == source.id,
                            isLocked = false,
                            primaryColor = primaryColor,
                            onClick = { selectTvSource(source) }
                        )
                    }
                }

                // Fila 2: categorías dentro de la fuente seleccionada
                if (categoryOptions.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        items(categoryOptions, key = { it.id }) { option ->
                            CategoryPill(
                                category = option.name,
                                isSelected = selectedSubId == option.id,
                                isLocked = !isNovaSource && lockedCategories.contains(option.id) && !unlockedCategories.contains(option.id),
                                primaryColor = primaryColor,
                                onClick = { selectSubcategory(option) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Full-width Channels List (Vertically scrollable)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color(0xFF0C131A), RoundedCornerShape(8.dp))
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isNovaSource) {
                        if (novaLoading && novaChannels.isEmpty()) {
                            item(key = "nova_loading") {
                                NovaChannelNotice(
                                    message = "Cargando canales...",
                                    primaryColor = primaryColor,
                                    loading = true
                                )
                            }
                        } else if (novaError != null && novaChannels.isEmpty()) {
                            item(key = "nova_error") {
                                NovaChannelNotice(
                                    message = novaError.orEmpty(),
                                    primaryColor = primaryColor,
                                    actionLabel = "Reintentar",
                                    onAction = { loadNovaChannels(selectedSource?.nova.orEmpty(), append = false) }
                                )
                            }
                        } else if (novaError != null) {
                            item(key = "nova_error_inline") {
                                NovaChannelNotice(
                                    message = novaError.orEmpty(),
                                    primaryColor = primaryColor
                                )
                            }
                        }
                    }
                    if (isFavoritesSource && currentChannels.isEmpty()) {
                        item(key = "favorites_empty") {
                            NovaChannelNotice(
                                message = "A\u00fan no tienes canales favoritos. Pulsa el coraz\u00f3n en un canal de tus listas.",
                                primaryColor = primaryColor
                            )
                        }
                    }
                    itemsIndexed(currentChannels, key = { _, channel -> channel.id }) { index, channel ->
                        ChannelItemRow(
                            channel = channel,
                            index = index,
                            isSelected = selectedChannel?.id == channel.id,
                            isFavorite = favorites.contains(channel.id),
                            primaryColor = primaryColor,
                            onClick = { selectAndPlay(channel) }
                        )
                    }
                    if (isNovaSource && novaHasMore) {
                        item(key = "nova_more") {
                            NovaChannelNotice(
                                message = if (novaLoading) "Cargando m\u00e1s canales..." else "Cargar m\u00e1s canales",
                                primaryColor = primaryColor,
                                loading = novaLoading,
                                actionLabel = if (novaLoading) null else "Cargar m\u00e1s",
                                onAction = { loadNovaChannels(selectedSource?.nova.orEmpty(), append = true) }
                            )
                        }
                    }
                }
            }
        } else {
            // LANDSCAPE / TV BOX MODE: Side-by-Side Split Layout (Screenshot 3)
            Column(modifier = Modifier.fillMaxSize()) {
                // Fila 1: fuentes de TV. Fila 2: categorías de la fuente.
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Fuentes",
                            color = primaryColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(96.dp)
                        )

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(end = 16.dp)
                        ) {
                            items(tvSources, key = { it.id }) { source ->
                                CategoryPill(
                                    category = source.name,
                                    isSelected = activeSourceId == source.id,
                                    isLocked = false,
                                    primaryColor = primaryColor,
                                    onClick = { selectTvSource(source) }
                                )
                            }
                        }
                    }

                    if (categoryOptions.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Text(
                                text = "Categorías",
                                color = primaryColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(96.dp)
                            )

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(end = 16.dp)
                            ) {
                                items(categoryOptions, key = { it.id }) { option ->
                                    CategoryPill(
                                        category = option.name,
                                        isSelected = selectedSubId == option.id,
                                        isLocked = !isNovaSource && lockedCategories.contains(option.id) && !unlockedCategories.contains(option.id),
                                        primaryColor = primaryColor,
                                        onClick = { selectSubcategory(option) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Split: Left Channels List, Right Video Preview & Info
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Left Column Channels
                    Box(
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight()
                            .background(Color(0xFF0C131A), RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0xFF192531), RoundedCornerShape(10.dp))
                    ) {
                        if (currentChannels.isEmpty() && isNovaSource && (novaLoading || novaError != null)) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                NovaChannelNotice(
                                    message = if (novaLoading) "Cargando canales..." else novaError.orEmpty(),
                                    primaryColor = primaryColor,
                                    loading = novaLoading,
                                    actionLabel = if (!novaLoading && novaError != null) "Reintentar" else null,
                                    onAction = { loadNovaChannels(selectedSource?.nova.orEmpty(), append = false) }
                                )
                            }
                        } else if (currentChannels.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (isFavoritesSource) {
                                        "A\u00fan no tienes canales favoritos. Pulsa el coraz\u00f3n en un canal de tus listas."
                                    } else {
                                        "No hay canales en esta categor\u00eda"
                                    },
                                    color = Color(0xFF7F8F9F), fontSize = 12.sp
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                itemsIndexed(currentChannels, key = { _, channel -> channel.id }) { index, channel ->
                                    ChannelItemRow(
                                        channel = channel,
                                        index = index,
                                        isSelected = selectedChannel?.id == channel.id,
                                        isFavorite = favorites.contains(channel.id),
                                        primaryColor = primaryColor,
                                        onClick = { selectAndPlay(channel) }
                                    )
                                }
                                if (isNovaSource && novaError != null) {
                                    item(key = "nova_error_land") {
                                        NovaChannelNotice(
                                            message = novaError.orEmpty(),
                                            primaryColor = primaryColor
                                        )
                                    }
                                }
                                if (isNovaSource && novaHasMore) {
                                    item(key = "nova_more_land") {
                                        NovaChannelNotice(
                                            message = if (novaLoading) "Cargando m\u00e1s canales..." else "Cargar m\u00e1s canales",
                                            primaryColor = primaryColor,
                                            loading = novaLoading,
                                            actionLabel = if (novaLoading) null else "Cargar m\u00e1s",
                                            onAction = { loadNovaChannels(selectedSource?.nova.orEmpty(), append = true) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Right Column Video Preview & Info Bar
                    Column(
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                                .border(1.5.dp, Color(0xFF1F2E3D), RoundedCornerShape(12.dp))
                                .clickable { selectedChannel?.let { onEnterFullscreen(it) } }
                        ) {
                            val previewChannel = selectedChannel
                            val previewEmbedUrl = previewChannel?.embedPlaybackUrl
                            if (previewChannel != null && previewEmbedUrl != null) {
                                EmbedPreviewView(
                                    url = previewEmbedUrl,
                                    primaryColor = primaryColor,
                                    modifier = Modifier.fillMaxSize(),
                                    onOpen = { onEnterFullscreen(previewChannel) }
                                )
                            } else {
                                VideoPlayerView(playerManager = playerManager, modifier = Modifier.fillMaxSize())
                            }

                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x99000000))
                                    .clickable { selectedChannel?.let { onEnterFullscreen(it) } }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Fullscreen, contentDescription = null, tint = primaryColor, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Pantalla Completa", color = Color.White, fontSize = 10.sp)
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(12.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xDDFB163B))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(text = "• EN VIVO", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        selectedChannel?.let { ch ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0F1722))
                                    .border(1.dp, Color(0xFF1A2735), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF182635)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Tv, contentDescription = null, tint = primaryColor, modifier = Modifier.size(18.dp))
                                    }

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Column {
                                        Text(text = ch.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Text(text = ch.overview ?: "Transmisión en directo", color = Color(0xFF7F8F9F), fontSize = 11.sp, maxLines = 1)
                                    }
                                }

                                val isFav = favorites.contains(ch.id)
                                IconButton(onClick = { toggleFavoriteChannel(ch) }) {
                                    Icon(
                                        imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = "Favorito",
                                        tint = if (isFav) Color(0xFFFF334B) else Color(0xFF90A1B2),
                                        modifier = Modifier.size(20.dp)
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

/** Aviso de carga / error / "cargar más" para las listas de canales NovaTV. */
@Composable
private fun NovaChannelNotice(
    message: String,
    primaryColor: Color,
    loading: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = primaryColor,
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = message,
            color = Color(0xFF8F9DAA),
            fontSize = 11.sp,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(onClick = onAction) {
                Text(actionLabel, color = primaryColor, fontSize = 11.sp)
            }
        }
    }
}

private data class TvSourceRow(
    val id: String,
    val name: String,
    val nova: String? = null,
    val playlistId: String? = null,
    val favorites: Boolean = false
)

private data class TvCategoryOption(
    val id: String,
    val name: String
)

@Composable
private fun CategoryPill(
    category: String,
    isSelected: Boolean,
    isLocked: Boolean,
    primaryColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    isSelected -> primaryColor
                    isFocused -> Color(0xFF1E2D3B)
                    else -> Color(0xFF131D26)
                }
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) primaryColor else Color(0xFF1E2C38),
                shape = RoundedCornerShape(6.dp)
            )
            .focusable(interactionSource = interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isLocked) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = if (isSelected) Color.Black else Color(0xFFFF5252), modifier = Modifier.size(12.dp))
            }
            Text(
                text = category,
                color = if (isSelected) Color.Black else Color.White,
                fontSize = 12.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ChannelItemRow(
    channel: PlaylistItem,
    index: Int,
    isSelected: Boolean,
    isFavorite: Boolean,
    primaryColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.02f else 1.0f,
        animationSpec = tween(120),
        label = "ch_scale"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    isSelected -> primaryColor
                    isFocused -> Color(0xFF192735)
                    else -> Color(0xFF101922)
                }
            )
            .border(
                width = if (isFocused && !isSelected) 2.dp else 0.dp,
                color = if (isFocused && !isSelected) primaryColor else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .focusable(interactionSource = interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(if (isSelected) Color(0xFF111A04) else Color(0xFF1B2835))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = (channel.channelNumber ?: (index + 1)).toString(),
                color = if (isSelected) primaryColor else Color(0xFF9FB2C4),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (isSelected) Color(0x33000000) else Color(0xFF1B2734)),
            contentAlignment = Alignment.Center
        ) {
            if (!channel.logoUrl.isNullOrBlank()) {
                val logoRequest = rememberSizedImageRequest(channel.logoUrl, 24.dp, 24.dp)
                AsyncImage(model = logoRequest, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(24.dp))
            } else {
                Icon(Icons.Default.Tv, contentDescription = null, tint = if (isSelected) Color.Black else primaryColor, modifier = Modifier.size(16.dp))
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                color = if (isSelected) Color.Black else Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            channel.overview?.let { desc ->
                Text(
                    text = desc,
                    color = if (isSelected) Color(0xFF333333) else Color(0xFF7E8E9F),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isFavorite) {
            Icon(Icons.Default.Favorite, contentDescription = null, tint = if (isSelected) Color.Red else Color(0xFFFF4081), modifier = Modifier.size(14.dp))
        }
    }
}
