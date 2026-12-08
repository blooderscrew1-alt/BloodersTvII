# BloodersTv II 2.90 - Adultos separado y todos los botones alcanzables con el D-pad

## Qué cambia

### Sección Adultos: canales en vivo vs. películas y series

Antes, todo lo que se enviaba a **Adultos** desde Playlists → Editar lista
perdía su tipo original: el editor lo convertía a `ADULT` y la pantalla mostraba
una sola grilla mezclada.

Ahora la pestaña **Adultos** tiene dos secciones, cada una con su contador:

- **Canales en vivo**, con la etiqueta roja `EN VIVO`.
- **Películas y series**, con la etiqueta `VIDEO`.

Para lograrlo:

- `PlaylistItem` guarda `originalType` (el tipo que tenía antes de entrar a
  Adultos) y lo persiste en `user_channels.json`.
- `setCategoryType` / `setPlaylistItemsType` registran ese tipo al convertir a
  `ADULT` y lo limpian al salir de la sección.
- Las listas antiguas, que no tienen `originalType`, se clasifican una sola vez
  con una heurística por URL/duración (`/live/`, `.ts`, `.m3u8` → canal;
  `/movie/`, `.mp4`, `.mkv`, duración conocida → video).
- La reproducción respeta ese tipo: un canal adulto se abre como **en vivo**
  (sin barra de progreso, sin reanudar posición) y un video como VOD.

### Reproductor a pantalla completa: menú 100% navegable

El menú del reproductor nativo (`FullscreenPlayerScreen`) ya no depende de la
búsqueda de foco de Compose, que en muchos TV boxes dejaba botones inalcanzables
o cerraba el menú a mitad de la navegación.

- El contenedor conserva el foco y maneja el D-pad con un **índice de selección**
  por filas: **Atrás / Compartir** arriba, **Retroceder / Play-Pausa /
  Adelantar** al centro (solo VOD) y **Lista / Ajuste / Cerrar** abajo.
- Cada botón seleccionado se resalta con borde y fondo del color de acento; OK
  lo activa.
- Se eliminó el desplazamiento horizontal de la fila de acciones, que se comía
  las pulsaciones del control remoto.
- El menú se mantiene visible mientras se navega (solo se oculta tras 6 s sin
  actividad o al pulsar MENÚ/Atrás).
- La lista lateral de canales/episodios sigue usando el foco real de Compose.

### Reproductor web: barra superior navegable

La barra de `PlayerWebActivity` también usa ahora un índice de selección:

- **←/→** recorren sus botones (Volver, Recargar, Compartir, Puntero, Velocidad,
  Sin barras negras, Escritorio, PiP, Cerrar) y **OK** los activa.
- **↑/↓** o **MENÚ** devuelven el D-pad al video para buscar con ←/→.
- Se añadió **Sin barras negras** a la barra, así que el ajuste de pantalla ya es
  alcanzable con el control remoto sin depender del botón flotante.
- El botón flotante de ajuste queda como atajo táctil, sin robar el foco.
- El Activity deja de interceptar ←/→/OK mientras la barra está visible, por lo
  que ninguna pulsación se pierde al abrirla.

### Reproductor HLS nativo

En `NativeHlsActivity`, OK ya no se convierte en Play/Pausa cuando el foco está
en **Compartir**, **Ajustar** o en los controles de ExoPlayer: el botón enfocado
recibe la pulsación. Los botones superiores muestran un resaltado al enfocarse.

## Archivos principales

- `data/model/PlaylistItem.kt`
- `data/repository/IptvRepository.kt`
- `ui/screens/AdultScreen.kt`
- `ui/screens/FullscreenPlayerScreen.kt`
- `webplayer/PlayerWebActivity.kt`
- `player/NativeHlsActivity.kt`
- `ui/components/VideoFitDialog.kt`
