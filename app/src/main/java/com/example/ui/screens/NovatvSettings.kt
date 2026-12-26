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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.novatv.Novatv
import com.example.data.novatv.NovatvConfigStore
import com.example.data.novatv.NovatvUserSource
import com.example.data.repository.IptvRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.ui.components.TvOutlinedTextField

/**
 * Ajustes de Magis dentro de "Fuentes de video":
 *  - interruptores de contenido VOD y TV en vivo,
 *  - activación individual de cada conector portado,
 *  - alta/baja de fuentes propias (Xtream, M3U, API/JSON, addons de Stremio).
 */
@Composable
fun NovatvSettingsContent(
    repository: IptvRepository,
    primaryColor: Color,
    modifier: Modifier = Modifier,
    embedded: Boolean = false
) {
    val context = LocalContext.current
    val store = remember { Novatv.config(context.applicationContext) }
    val version by store.version.collectAsState()
    val videoSources by repository.videoSources.collectAsState()
    val sourceOn = videoSources.firstOrNull { it.id == "novatv" }?.enabled ?: true
    val vodEnabled = remember(version) { store.isVodEnabled() }
    val tvEnabled = remember(version) { store.isTvEnabled() }
    val connectorStates = remember(version) { store.connectors() }

    var sources by remember { mutableStateOf<List<NovatvUserSource>>(emptyList()) }
    var sourcesTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    var addType by remember { mutableStateOf("xtream") }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(sourcesTick) {
        sources = withContext(Dispatchers.IO) {
            try {
                Novatv.userSources()
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    val scope = rememberCoroutineScope()

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = primaryColor,
        unfocusedBorderColor = Color(0xFF243343),
        focusedLabelColor = primaryColor,
        unfocusedLabelColor = Color(0xFF8F9DAA),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        cursorColor = primaryColor
    )

    fun toast(message: String, isError: Boolean) {
        feedback = message
        feedbackIsError = isError
    }

    fun submitAdd() {
        if (busy) return
        busy = true
        feedback = null
        scope.launch {
            try {
                val created = withContext(Dispatchers.IO) {
                    when (addType) {
                        "xtream" -> Novatv.addXtreamSource(name, url, username, password)
                        "m3u" -> Novatv.addM3uSource(name, url)
                        "api" -> Novatv.addApiSource(name, url, password)
                        else -> Novatv.addAddonSource(url)
                    }
                }
                name = ""
                url = ""
                username = ""
                password = ""
                sourcesTick++
                toast("Fuente \"${created.name}\" agregada.", false)
            } catch (e: Throwable) {
                toast(e.message?.takeIf { it.isNotBlank() } ?: "No se pudo agregar la fuente.", true)
            } finally {
                busy = false
            }
        }
    }

    val cards: @Composable () -> Unit = {
        SettingsCard(
            title = "Magis · TV y VOD",
            subtitle = "Activa o desactiva el contenido de TV en vivo y de películas/series de Magis.",
            icon = Icons.Default.Tv,
            primaryColor = primaryColor
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Contenido VOD (películas y series)",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (sourceOn) "Usa la fuente Magis de la lista superior."
                            else "Activa primero \"Magis (TV y VOD)\" en la lista de Fuentes de video.",
                            color = Color(0xFF8F9DAA),
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = vodEnabled,
                        onCheckedChange = { store.setVodEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = primaryColor
                        )
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TV en vivo (Magis, TvPlus, TV Mundial, Addons)",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Las categorías Magis aparecen en la pestaña Televisión.",
                            color = Color(0xFF8F9DAA),
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = tvEnabled,
                        onCheckedChange = { store.setTvEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = primaryColor
                        )
                    )
                }
            }
        }

        SettingsCard(
            title = "Conectores Magis",
            subtitle = "Cada conector se puede desactivar sin quitar la fuente Magis.",
            icon = Icons.Default.Tv,
            primaryColor = primaryColor
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NovatvConfigStore.CONNECTORS.forEach { (id, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = connectorStates[id] ?: true,
                            onCheckedChange = { enabled ->
                                store.setConnectorEnabled(id, enabled)
                                Novatv.invalidateCaches()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = primaryColor
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        Novatv.invalidateCaches()
                        store.setConnectorEnabled("radio", store.isConnectorEnabled("radio"))
                        toast("Catálogos de Magis marcados para recargar.", false)
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text("Recargar catálogos Magis", color = Color.White, fontSize = 11.sp)
                }
            }
        }

        SettingsCard(
            title = "Fuentes Magis (Xtream, M3U, API/JSON y Addons)",
            subtitle = "Agrega tus propios servidores para que Magis muestre su catálogo y TV en vivo.",
            icon = Icons.Default.Tv,
            primaryColor = primaryColor
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "xtream" to "Xtream",
                        "m3u" to "M3U",
                        "api" to "API/JSON",
                        "addon" to "Addon"
                    ).forEach { (type, label) ->
                        val selected = addType == type
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(
                                    if (selected) primaryColor else Color(0xFF1E2833),
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    addType = type
                                    feedback = null
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.Black else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (addType != "addon") {
                    TvOutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nombre (opcional)") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                TvOutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = {
                        Text(
                            when (addType) {
                                "xtream" -> "Servidor Xtream (http://host:puerto)"
                                "m3u" -> "URL de la lista M3U"
                                "api" -> "URL de la API / JSON"
                                else -> "URL del manifest.json del addon"
                            }
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    colors = fieldColors,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (addType == "xtream") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvOutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Usuario") },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        )
                        TvOutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Contraseña") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = fieldColors,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else if (addType == "api") {
                    TvOutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Token (opcional)") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Button(
                    onClick = { submitAdd() },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.widthIn(max = 240.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .width(16.dp)
                                .height(16.dp)
                        )
                    }
                    Text(
                        text = if (busy) "Agregando..." else "Agregar fuente",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                feedback?.let { message ->
                    Text(
                        text = message,
                        color = if (feedbackIsError) Color(0xFFFF8A96) else Color(0xFF9FE870),
                        fontSize = 11.sp
                    )
                }

                if (sources.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Fuentes guardadas",
                        color = Color(0xFFB6C3CE),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    sources.forEach { source ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color(0xFF1B2836), RoundedCornerShape(8.dp))
                                .background(Color(0xFF101922), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = source.name + if (source.isActive) "  ·  ACTIVA" else "",
                                    color = if (source.isActive) primaryColor else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = source.typeLabel + (if (source.detail.isNotBlank()) " · ${source.detail}" else ""),
                                    color = Color(0xFF8F9DAA),
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                            if (!source.isActive) {
                                TextButton(onClick = {
                                    Novatv.setActiveSource(source.id)
                                    sourcesTick++
                                }) {
                                    Text("Usar", color = primaryColor, fontSize = 10.sp)
                                }
                            }
                            TextButton(onClick = {
                                Novatv.removeSource(source.id)
                                sourcesTick++
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Eliminar",
                                    tint = Color(0xFFFF5252),
                                    modifier = Modifier.width(18.dp)
                                )
                            }
                        }
                    }
                }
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
