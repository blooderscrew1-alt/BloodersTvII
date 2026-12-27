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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.search.UnifiedSearchItem
import com.example.data.search.UnifiedSource
import com.example.data.search.UnifiedSourceKind
import com.example.ui.components.MovieMasterBadgeColor
import com.example.ui.components.NovatvBadgeColor
import com.example.ui.components.NsrBadgeColor
import com.example.ui.components.UnlimplayBadgeColor
import com.example.ui.components.VimeusBadgeColor
import com.example.ui.components.rememberSizedImageRequest

/** Colour of the small source label shown on every source tile. */
fun unifiedSourceColor(source: UnifiedSource): Color = when (source.kind) {
    UnifiedSourceKind.NSRPLAY -> NsrBadgeColor
    UnifiedSourceKind.VIMEUS -> VimeusBadgeColor
    UnifiedSourceKind.UNLIMPLAY -> UnlimplayBadgeColor
    UnifiedSourceKind.MAGIS -> NovatvBadgeColor
    UnifiedSourceKind.EMBED -> when (source.embed?.id) {
        "facilitoplay" -> Color(0xFF00C2A8)
        "moviemaster" -> MovieMasterBadgeColor
        else -> Color(0xFFFFB300)
    }
}

/**
 * Ficha única de un resultado de la búsqueda de contenido: el póster del
 * título ocupa toda la pantalla y, en la parte inferior, solo aparecen las
 * fuentes de vídeo que lo tienen, como cuadros de portada con el nombre de la
 * fuente. El orden de las fuentes es el de "Fuentes de video" en Ajustes
 * (favoritas/visibles primero). Al elegir una fuente no hay pantalla de
 * detalle intermedia: si es una película se reproduce directamente y si es
 * una serie se muestra la lista de temporadas/episodios de esa fuente (con la
 * etiqueta VISTO en los episodios ya vistos) para elegir capítulo.
 */
@Composable
fun UnifiedSearchDetailScreen(
    item: UnifiedSearchItem,
    primaryColor: Color,
    onSelectSource: (UnifiedSource) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val backdropRequest = rememberSizedImageRequest(item.posterUrl, 720.dp, 1080.dp)
    val firstTileRequester = remember(item.key) { FocusRequester() }
    var initialFocusDone by remember(item.key) { mutableStateOf(false) }
    val backInteraction = remember { MutableInteractionSource() }
    val backFocused by backInteraction.collectIsFocusedAsState()

    LaunchedEffect(item.key, item.sources.isNotEmpty()) {
        if (!initialFocusDone && item.sources.isNotEmpty()) {
            initialFocusDone = true
            runCatching { firstTileRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05080C))
            .testTag("unified_search_detail")
    ) {
        // Full-screen poster: the whole screen is the cover of the title.
        if (!item.posterUrl.isNullOrBlank()) {
            AsyncImage(
                model = backdropRequest,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Soft darkening so the title and the source tiles stay readable.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xB3000000),
                        0.28f to Color(0x22000000),
                        0.58f to Color(0x66000000),
                        1f to Color(0xF705080C)
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    interactionSource = backInteraction,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .border(
                            width = if (backFocused) 2.dp else 0.dp,
                            color = if (backFocused) primaryColor else Color.Transparent,
                            shape = RoundedCornerShape(50)
                        )
                        .testTag("unified_search_back")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOfNotNull(
                        item.typeLabel,
                        item.year,
                        item.rating?.let { "★ %.1f".format(it) }
                    ).joinToString(" · ")
                    Text(
                        text = meta,
                        color = Color(0xFFC3CEDA),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Optional synopsis, limited so the poster keeps most of the screen.
            item.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                Text(
                    text = overview,
                    color = Color(0xFFDCE4EC),
                    fontSize = 11.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 22.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                text = if (item.sources.size == 1) {
                    "1 fuente disponible"
                } else {
                    "${item.sources.size} fuentes disponibles · elige dónde verlo"
                },
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 22.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 22.dp),
                contentPadding = PaddingValues(horizontal = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(item.sources, key = { it.sourceId }) { source ->
                    val isFirst = source.sourceId == item.sources.first().sourceId
                    UnifiedSourceTile(
                        source = source,
                        primaryColor = primaryColor,
                        modifier = if (isFirst) Modifier.focusRequester(firstTileRequester) else Modifier,
                        onOpen = { onSelectSource(source) }
                    )
                }
            }
        }
    }
}

@Composable
private fun UnifiedSourceTile(
    source: UnifiedSource,
    primaryColor: Color,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val badgeColor = unifiedSourceColor(source)
    val tileWidth = 132.dp
    val tileHeight = 186.dp
    val posterRequest = rememberSizedImageRequest(
        url = source.posterUrl,
        width = tileWidth,
        height = tileHeight
    )
    val shape = RoundedCornerShape(12.dp)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(tileWidth)
            .graphicsLayer {
                val scale = if (focused) 1.06f else 1f
                scaleX = scale
                scaleY = scale
            }
            .focusable(interactionSource = interaction)
            .onFocusChanged { hasFocus = it.isFocused }
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen)
            .testTag("unified_source_${source.sourceId}")
    ) {
        Box(
            modifier = Modifier
                .width(tileWidth)
                .height(tileHeight)
                .clip(shape)
                .background(Color(0xFF14202C))
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) primaryColor else Color(0xFF2A3A4A),
                    shape = shape
                )
        ) {
            if (!source.posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = posterRequest,
                    contentDescription = source.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = source.title.take(1).uppercase(),
                        color = Color(0xFF53677A),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0x33000000), Color(0xE6000000))
                        )
                    )
            )
            // Source name label, bottom of the cover tile.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(badgeColor)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Text(
                    text = source.label.uppercase(),
                    color = Color.Black,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (source.isWatched) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(primaryColor)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "VISTO",
                        color = Color.Black,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = source.kindLabel,
            color = if (focused) primaryColor else Color(0xFF9FB0C0),
            fontSize = 10.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
