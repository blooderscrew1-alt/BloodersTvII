package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.player.PlayerTrackOption
import com.example.data.player.PlayerTracksState

/**
 * Selector of audio track and video quality for the in-app ExoPlayer. Both
 * sections offer "Automática" (ExoPlayer decides) plus every supported track
 * reported by the stream. Each section is hidden unless it really offers more
 * than one option, and the option being used gets the initial focus so the
 * remote's OK/arrows work without touching the screen.
 */
@Composable
fun TrackSelectionDialog(
    state: PlayerTracksState,
    primaryColor: Color,
    onSelectAudio: (PlayerTrackOption?) -> Unit,
    onSelectVideo: (PlayerTrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    var focusedKey by remember { mutableStateOf<String?>(null) }

    // Focus the option currently in use (or "Automática") when the dialog opens.
    // Keys are kept stable across recompositions so changing a track does not
    // move the remote's focus.
    val initialFocusKey = remember(state.hasChoices) {
        when {
            state.hasAudioChoices -> if (state.audioAutomatic) {
                "audio:auto"
            } else {
                state.audio.firstOrNull { it.selected }
                    ?.let { "audio:${it.groupIndex}:${it.trackIndex}" }
                    ?: "audio:auto"
            }
            state.hasVideoChoices -> if (state.videoAutomatic) {
                "video:auto"
            } else {
                state.video.firstOrNull { it.selected }
                    ?.let { "video:${it.groupIndex}:${it.trackIndex}" }
                    ?: "video:auto"
            }
            else -> "close"
        }
    }
    LaunchedEffect(state.hasChoices) {
        // Also re-run when the tracks arrive after the dialog was opened from
        // an empty snapshot, so the selected option gets the remote focus.
        runCatching { focusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0F1722),
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .widthIn(max = 560.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.HighQuality,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Column {
                        Text(
                            text = "Pistas y calidad",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Audio y resolución de este contenido",
                            color = Color(0xFF8F9DAA),
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (!state.hasChoices) {
                        Text(
                            text = "Este contenido no ofrece más pistas de audio ni calidades.",
                            color = Color(0xFFAFC0CE),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }

                    if (state.hasAudioChoices) {
                        TrackSectionHeader(
                            icon = Icons.Default.Audiotrack,
                            title = "Audio",
                            primaryColor = primaryColor
                        )
                        TrackChoiceRow(
                            title = "Automática",
                            detail = state.currentAudioLabel,
                            selected = state.audioAutomatic,
                            focusKey = "audio:auto",
                            initialFocusKey = initialFocusKey,
                            focusRequester = focusRequester,
                            primaryColor = primaryColor,
                            onFocused = { focusedKey = it },
                            focused = focusedKey == "audio:auto",
                            onClick = { onSelectAudio(null) }
                        )
                        state.audio.forEach { option ->
                            val key = "audio:${option.groupIndex}:${option.trackIndex}"
                            TrackChoiceRow(
                                title = option.title,
                                detail = option.detail,
                                selected = !state.audioAutomatic && option.selected,
                                focusKey = key,
                                initialFocusKey = initialFocusKey,
                                focusRequester = focusRequester,
                                primaryColor = primaryColor,
                                onFocused = { focusedKey = it },
                                focused = focusedKey == key,
                                onClick = { onSelectAudio(option) }
                            )
                        }
                    }

                    if (state.hasAudioChoices && state.hasVideoChoices) {
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                    if (state.hasVideoChoices) {
                        TrackSectionHeader(
                            icon = Icons.Default.HighQuality,
                            title = "Calidad de vídeo",
                            primaryColor = primaryColor
                        )
                        TrackChoiceRow(
                            title = "Automática",
                            detail = state.currentQualityLabel,
                            selected = state.videoAutomatic,
                            focusKey = "video:auto",
                            initialFocusKey = initialFocusKey,
                            focusRequester = focusRequester,
                            primaryColor = primaryColor,
                            onFocused = { focusedKey = it },
                            focused = focusedKey == "video:auto",
                            onClick = { onSelectVideo(null) }
                        )
                        state.video.forEach { option ->
                            val key = "video:${option.groupIndex}:${option.trackIndex}"
                            TrackChoiceRow(
                                title = option.title,
                                detail = option.detail,
                                selected = !state.videoAutomatic && option.selected,
                                focusKey = key,
                                initialFocusKey = initialFocusKey,
                                focusRequester = focusRequester,
                                primaryColor = primaryColor,
                                onFocused = { focusedKey = it },
                                focused = focusedKey == key,
                                onClick = { onSelectVideo(option) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    val closeKey = "close"
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .then(
                                if (initialFocusKey == closeKey) {
                                    Modifier.focusRequester(focusRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .onFocusChanged { if (it.isFocused) focusedKey = closeKey }
                            .border(
                                width = if (focusedKey == closeKey) 2.dp else 0.dp,
                                color = if (focusedKey == closeKey) primaryColor else Color.Transparent,
                                shape = RoundedCornerShape(8.dp)
                            )
                    ) {
                        Text("Cerrar", color = primaryColor, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackSectionHeader(
    icon: ImageVector,
    title: String,
    primaryColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = primaryColor,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.size(6.dp))
        Text(
            text = title,
            color = primaryColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TrackChoiceRow(
    title: String,
    detail: String?,
    selected: Boolean,
    focusKey: String,
    initialFocusKey: String,
    focusRequester: FocusRequester,
    primaryColor: Color,
    focused: Boolean,
    onFocused: (String) -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (selected) primaryColor.copy(alpha = 0.14f) else Color.Transparent
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) primaryColor else Color.Transparent,
                shape = RoundedCornerShape(9.dp)
            )
            .then(
                if (focusKey == initialFocusKey) Modifier.focusRequester(focusRequester)
                else Modifier
            )
            .onFocusChanged { if (it.isFocused) onFocused(focusKey) }
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Visual only: the whole row is the single focus target, so the D-pad
        // highlight and OK always act on the row (no focusable radio inside).
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = primaryColor,
                unselectedColor = Color(0xFF5E6D7D)
            )
        )
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = title,
                color = if (selected) primaryColor else Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    color = Color(0xFF8F9DAA),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
