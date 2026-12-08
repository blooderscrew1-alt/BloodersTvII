package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.tmdbembed.TmdbEmbedConfigStore
import com.example.data.tmdbembed.TmdbEmbedSource

private val tmdbEmbedSources = listOf(
    TmdbEmbedSource.FACILITOPLAY,
    TmdbEmbedSource.MOVIEMASTER,
    TmdbEmbedSource.TUKIPLAY
)

@Composable
fun TmdbEmbedSourcesSettingsContent(
    primaryColor: Color,
    modifier: Modifier = Modifier,
    embedded: Boolean = false
) {
    val context = LocalContext.current
    val store = remember { TmdbEmbedConfigStore(context.applicationContext) }
    var modes by remember {
        mutableStateOf(
            tmdbEmbedSources.associate { source ->
                source.id to store.playerMode(source.id)
            }
        )
    }

    val cards: @Composable () -> Unit = {
            SettingsCard(
                title = "Reproductor de fuentes adicionales",
                subtitle = "Elige reproducción directa o embed de forma independiente para cada proveedor.",
                icon = Icons.Default.PlayArrow,
                primaryColor = primaryColor
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    tmdbEmbedSources.forEach { source ->
                        val selected = modes[source.id] ?: TmdbEmbedConfigStore.PLAYER_MODE_EMBED
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = source.label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when (source) {
                                    TmdbEmbedSource.TUKIPLAY ->
                                        "Directa lee el HLS del embed y usa ExoPlayer, con control remoto completo."
                                    else ->
                                        "Directa intenta abrir el HLS público del proveedor; si no está disponible se usa el embed."
                                },
                                color = Color(0xFF8F9DAA),
                                fontSize = 10.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TmdbEmbedPlayerModeButton(
                                    label = "Embed ${source.label}",
                                    selected = selected == TmdbEmbedConfigStore.PLAYER_MODE_EMBED,
                                    primaryColor = primaryColor,
                                    onClick = {
                                        store.savePlayerMode(
                                            source.id,
                                            TmdbEmbedConfigStore.PLAYER_MODE_EMBED
                                        )
                                        modes = modes + (source.id to TmdbEmbedConfigStore.PLAYER_MODE_EMBED)
                                    },
                                    testTag = "settings_${source.id}_embed",
                                    modifier = Modifier.weight(1f)
                                )
                                TmdbEmbedPlayerModeButton(
                                    label = "Reproducción directa",
                                    selected = selected == TmdbEmbedConfigStore.PLAYER_MODE_NATIVE,
                                    primaryColor = primaryColor,
                                    onClick = {
                                        store.savePlayerMode(
                                            source.id,
                                            TmdbEmbedConfigStore.PLAYER_MODE_NATIVE
                                        )
                                        modes = modes + (source.id to TmdbEmbedConfigStore.PLAYER_MODE_NATIVE)
                                    },
                                    testTag = "settings_${source.id}_native",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    Text(
                        text = "El cambio se aplica al abrir el próximo título. El embed conserva la barra propia del proveedor (idioma, servidores y pantalla completa).",
                        color = Color(0xFF66757F),
                        fontSize = 10.sp
                    )
                }
            }
    }
    if (embedded) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            cards()
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item { cards() }
        }
    }
}

@Composable
private fun TmdbEmbedPlayerModeButton(
    label: String,
    selected: Boolean,
    primaryColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val tagModifier = modifier.testTag(testTag)
    if (selected) {
        Button(
            onClick = {},
            colors = ButtonDefaults.buttonColors(
                containerColor = primaryColor,
                contentColor = Color.Black
            ),
            shape = RoundedCornerShape(8.dp),
            modifier = tagModifier
        ) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(8.dp),
            modifier = tagModifier
        ) {
            Text(label, color = primaryColor, fontSize = 10.sp)
        }
    }
}
