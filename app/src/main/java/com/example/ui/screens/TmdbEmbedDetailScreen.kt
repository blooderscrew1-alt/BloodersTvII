package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.nativeplayer.NativeHlsResolver
import com.example.data.player.PlaybackTuning
import com.example.data.tmdbembed.TmdbEmbedConfigStore
import com.example.data.tmdbembed.TmdbEmbedSource
import com.example.player.NativeHlsActivity
import com.example.data.unlimplay.UnlimplayEpisode
import com.example.data.unlimplay.UnlimplayMedia
import com.example.data.unlimplay.UnlimplayRepository
import com.example.data.unlimplay.UnlimplaySeason
import com.example.data.unlimplay.UnlimplayType
import com.example.data.webepisodes.WebEpisodeWatchStore
import com.example.ui.components.rememberSizedImageRequest
import com.example.webplayer.PlayerWebActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TmdbEmbedDetailScreen(
    source: TmdbEmbedSource,
    media: UnlimplayMedia,
    repository: UnlimplayRepository,
    primaryColor: Color,
    onPlayed: (UnlimplayMedia) -> Unit = {},
    onBack: () -> Unit,
    unifiedLaunch: Boolean = false
) {
    val context = LocalContext.current
    val playerConfigStore = remember { TmdbEmbedConfigStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var seasons by remember { mutableStateOf<List<UnlimplaySeason>>(emptyList()) }
    var allEpisodes by remember { mutableStateOf<List<UnlimplayEpisode>>(emptyList()) }
    var selectedSeason by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(media.type != UnlimplayType.MOVIE) }
    val watchedWebEpisodes by WebEpisodeWatchStore.watched.collectAsState()

    LaunchedEffect(media.id, media.type) {
        if (media.type == UnlimplayType.MOVIE) return@LaunchedEffect
        loading = true
        try {
            val loaded = withContext(Dispatchers.IO) {
                repository.getSeasons(media.id)
            }
            seasons = loaded
            selectedSeason = loaded.firstOrNull()?.number ?: 1
            val episodes = withContext(Dispatchers.IO) {
                repository.getEpisodes(media.id, selectedSeason)
            }
            allEpisodes = episodes
            loading = false
            val all = mutableListOf<UnlimplayEpisode>()
            for (season in loaded) {
                try {
                    all += withContext(Dispatchers.IO) {
                        repository.getEpisodes(media.id, season.number)
                    }
                } catch (_: Throwable) {
                }
            }
            allEpisodes = all.distinctBy { it.season to it.episode }
                .sortedWith(compareBy({ it.season }, { it.episode }))
        } catch (_: Throwable) {
            loading = false
        }
    }

    fun openEmbed(
        embedUrl: String,
        label: String,
        urls: List<String>,
        titles: List<String>,
        keys: List<String>,
        index: Int
    ) {
        // FacilitoPlay rejects its own origin as an embedder ("Ábrelo desde la
        // página donde está incrustado"): the iframe must come from an external
        // site. A neutral origin keeps the embed loading while TukiPlay keeps
        // using its own referer.
        val referer = if (source == TmdbEmbedSource.FACILITOPLAY) {
            "https://example.com/"
        } else {
            source.baseUrl + "/"
        }
        val intent = Intent(context, PlayerWebActivity::class.java).apply {
            putExtra(PlayerWebActivity.EXTRA_URL, embedUrl)
            putExtra(PlayerWebActivity.EXTRA_TITLE, label)
            putExtra(PlayerWebActivity.EXTRA_REFERER, referer)
            putExtra(
                PlayerWebActivity.EXTRA_IS_SERIES,
                media.type != UnlimplayType.MOVIE
            )
            putExtra(PlayerWebActivity.EXTRA_USE_IFRAME, true)
            putExtra(
                PlayerWebActivity.EXTRA_DISABLE_BUILTIN_ADBLOCK,
                source == TmdbEmbedSource.FACILITOPLAY
            )
            if (urls.isNotEmpty() && index >= 0) {
                putStringArrayListExtra(PlayerWebActivity.EXTRA_EPISODE_URLS, ArrayList(urls))
                putStringArrayListExtra(PlayerWebActivity.EXTRA_EPISODE_TITLES, ArrayList(titles))
                putStringArrayListExtra(PlayerWebActivity.EXTRA_EPISODE_WATCH_KEYS, ArrayList(keys))
                putExtra(PlayerWebActivity.EXTRA_EPISODE_INDEX, index)
            }
        }
        context.startActivity(intent)
    }

    fun play(
        season: Int? = null,
        episode: Int? = null,
        onLaunched: (() -> Unit)? = null
    ) {
        onPlayed(media)
        val currentSeason = season ?: selectedSeason
        val currentEpisode = episode ?: 1
        if (media.type != UnlimplayType.MOVIE) {
            // Native playback does not go through PlayerWebActivity, so mark
            // the chosen episode here as well (feeds the VISTO badge).
            WebEpisodeWatchStore.mark(
                context,
                WebEpisodeWatchStore.key(
                    source.id,
                    media.id.toString(),
                    currentSeason,
                    currentEpisode
                )
            )
        }
        val queue = if (media.type == UnlimplayType.MOVIE) emptyList() else allEpisodes
        val urls = queue.map { source.embedUrl(media, it.season, it.episode) }
        val titles = queue.map { "${media.title} T${it.season}E${it.episode}" }
        val keys = queue.map {
            WebEpisodeWatchStore.key(
                source.id,
                media.id.toString(),
                it.season,
                it.episode
            )
        }
        val index = queue.indexOfFirst {
            it.season == currentSeason && it.episode == currentEpisode
        }
        val label = if (media.type == UnlimplayType.MOVIE) {
            media.title
        } else {
            "${media.title} T${currentSeason}E${currentEpisode}"
        }
        val embedUrl = source.embedUrl(media, currentSeason, currentEpisode)

        if (playerConfigStore.playerMode(source.id) == TmdbEmbedConfigStore.PLAYER_MODE_NATIVE) {
            val directReferer = source.baseUrl + "/"
            scope.launch {
                val direct = withContext(Dispatchers.IO) {
                    try {
                        NativeHlsResolver.resolveTmdbEmbedAll(
                            embedUrl,
                            directReferer,
                            PlaybackTuning.nativePlayerLimits(context.applicationContext)
                        )
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
                val started = direct.isNotEmpty() && NativeHlsActivity.launch(
                    context,
                    direct,
                    label,
                    refreshPage = embedUrl,
                    refreshReferer = directReferer,
                    refreshMode = NativeHlsActivity.REFRESH_TMDB
                )
                if (started) {
                    onLaunched?.invoke()
                } else {
                    Toast.makeText(
                        context,
                        "Este proveedor no ofrece enlace directo; se abre el embed.",
                        Toast.LENGTH_SHORT
                    ).show()
                    openEmbed(embedUrl, label, urls, titles, keys, index)
                    onLaunched?.invoke()
                }
            }
        } else {
            openEmbed(embedUrl, label, urls, titles, keys, index)
            onLaunched?.invoke()
        }
    }

    // From the unified search a movie starts playing immediately (even when
    // the embed has to be resolved first); a series only shows its list.
    var autoStarted by remember(media.id) { mutableStateOf(false) }
    LaunchedEffect(media.id, unifiedLaunch) {
        if (unifiedLaunch && media.type == UnlimplayType.MOVIE && !autoStarted) {
            autoStarted = true
            play(onLaunched = onBack)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090E13))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, "Volver", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = media.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${source.label} · ${if (media.type == UnlimplayType.MOVIE) "Película" else "Serie"}",
                    color = Color(0xFF8F9DAA),
                    fontSize = 10.sp
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (unifiedLaunch && media.type == UnlimplayType.MOVIE) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = primaryColor,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Abriendo reproductor...", color = Color(0xFF8F9DAA), fontSize = 11.sp)
                    }
                }
            }

            if (!unifiedLaunch) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val posterRequest = rememberSizedImageRequest(media.posterUrl, 100.dp, 145.dp)
                    AsyncImage(
                        model = posterRequest,
                        contentDescription = media.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(100.dp)
                            .height(145.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF101923))
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = media.title,
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = listOfNotNull(media.year, media.rating?.let { "�~. %.1f".format(it) })
                                .joinToString(" · "),
                            color = Color(0xFF8F9DAA),
                            fontSize = 11.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { play() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryColor,
                                contentColor = Color.Black
                            )
                        ) {
                            Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reproducir", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (media.type != UnlimplayType.MOVIE) {
                item {
                    Text(
                        "Temporadas",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons, key = { it.number }) { season ->
                            val selected = season.number == selectedSeason
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) primaryColor else Color(0xFF1A2430))
                                    .border(
                                        1.dp,
                                        if (selected) primaryColor else Color(0xFF2A3A4A),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        selectedSeason = season.number
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "T${season.number}",
                                    color = if (selected) Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        "Episodios",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (loading) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = primaryColor,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cargando episodios...", color = Color(0xFF8F9DAA), fontSize = 11.sp)
                        }
                    }
                } else {
                    val seasonEpisodes = allEpisodes.filter { it.season == selectedSeason }
                    if (seasonEpisodes.isEmpty()) {
                        item {
                            Text(
                                "Este proveedor no devolvió episodios para esta temporada.",
                                color = Color(0xFF8F9DAA),
                                fontSize = 11.sp
                            )
                        }
                    }
                    items(seasonEpisodes, key = { "${it.season}:${it.episode}" }) { episode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF131C26))
                                .clickable {
                                    play(episode.season, episode.episode)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "E${episode.episode}",
                                color = primaryColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(48.dp)
                            )
                            Text(
                                episode.title,
                                color = Color.White,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (watchedWebEpisodes.contains(
                                    WebEpisodeWatchStore.key(
                                        source.id,
                                        media.id.toString(),
                                        episode.season,
                                        episode.episode
                                    )
                                )
                            ) {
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
                            Icon(
                                Icons.Default.PlayArrow,
                                null,
                                tint = Color(0xFF8F9DAA),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

