package com.example.ui.components

import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.player.ExternalPlayerManager

/**
 * In-app picker for the secondary player.
 *
 * Unlike Android's chooser, this dialog does not launch the selected app (the
 * old flow opened a fake sample video as soon as the user tapped a player) and
 * it lists players that do not advertise HTTP support, such as XPlayer.
 */
@Composable
fun ExternalPlayerPickerDialog(
    context: Context,
    primaryColor: Color,
    /** True for the "Manualmente" option: saved app only opens from "Otra app". */
    manualOnly: Boolean = false,
    onDismiss: () -> Unit
) {
    val players = remember(context) { ExternalPlayerManager.installedPlayers(context) }
    var manualPackage by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0B1319), RoundedCornerShape(14.dp))
                .border(1.dp, Color(0xFF22313F), RoundedCornerShape(14.dp))
                .padding(16.dp)
        ) {
            Text(
                text = "Reproductor externo",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (manualOnly) {
                    "Modo manual: la app se abrirá solo cuando pulses «Otra app» en el reproductor."
                } else {
                    "Se listan las apps instaladas que reproducen video. " +
                        "Elegir aquí no abre ningún video; solo guarda la app."
                },
                color = if (manualOnly) Color(0xFFFFB300) else Color(0xFF8F9DAA),
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (players.isEmpty()) {
                Text(
                    text = "No se encontraron reproductores instalados. Instala XPlayer, " +
                        "VLC o MX Player, o escribe su paquete abajo.",
                    color = Color(0xFFFFB300),
                    fontSize = 11.sp
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(players, key = { it.packageName }) { player ->
                        var focused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (focused) Color(0xFF1A2634) else Color(0xFF121B24))
                                .border(
                                    width = if (focused) 1.5.dp else 0.dp,
                                    color = if (focused) primaryColor else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .onFocusChanged { focused = it.isFocused }
                                .clickable {
                                    ExternalPlayerManager.save(
                                        context,
                                        player.copy(manualOnly = manualOnly)
                                    )
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = player.label,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = player.packageName,
                                    color = Color(0xFF6F8494),
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = manualPackage,
                onValueChange = {
                    manualPackage = it
                    error = null
                },
                label = { Text("Paquete manual (ej. video.player.videoplayer)", fontSize = 9.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = primaryColor,
                    unfocusedBorderColor = Color(0xFF2A3948),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            )
            error?.let {
                Text(text = it, color = Color(0xFFFF5252), fontSize = 10.sp)
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val saved = ExternalPlayerManager.savePackage(
                            context,
                            manualPackage,
                            manualOnly = manualOnly
                        )
                        if (saved != null) {
                            onDismiss()
                        } else {
                            error = "Ese paquete no está instalado."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Guardar paquete", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        ExternalPlayerManager.clear(context)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1E2833),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Preguntar siempre", fontSize = 10.sp)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Cerrar",
                color = Color(0xFF8F9DAA),
                fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.End)
                    .clickable { onDismiss() }
                    .padding(6.dp)
            )
        }
    }
}
