package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.update.UpdateCheckResult
import com.example.data.update.UpdateInfo
import com.example.data.update.UpdateManager
import com.example.ui.screens.SettingsCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(
        val info: UpdateInfo,
        val bytesRead: Long,
        val totalBytes: Long
    ) : UpdateUiState
    data class Ready(
        val info: UpdateInfo,
        val file: File,
        val permissionRequired: Boolean = false
    ) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

/** Estado y acciones del actualizador para la tarjeta de Ajustes. */
class UpdateController(context: Context) {

    private val manager = UpdateManager(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()
    private var job: Job? = null

    val currentVersion: String get() = manager.currentVersionName
    val currentVersionCode: Int get() = manager.currentVersionCode

    init {
        scope.launch(Dispatchers.IO) { manager.cleanupPartialDownloads() }
    }

    fun check() {
        if (job?.isActive == true) return
        _state.value = UpdateUiState.Checking
        job = scope.launch {
            _state.value = when (val result = withContext(Dispatchers.IO) { manager.check() }) {
                is UpdateCheckResult.Available -> UpdateUiState.Available(result.info)
                UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate
                is UpdateCheckResult.Error -> UpdateUiState.Error(result.message)
            }
        }
    }

    fun download(info: UpdateInfo) {
        if (job?.isActive == true) return
        _state.value = UpdateUiState.Downloading(info, 0L, info.sizeBytes)
        job = scope.launch {
            try {
                val file = manager.download(info) { read, total ->
                    _state.value = UpdateUiState.Downloading(info, read, total)
                }
                _state.value = UpdateUiState.Ready(
                    info = info,
                    file = file,
                    permissionRequired = !manager.canInstallPackages()
                )
            } catch (e: Exception) {
                _state.value = UpdateUiState.Error(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: "No se pudo descargar la actualización."
                )
            }
        }
    }

    /**
     * Instala el APK ya verificado. Si falta el permiso de "instalar apps
     * desconocidas", abre la pantalla del sistema para concederlo.
     */
    fun install(): Boolean {
        val ready = _state.value as? UpdateUiState.Ready ?: return false
        if (!manager.canInstallPackages()) {
            manager.openInstallPermissionSettings()
            _state.value = ready.copy(permissionRequired = true)
            return false
        }
        val started = manager.installApk(ready.file)
        _state.value = if (started) {
            ready.copy(permissionRequired = false)
        } else {
            UpdateUiState.Error("No se encontró un instalador de APK en este dispositivo.")
        }
        return started
    }

    /** Al volver de la pantalla de permisos del sistema, refresca el aviso. */
    fun refreshPermissionState() {
        val ready = _state.value as? UpdateUiState.Ready ?: return
        val missing = !manager.canInstallPackages()
        if (missing != ready.permissionRequired) {
            _state.value = ready.copy(permissionRequired = missing)
        }
    }

    fun dispose() {
        job?.cancel()
        scope.cancel()
    }
}

@Composable
fun rememberUpdateController(): UpdateController {
    val context = LocalContext.current
    val controller = remember(context.applicationContext) {
        UpdateController(context.applicationContext)
    }
    DisposableEffect(controller) {
        onDispose { controller.dispose() }
    }
    return controller
}

@Composable
fun UpdateSettingsCard(
    controller: UpdateController,
    primaryColor: Color,
    modifier: Modifier = Modifier
) {
    val state by controller.state.collectAsState()

    // Comprobación silenciosa al abrir Ajustes. Solo se hace una vez por
    // sesión de la tarjeta: los reintentos son manuales.
    LaunchedEffect(controller) {
        if (controller.state.value == UpdateUiState.Idle) controller.check()
    }

    // Al volver de la pantalla "Instalar apps desconocidas" se refresca el
    // aviso de permiso sin tener que salir de Ajustes.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) controller.refreshPermissionState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SettingsCard(
        title = "Actualizaciones",
        subtitle = "Comprueba e instala nuevas versiones directamente desde GitHub.",
        icon = Icons.Default.SystemUpdate,
        primaryColor = primaryColor
    ) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Versión instalada: v${controller.currentVersion} (código ${controller.currentVersionCode})",
                color = Color(0xFFC0CAD5),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )

            when (val current = state) {
                UpdateUiState.Idle -> {
                    PrimaryActionButton(
                        text = "Buscar actualización",
                        primaryColor = primaryColor,
                        testTag = "update_check_button",
                        onClick = { controller.check() }
                    )
                }

                UpdateUiState.Checking -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = primaryColor,
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Buscando actualizaciones en GitHub…",
                            color = Color(0xFF8F9DAA),
                            fontSize = 12.sp
                        )
                    }
                }

                UpdateUiState.UpToDate -> {
                    StateRow(
                        icon = Icons.Default.Refresh,
                        tint = primaryColor,
                        text = "Tienes la última versión publicada.",
                        textColor = Color(0xFFC0CAD5)
                    )
                    SecondaryActionButton(
                        text = "Buscar de nuevo",
                        testTag = "update_check_button",
                        onClick = { controller.check() }
                    )
                }

                is UpdateUiState.Available -> {
                    StateRow(
                        icon = Icons.Default.SystemUpdate,
                        tint = primaryColor,
                        text = "Nueva versión v${current.info.versionName} disponible",
                        textColor = Color.White,
                        bold = true
                    )
                    if (current.info.notes.isNotBlank()) {
                        UpdateNotes(notes = current.info.notes)
                    }
                    PrimaryActionButton(
                        text = "Descargar e instalar" + sizeSuffix(current.info.sizeBytes),
                        primaryColor = primaryColor,
                        testTag = "update_download_button",
                        onClick = { controller.download(current.info) }
                    )
                }

                is UpdateUiState.Downloading -> {
                    val total = current.totalBytes
                    val progress = if (total > 0L) {
                        (current.bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = primaryColor,
                            trackColor = Color(0xFF1B2836)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = primaryColor,
                            trackColor = Color(0xFF1B2836)
                        )
                    }
                    Text(
                        text = "Descargando actualización… " + downloadProgressLabel(
                            current.bytesRead,
                            total
                        ),
                        color = Color(0xFF8F9DAA),
                        fontSize = 12.sp
                    )
                }

                is UpdateUiState.Ready -> {
                    StateRow(
                        icon = Icons.Default.SystemUpdate,
                        tint = primaryColor,
                        text = "Actualización v${current.info.versionName} descargada y verificada (SHA-256).",
                        textColor = Color(0xFFC0CAD5)
                    )
                    if (current.permissionRequired) {
                        StateRow(
                            icon = Icons.Default.Warning,
                            tint = Color(0xFFFFB74D),
                            text = "Activa «Instalar apps desconocidas» para BloodersTvII y vuelve a pulsar Instalar.",
                            textColor = Color(0xFFFFB74D)
                        )
                    }
                    PrimaryActionButton(
                        text = "Instalar actualización",
                        primaryColor = primaryColor,
                        testTag = "update_install_button",
                        onClick = { controller.install() }
                    )
                    SecondaryActionButton(
                        text = "Buscar de nuevo",
                        testTag = "update_check_button",
                        onClick = { controller.check() }
                    )
                }

                is UpdateUiState.Error -> {
                    StateRow(
                        icon = Icons.Default.Warning,
                        tint = Color(0xFFFF8A80),
                        text = current.message,
                        textColor = Color(0xFFFF8A80)
                    )
                    SecondaryActionButton(
                        text = "Reintentar",
                        testTag = "update_check_button",
                        onClick = { controller.check() }
                    )
                }
            }

            Text(
                text = "La descarga se hace desde GitHub, se verifica con SHA-256 y se instala con el instalador de Android. En Android 8 o superior debes permitir «Instalar apps desconocidas» la primera vez.",
                color = Color(0xFF6F8494),
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun StateRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    text: String,
    textColor: Color,
    bold: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Text(
            text = text,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun UpdateNotes(notes: String) {
    val trimmed = notes.trim()
    if (trimmed.isBlank()) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF131B24), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = trimmed.take(700),
            color = Color(0xFF9FB0C0),
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}

@Composable
private fun PrimaryActionButton(
    text: String,
    primaryColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = primaryColor,
            contentColor = Color.Black
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.testTag(testTag)
    ) {
        Text(text = text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SecondaryActionButton(
    text: String,
    testTag: String,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Text(text = text, color = Color(0xFF9FB0C0), fontSize = 12.sp)
    }
}

private fun sizeSuffix(sizeBytes: Long): String {
    if (sizeBytes <= 0L) return ""
    val mb = sizeBytes / (1024.0 * 1024.0)
    return " (" + String.format(Locale.US, "%.1f", mb) + " MB)"
}

private fun downloadProgressLabel(read: Long, total: Long): String {
    val readMb = String.format(Locale.US, "%.1f", read / (1024.0 * 1024.0))
    if (total <= 0L) return "$readMb MB"
    val totalMb = String.format(Locale.US, "%.1f", total / (1024.0 * 1024.0))
    val percent = ((read.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
    return "$percent % ($readMb / $totalMb MB)"
}
