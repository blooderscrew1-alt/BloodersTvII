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
import androidx.compose.material.icons.filled.Dns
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.player.PlayerServerOption

/**
 * Server selector for the in-app player: lists the primary URL and every
 * mirror/backup offered by the selected source. The current server gets the
 * initial focus so the remote's OK/arrows work without touching the screen.
 */
@Composable
fun ServerSelectionDialog(
    options: List<PlayerServerOption>,
    primaryColor: Color,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val currentKey = options.firstOrNull { it.isCurrent }?.let { "server:${it.index}" }
        ?: options.firstOrNull()?.let { "server:${it.index}" }
        ?: "close"
    LaunchedEffect(options.size) {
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
                        imageVector = Icons.Default.Dns,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Column {
                        Text(
                            text = "Servidores",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Elige desde qué servidor reproducir",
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
                    if (options.size <= 1) {
                        Text(
                            text = options.firstOrNull()?.let {
                                "Esta fuente solo ofrece un servidor:\n${it.name}"
                            } ?: "Esta fuente no ofreció servidores.",
                            color = Color(0xFFAFC0CE),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                    options.forEach { option ->
                        val key = "server:${option.index}"
                        val rowModifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (option.isCurrent) primaryColor.copy(alpha = 0.14f)
                                else Color.Transparent
                            )
                            .border(
                                width = if (focusedKey == key) 2.dp else 1.dp,
                                color = if (focusedKey == key) primaryColor else Color.Transparent,
                                shape = RoundedCornerShape(9.dp)
                            )
                            .then(
                                if (key == currentKey) Modifier.focusRequester(focusRequester)
                                else Modifier
                            )
                            .onFocusChanged { if (it.isFocused) focusedKey = key }
                            .clickable { onSelect(option.index) }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                        Row(
                            modifier = rowModifier,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = option.isCurrent,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = primaryColor,
                                    unselectedColor = Color(0xFF5E6D7D)
                                )
                            )
                            Column(modifier = Modifier.padding(start = 4.dp)) {
                                Text(
                                    text = option.name,
                                    color = if (option.isCurrent) primaryColor else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (option.isCurrent) {
                                    Text(
                                        text = "En reproducción",
                                        color = Color(0xFF9AA8B6),
                                        fontSize = 11.sp
                                    )
                                }
                            }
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
                                if (currentKey == closeKey) {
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
