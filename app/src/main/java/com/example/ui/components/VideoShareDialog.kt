package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Small helper shared by the fullscreen players.
 *
 * "Compartir" opens the Android share sheet with the video address, and
 * "Abrir en pantalla completa" hands the URL to an external player/browser
 * (VLC, MX Player, Chrome...) which starts its own fullscreen window.
 */
fun shareVideoLink(context: Context, url: String, title: String) {
    if (url.isBlank()) return
    val text = if (title.isBlank()) url else "$title\n$url"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_SUBJECT, title.ifBlank { "Video" })
    }
    try {
        context.startActivity(
            Intent.createChooser(intent, "Compartir video")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No hay aplicaciones para compartir", Toast.LENGTH_SHORT).show()
    } catch (_: Throwable) {
        Toast.makeText(context, "No se pudo compartir el enlace", Toast.LENGTH_SHORT).show()
    }
}

fun openVideoFullscreen(context: Context, url: String) {
    if (url.isBlank()) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(
            Intent.createChooser(intent, "Abrir video en pantalla completa")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No hay un reproductor o navegador instalado", Toast.LENGTH_SHORT).show()
    } catch (_: Throwable) {
        Toast.makeText(context, "No se pudo abrir el video", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun VideoShareDialog(
    url: String,
    title: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0F1722),
        title = {
            Text(
                text = "Compartir video",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = title.ifBlank { "Video" },
                    color = Color(0xFFCCFF00),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2
                )
                Text(
                    text = "Comparte el enlace con otra persona o ábrelo en un reproductor externo a pantalla completa.",
                    color = Color(0xFFAFC0CE),
                    fontSize = 12.sp
                )
                Text(
                    text = url,
                    color = Color(0xFF6F8494),
                    fontSize = 10.sp,
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    shareVideoLink(context, url, title)
                    onDismiss()
                }
            ) {
                Text("Compartir", color = Color(0xFFCCFF00), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(
                    onClick = {
                        openVideoFullscreen(context, url)
                        onDismiss()
                    }
                ) {
                    Text("Abrir", color = Color.White)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancelar", color = Color(0xFFAFC0CE))
                }
            }
        }
    )
}
