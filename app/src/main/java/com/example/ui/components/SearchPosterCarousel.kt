package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs

data class SearchPosterItem(
    val key: String,
    val title: String,
    val posterUrl: String?,
    val typeLabel: String,
    val subtitle: String? = null,
    val isWatched: Boolean = false,
    /** Provider/source shown as a small badge at the top of the poster. */
    val sourceLabel: String? = null,
    val sourceColor: Color = Color(0xFF00E5FF),
    /** Colour of the small type badge shown at the bottom of the poster. */
    val typeColor: Color = Color(0xFF00E5FF)
)

/**
 * Cover-flow style search results: one large central poster, smaller angled
 * neighbours and a soft reflection. It is a normal Pager, not an infinite
 * animation, so it stays fluid on low-end phones.
 */
@Composable
fun SearchPosterCarousel(
    items: List<SearchPosterItem>,
    accentColor: Color,
    onOpen: (Int) -> Unit,
    posterScale: Float = 0.5f,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { items.size })
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val normalizedScale = posterScale.coerceIn(0f, 1f)
        val requestedWidth = 112.dp + (98.dp * normalizedScale)
        val cardWidth = requestedWidth
            .coerceAtMost(maxWidth * 0.55f)
            .coerceAtLeast(96.dp)
        val cardHeight = cardWidth * 1.42f
        val reflectionHeight = cardWidth * 0.32f

        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = (maxWidth - cardWidth) / 2),
            pageSpacing = 10.dp,
            pageSize = PageSize.Fixed(cardWidth),
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight + reflectionHeight)
        ) { page ->
            val selected by remember(page) {
                derivedStateOf {
                    abs(
                        (page - pagerState.currentPage) - pagerState.currentPageOffsetFraction
                    ) < 0.55f
                }
            }
            val near by remember(page) {
                derivedStateOf {
                    abs(
                        (page - pagerState.currentPage) - pagerState.currentPageOffsetFraction
                    ) < 1.2f
                }
            }
            val interactionSource = remember(page) { MutableInteractionSource() }
            // Same bounded request for the poster and its reflection: one
            // decode/cached bitmap instead of two full-resolution images.
            val posterRequest = rememberSizedImageRequest(
                url = items[page].posterUrl,
                width = cardWidth,
                height = cardHeight
            )
            val isFocused by interactionSource.collectIsFocusedAsState()
            val focusGlow by animateFloatAsState(
                targetValue = if (isFocused) 1f else 0f,
                animationSpec = tween(durationMillis = 180),
                label = "search_poster_focus_glow"
            )

            LaunchedEffect(isFocused, page) {
                if (isFocused) {
                    pagerState.animateScrollToPage(page)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (selected) 2f else 1f)
                    .graphicsLayer {
                        val relative =
                            (page - pagerState.currentPage) - pagerState.currentPageOffsetFraction
                        val distance = abs(relative).coerceAtMost(1.6f)
                        val baseScale = 1f - (distance * 0.22f)
                        val scale = if (isFocused) 1.05f else baseScale
                        scaleX = scale
                        scaleY = scale
                        alpha = if (isFocused) 1f else {
                            (1f - distance * 0.40f).coerceIn(0.32f, 1f)
                        }
                        rotationY = if (isFocused) 0f else (-relative * 26f).coerceIn(-30f, 30f)
                        translationY = if (isFocused) 0f else distance * 10.dp.toPx()
                        cameraDistance = 8f * density.density
                    }
                    .focusable(interactionSource = interactionSource)
                    .onKeyEvent { event ->
                        val isSelect = event.type == KeyEventType.KeyDown &&
                            (event.key == Key.DirectionCenter ||
                                event.key == Key.Enter ||
                                event.key == Key.NumPadEnter)
                        if (isSelect) {
                            onOpen(page)
                            true
                        } else {
                            false
                        }
                    }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) {
                        if (selected) {
                            onOpen(page)
                        } else {
                            scope.launch { pagerState.animateScrollToPage(page) }
                        }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(cardHeight)
                        .drawBehind {
                            if (focusGlow <= 0.01f) return@drawBehind
                            val radius = 10.dp.toPx()
                            for (index in 0..2) {
                                val spread =
                                    ((index * 5f) + 5f).dp.toPx() * focusGlow
                                drawRoundRect(
                                    color = accentColor.copy(
                                        alpha = focusGlow * (0.5f - index * 0.16f)
                                    ),
                                    topLeft = Offset(-spread, -spread),
                                    size = Size(
                                        size.width + spread * 2f,
                                        size.height + spread * 2f
                                    ),
                                    cornerRadius = CornerRadius(radius + spread),
                                    style = Stroke(
                                        width = ((index * 1.6f) + 3f).dp.toPx()
                                    )
                                )
                            }
                        }
                        .testTag("search_poster_focus_glow")
                        .shadow(
                            elevation = if (selected) 24.dp else 4.dp,
                            shape = RoundedCornerShape(10.dp),
                            ambientColor = accentColor.copy(alpha = 0.65f),
                            spotColor = accentColor.copy(alpha = 0.65f)
                        )
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF14202C))
                        .then(
                            if (isFocused) {
                                Modifier.border(3.dp, Color.White, RoundedCornerShape(10.dp))
                            } else if (selected) {
                                Modifier.border(3.dp, accentColor, RoundedCornerShape(10.dp))
                            } else {
                                Modifier.border(1.dp, Color(0xFF243343), RoundedCornerShape(10.dp))
                            }
                        )
                ) {
                    // Inicial visible al instante: si el póster tarda o falla
                    // (hosts caídos de Magis) la tarjeta nunca queda vacía.
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = items[page].title.take(1).uppercase(),
                            color = Color(0xFF53677A),
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    if (!items[page].posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = posterRequest,
                            contentDescription = items[page].title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color(0x22000000),
                                        Color(0xF2000000)
                                    )
                                )
                            )
                    )

                    // Source (IPTV, NSRPlay, ...) at the top-left of the poster.
                    items[page].sourceLabel?.let { source ->
                        if (source.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(items[page].sourceColor)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = source.uppercase(),
                                    color = Color.Black,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (items[page].isWatched) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(accentColor)
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "VISTO",
                                color = Color.Black,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(9.dp)
                    ) {
                        // Type (Película / Serie / Capítulo / En vivo) sits
                        // below the source badge, right above the title.
                        if (items[page].typeLabel.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(items[page].typeColor)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = items[page].typeLabel,
                                    color = Color.Black,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                        }
                        Text(
                            text = items[page].title,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = items[page].subtitle
                        if (!subtitle.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                color = Color(0xFFB8C6D3),
                                fontSize = 8.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(reflectionHeight)
                        .clip(RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                        .background(Color(0xFF090E13))
                ) {
                    if (near && !items[page].posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = posterRequest,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(cardHeight)
                                .graphicsLayer {
                                    scaleY = -1f
                                    alpha = 0.32f
                                }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color(0x33090E13),
                                        Color(0xE6090E13),
                                        Color(0xFF090E13)
                                    )
                                )
                            )
                    )
                }
            }
        }
    }
}
