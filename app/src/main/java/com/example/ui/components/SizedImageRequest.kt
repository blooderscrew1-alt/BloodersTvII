package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.request.ImageRequest

/**
 * Builds a cached Coil request bounded to the view size. Without an explicit
 * size, Coil keeps full-resolution bitmaps in memory (and decodes the same URL
 * again for reflections), which is especially costly on low-RAM TV boxes.
 */
@Composable
fun rememberSizedImageRequest(url: String?, width: Dp, height: Dp): ImageRequest? {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val widthPx = with(density) { width.toPx().toInt().coerceAtLeast(1) }
    val heightPx = with(density) { height.toPx().toInt().coerceAtLeast(1) }
    return remember(url, widthPx, heightPx) {
        if (url.isNullOrBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(url)
                .size(widthPx, heightPx)
                .build()
        }
    }
}
