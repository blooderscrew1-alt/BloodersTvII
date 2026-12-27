package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.ItemType
import com.example.data.model.PlaylistItem
import com.example.data.model.StreamCandidate
import com.example.data.novatv.Novatv
import com.example.data.novatv.NovatvCard
import com.example.data.novatv.NovatvDetail
import com.example.data.novatv.NovatvEpisode
import com.example.data.webepisodes.WebEpisodeWatchStore
import com.example.ui.components.NovatvBadgeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Detalle de un título Magis: sinopsis, selector de temporada y lista de
 * episodios. Al pulsar reproducir resuelve el stream con los conectores y
 * entrega un [PlaylistItem] listo para el reproductor (con sus cabeceras).
 */
@Composable
fun NovatvDetailScreen(
    card: NovatvCard,
    primaryColor: Color,
    onPlay: (PlaylistItem) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    unifiedLaunch: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val watchedWebEpisodes by WebEpisodeWatchStore.watched.collectAsState()
    var detail by remember(card.id) { mutableStateOf<NovatvDetail?>(null) }
    var loadingDetail by remember(card.id) { mutableStateOf(true) }
    var detailError by remember(card.id) { mutableStateOf<String?>(null) }
    var selectedSeason by remember(card.id) { mutableStateOf(1) }
    var episodes by remember(card.id) { mutableStateOf<List<NovatvEpisode>>(emptyList()) }
    var loadingEpisodes by remember(card.id) { mutableStateOf(false) }
    var resolving by remember(card.id) { mutableStateOf(false) }
    var playError by remember(card.id) { mutableStateOf<String?>(null) }

    BackHandler(onBack = onBack)

    LaunchedEffect(card.id) {
        loadingDetail = true
        detailError = null
        try {
            val loaded = withContext(Dispatchers.IO) { Novatv.detail(card) }
            detail = loaded
            episodes = loaded.episodes
            val firstSeason = loaded.seasons.firstOrNull() ?: 1
            selectedSeason = firstSeason
        } catch (e: Throwable) {
            detail = null
            detailError = e.message?.takeIf { it.isNotBlank() }
                ?: "No se pudo cargar el detalle de Magis."
        } finally {
            loadingDetail = false
        }
    }

    val currentCard = detail?.item ?: card
    val seasons = detail?.seasons ?: emptyList()
    val seriesLike = currentCard.isSeriesLike || episodes.isNotEmpty()

    fun startPlay(episode: NovatvEpisode?, onLaunched: (() -> Unit)? = null) {
        if (resolving) return
        resolving = true
        playError = null
        scope.launch {
            try {
                val stream = withContext(Dispatchers.IO) {
                    Novatv.resolvePlay(
                        card = currentCard,
                        episode = episode,
                        season = episode?.season ?: selectedSeason,
                        episodeNumber = episode?.episode ?: 1
                    )
                }
                val type = if (seriesLike) ItemType.SERIES else ItemType.MOVIE
                val displayTitle = if (episode != null) {
                    stream.title.ifBlank { "${currentCard.title} ${episode.label}" }
                } else {
                    stream.title.ifBlank { currentCard.title }
                }
                onPlay(
                    PlaylistItem(
                        id = "novatv:" + currentCard.id + (episode?.let { ":s${it.season}e${it.episode}" } ?: ""),
                        name = displayTitle,
                        streamUrl = stream.url,
                        logoUrl = currentCard.poster.takeIf { it.isNotBlank() },
                        category = "Magis",
                        type = type,
                        overview = currentCard.overview.takeIf { it.isNotBlank() },
                        sourceId = "novatv",
                        headers = stream.headers,
                        backupStreams = stream.backups.map { StreamCandidate(it.url, it.headers) }
                    )
                )
                onLaunched?.invoke()
            } catch (e: Throwable) {
                playError = e.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo reproducir este título de Magis."
            } finally {
                resolving = false
            }
        }
    }

    fun selectSeason(season: Int) {
        if (season == selectedSeason) return
        selectedSeason = season
        loadingEpisodes = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { Novatv.episodes(currentCard, season) }
                if (selectedSeason == season) episodes = list
            } catch (_: Throwable) {
                if (selectedSeason == season) episodes = emptyList()
            } finally {
                if (selectedSeason == season) loadingEpisodes = false
            }
        }
    }

    // From the unified search a movie starts playing as soon as its stream is
    // resolved; a series only shows the season/episode list.
    var autoStarted by remember(card.id) { mutableStateOf(false) }
    LaunchedEffect(detail, unifiedLaunch) {
        if (unifiedLaunch && detail != null && !seriesLike && !autoStarted) {
            autoStarted = true
            startPlay(null) { onBack() }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF090E13)),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Volver",
                        tint = Color.White
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = currentCard.title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (unifiedLaunch && !seriesLike) {
            item(key = "unified_opening") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = primaryColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (resolving) "Resolviendo..." else "Abriendo reproductor...",
                        color = Color(0xFF8F9DAA),
                        fontSize = 11.sp
                    )
                }
            }
        }

        if (!unifiedLaunch) item(key = "info") {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    modifier = Modifier
                        .width(118.dp)
                        .height(170.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF101923))
                        .border(1.dp, Color(0xFF1B2836), RoundedCornerShape(10.dp))
                ) {
                    if (currentCard.poster.isNotBlank()) {
                        AsyncImage(
                            model = currentCard.poster,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BadgeChip("MAGIS", NovatvBadgeColor)
                        BadgeChip(
                            text = currentCard.kindLabel.uppercase(),
                            color = Color(0xFF00E5FF)
                        )
                        if (currentCard.sourceName.isNotBlank()) {
                            BadgeChip(text = currentCard.sourceName.uppercase(), color = Color(0xFF9FB2C4))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    val meta = listOfNotNull(
                        currentCard.year.takeIf { it.isNotBlank() },
                        currentCard.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(text = meta, color = Color(0xFFB8C6D3), fontSize = 12.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Text(
                        text = currentCard.overview.ifBlank { "Sin sinopsis disponible." },
                        color = Color(0xFF8F9DAA),
                        fontSize = 11.sp,
                        maxLines = 7,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (!seriesLike) {
                        Button(
                            onClick = { startPlay(null) },
                            enabled = !resolving,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryColor,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (resolving) {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (resolving) "Resolviendo..." else "Reproducir",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        loadingDetail?.let { loading ->
            if (loading) {
                item(key = "loading_detail") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = primaryColor,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Cargando detalle...",
                            color = Color(0xFF8F9DAA),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        detailError?.let { message ->
            item(key = "detail_error") {
                Text(text = message, color = Color(0xFFFF8A96), fontSize = 11.sp)
            }
        }

        playError?.let { message ->
            item(key = "play_error") {
                Text(text = message, color = Color(0xFFFF8A96), fontSize = 11.sp)
            }
        }

        if (seasons.size > 1) {
            item(key = "seasons") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons, key = { it }) { season ->
                        val selected = season == selectedSeason
                        val interaction = remember(season) { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when {
                                        selected -> primaryColor
                                        focused -> Color(0xFF1E2D3B)
                                        else -> Color(0xFF131D26)
                                    }
                                )
                                .border(
                                    width = if (focused) 2.dp else 1.dp,
                                    color = if (focused || selected) primaryColor else Color(0xFF1E2C38),
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .focusable(interactionSource = interaction)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null
                                ) { selectSeason(season) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Temporada $season",
                                color = if (selected) Color.Black else Color.White,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        if (seriesLike) {
            item(key = "episodes_title") {
                Text(
                    text = "Episodios",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (loadingEpisodes) {
                item(key = "episodes_loading") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = primaryColor,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Cargando episodios...",
                            color = Color(0xFF8F9DAA),
                            fontSize = 11.sp
                        )
                    }
                }
            } else if (episodes.isEmpty()) {
                item(key = "episodes_empty") {
                    Text(
                        text = "La fuente no devolvió episodios para esta temporada.",
                        color = Color(0xFF8F9DAA),
                        fontSize = 11.sp
                    )
                }
            } else {
                items(episodes, key = { it.id + ":" + it.season + ":" + it.episode }) { episode ->
                    val interaction = remember(episode.id, episode.season, episode.episode) {
                        MutableInteractionSource()
                    }
                    val focused by interaction.collectIsFocusedAsState()
                    val watchKey = WebEpisodeWatchStore.key(
                        WebEpisodeWatchStore.PROVIDER_NOVATV,
                        card.id,
                        episode.season,
                        episode.episode
                    )
                    val watched = watchedWebEpisodes.contains(watchKey)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (focused) Color(0xFF192735) else Color(0xFF101922))
                            .border(
                                width = if (focused) 2.dp else 1.dp,
                                color = if (focused) primaryColor else Color(0xFF1B2836),
                                shape = RoundedCornerShape(8.dp)
                            )
                            .focusable(interactionSource = interaction)
                            .clickable(interactionSource = interaction, indication = null) {
                                WebEpisodeWatchStore.mark(context, watchKey)
                                startPlay(
                                    episode,
                                    onLaunched = if (unifiedLaunch) ({ onBack() }) else null
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF1B2835))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = episode.label,
                                color = primaryColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = episode.title,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (episode.overview.isNotBlank()) {
                                Text(
                                    text = episode.overview,
                                    color = Color(0xFF7E8E9F),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (watched) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(primaryColor.copy(alpha = 0.22f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "VISTO",
                                    color = primaryColor,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        if (resolving) {
                            CircularProgressIndicator(
                                color = primaryColor,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Reproducir",
                                tint = primaryColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = Color.Black,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1
        )
    }
}
