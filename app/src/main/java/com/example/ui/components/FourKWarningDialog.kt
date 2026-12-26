package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Warning shown before a 4K source is handed to the in-app decoder. On some TV
 * boxes opening a 4K stream closes the app, so the safe option (open with an
 * external player) is focused first and offered as the primary action.
 */
@Composable
fun FourKWarningDialog(
    title: String,
    primaryColor: Color,
    onOpenExternal: () -> Unit,
    onTryInApp: () -> Unit,
    onCancel: () -> Unit
) {
    val externalFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { externalFocus.requestFocus() }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Color(0xFF0F1722),
        title = {
            Text(
                text = "Stream 4K detectado",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        color = primaryColor,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 2
                    )
                }
                Text(
                    text = "Este contenido es 4K y puede cerrar la app en este dispositivo. " +
                        "Se recomienda abrirlo con otra app (VLC, XPlayer, MX Player…).",
                    color = Color(0xFFAFC0CE),
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onOpenExternal,
                modifier = Modifier.focusRequester(externalFocus)
            ) {
                Text(
                    text = "Abrir con otra app",
                    color = primaryColor,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = onTryInApp) {
                    Text("Intentar aquí", color = Color.White)
                }
                TextButton(onClick = onCancel) {
                    Text("Cancelar", color = Color(0xFFAFC0CE))
                }
            }
        }
    )
}
