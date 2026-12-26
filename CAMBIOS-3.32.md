# 3.32 - Aviso 4K antes de reproducir y selector de audio/calidad

## Aviso 4K (abrir con otra app)

### Problema

En algunos TV box (RK3576 incluido) abrir un stream 4K sigue cerrando la app
aunque el reproductor interno ya limite memoria y no use decodificación por
software (3.31). La app solo detectaba el 4K tarde (`onTracksChanged` /
`onVideoSizeChanged`), cuando el decodificador ya estaba preparado.

## Solución

Compuerta 4K **antes** de crear/adjuntar el decodificador. Si la fuente es 4K
se muestra un aviso con tres acciones:

- **Abrir con otra app** (opción principal, foco inicial): entrega la URL a
  `ExternalPlayerManager.open(..., manual = true)` (VLC, XPlayer, MX Player…).
- **Intentar aquí**: reproduce con el reproductor interno bajo responsabilidad
  del usuario (se recuerda para reinicios internos).
- **Cancelar**: deja el reproductor detenido.

### Detección (`data/player/FourKGate.kt`)

- Etiquetas en nombre, categoría y URL: `4K`, `UHD`, `UHD4K`, `2160p`,
  `4320p`, `8K`, `3840x2160` como tokens completos (evita falsos positivos
  como "4Kids").
- Playlists HLS: `RESOLUTION=WxH` con `PlaybackTuning.is4kVideo` o variantes
  de un master playlist con marca 4K en su URL.
- Sondeo corto del master (timeouts 2 s / call 3-4 s) solo para URLs HLS
  (`.m3u8`/`.m3u`) sin etiqueta 4K. Si el sondeo falla, el stream sigue el
  camino normal (nunca bloquea).

### IPTV / mini-reproductor (`SmartPlayerManager`)

- `playStream(..., category, skipFourKWarning)` comprueba el 4K antes de
  `attachCurrentMedia`. Mientras sondea, el stream anterior sigue vivo y sus
  eventos/errores se ignoran; si es 4K se detiene y se expone `fourKPrompt`.
- `continueFourKPlayback()`, `openFourKExternal()`, `cancelFourKPlayback()`.
- `setBufferMode` no reaprovecha la compuerta si hay un aviso pendiente;
  `resumePlayback`/`play` repiten la comprobación si hace falta.
- Si la app pasa a segundo plano durante el sondeo no se crea el decodificador;
  al pulsar Play se reanuda. `release()` (desde `MainActivity.onDestroy`)
  cancela sondeos y limpia el aviso.
- El diálogo Compose (`ui/components/FourKWarningDialog.kt`) se muestra a nivel
  de `MainApp`, por encima del catálogo, el mini-reproductor y el
  reproductor a pantalla completa. Al abrir fuera o cancelar también se cierra
  la pantalla completa.

### Reproductor nativo (`NativeHlsActivity`)

- `NativeStreamCandidate.is4k` y `UnlimplayResolver.NativeStream.is4k`:
  `NativeHlsResolver.analyzeLadder` (sin descargas extra) y
  `UnlimplayResolver` marcan las variantes 4K y los masters que las ofrecen.
- La activity no llama a `createPlayer()` hasta pasar la compuerta (en
  `onStart`/`recreatePlayer`); con 4K muestra un `AlertDialog` nativo con las
  mismas tres acciones (foco inicial en "Abrir con otra app") y no recrea el
  reproductor mientras el diálogo está visible.
- Tras "Intentar aquí" se permite el reintento interno/bajada de calidad sin
  volver a preguntar.

## Selector de pista de audio y calidad de vídeo

La app no tenía ninguna forma de elegir entre las pistas de audio ni entre las
variantes de calidad que ofrecen las fuentes (Magis/NovaTV, IPTV, masters HLS
con audio separado, embeds nativos). Ahora el reproductor interno lo permite sin
cambiar el resto de la interfaz.

### Lógica común (`data/player/PlayerTrackOptions.kt`)

- Construye el estado a partir de `Tracks` + `player.trackSelectionParameters.overrides`:
  - **Audio**: pistas de grupos de audio soportados por el dispositivo
    (`isTrackSupported`); etiqueta con idioma (`spa`/`es` → "Español",
    `eng` → "Inglés"…), `label` del manifiesto si aporta algo distinto, códec
    (AAC, Dolby Digital, Dolby Digital Plus, MP3, Opus, MP2…) y canales
    (Mono/Estéreo/5.1/7.1).
  - **Calidad de vídeo**: variantes de los grupos de vídeo soportados,
    ordenadas de mayor a menor (altura, anchura, bitrate), con etiqueta
    "4K"/"8K"/"1080p"/"720p"… y detalle "HEVC · 20 Mbps".
  - Solo se muestran variantes que caben en el límite activo del reproductor
    (`VideoLimits`: 1080p en equipos sin 4K, `fullHdLimits` tras un error de
    decodificador o en el modo reducido de `NativeHlsActivity`). Si ninguna
    cabe, se listan todas igual que hace `setExceedVideoConstraintsIfNecessary`.
  - Si ExoPlayer tiene varias variantes seleccionadas en modo adaptativo, solo
    la de mayor calidad se marca como actual.
- "Automática" = `clearOverridesOfType(tipo)`; elegir una pista/variante =
  `setOverrideForType(TrackSelectionOverride(grupo, índice))`, que ExoPlayer
  aplica en caliente (en HLS un máster con audio separado cambia solo la
  rendición de audio o la variante de vídeo; en variantes multiplexadas la
  calidad mueve el conjunto). `overrideFor(...)` rechaza opciones caducadas,
  de otro tipo, no soportadas o por encima del límite activo, así que el
  selector manual nunca se salta el aviso 4K ni la bajada a 1080p.

### IPTV / Magis (`SmartPlayerManager` + `FullscreenPlayerScreen`)

- `SmartPlayerManager` guarda `currentTracks`, `activeLimits` y expone
  `tracksState: StateFlow<PlayerTracksState>`; `selectAudioTrack(opcion)` y
  `selectVideoTrack(opcion)` (null = Automática). `onTracksChanged` refresca el
  estado. Al adjuntar una fuente nueva (cambio de canal, servidor de respaldo,
  reintento, salida del aviso 4K) se limpian los overrides y se vuelve a
  Automática; al liberar el reproductor el estado queda vacío.
- `FullscreenPlayerScreen`: nuevo botón "Pistas" (icono Tune) en la barra
  inferior, entre "Otra app" y "Sin barras negras", accesible con el D-pad
  (quinta columna de la fila inferior). La insignia "HD" pasa a mostrar la
  calidad actual ("1080p", "4K"…) cuando se conoce.
- `ui/components/TrackSelectionDialog.kt` (Compose): secciones "Audio" y
  "Calidad de vídeo" con "Automática" + opciones; cada sección solo aparece si
  tiene más de una opción. Foco inicial en la opción en uso, fila completa como
  único objetivo de foco (radio solo visual) para el mando, cierre con Atrás o
  "Cerrar". Si no hay alternativas, muestra un aviso. Mientras el diálogo está
  abierto no se ocultan los controles y al cerrarlo el foco vuelve al vídeo.

### Reproductor nativo de embeds (`NativeHlsActivity`)

- Guarda `currentTracks`/`activeLimits`; usa la misma política
  `PlayerTrackOptions` y añade un botón "Pistas" a la barra superior (junto a
  Compartir, Ajustar y Otra app).
- `AlertDialog` nativo con `RadioGroup` por sección (solo las que tienen
  alternativas), scroll limitado al 60 % de la pantalla, foco inicial en la
  opción actual y cierre con "Cerrar"/Atrás. Se cierra al salir a segundo plano
  o recrear el reproductor; no se abre con el aviso 4K visible. Tras "Intentar
  aquí" las variantes 4K se ofrecen si el límite activo las permite; tras una
  bajada a 1080p quedan ocultas.

## Versión

- `versionCode = 135`, `versionName = "3.32"`.
- `dist/update.json` **no** se ha modificado (no se publica nada sin
  confirmación).

## Archivos

- `app/src/main/java/com/example/data/player/FourKGate.kt` (nuevo)
- `app/src/main/java/com/example/data/player/PlayerTrackOptions.kt` (nuevo)
- `app/src/main/java/com/example/data/player/SmartPlayerManager.kt`
- `app/src/main/java/com/example/ui/components/FourKWarningDialog.kt` (nuevo)
- `app/src/main/java/com/example/ui/components/TrackSelectionDialog.kt` (nuevo)
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ui/screens/FullscreenPlayerScreen.kt`
- `app/src/main/java/com/example/ui/screens/TelevisionScreen.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeStreamCandidate.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/test/java/com/example/FourKGateTest.kt` (nuevo)
- `app/src/test/java/com/example/PlayerTrackOptionsTest.kt` (nuevo)
- `app/build.gradle.kts`

## Verificación

- `gradlew :app:testDebugUnitTest`: **BUILD SUCCESSFUL**, 22 suites, 144
  pruebas, 0 fallos. Incluye `FourKGateTest` (8: etiquetas, falsos positivos,
  masters 4K/1080p, media playlists, config inline y URLs HLS) y
  `PlayerTrackOptionsTest` (14: etiquetas de audio/calidad, pistas no
  soportadas, orden, límites 1080p/4K, variante seleccionada, overrides y
  rechazo de opciones fuera de límite, `fitsLimits`, idiomas y casos sin
  alternativas).
- `gradlew :app:assemblePerf`: **BUILD SUCCESSFUL** (R8 + lint vital).
- APK de prueba (firmado con `debug.keystore`,
  `CN=Android Debug, O=Android, C=US`):
  `app/build/outputs/apk/perf/app-perf.apk` - `com.aistudio.blooderstv.kjmnqx`,
  versionCode 135, versionName 3.32, 12 870 578 bytes, SHA-256
  `00c48616033896e9401836597bb3e1a4203278f4954ef368a15e8e117bab6408`.
  `dist/update.json` sin cambios.
- Sin TV box ni emulador conectado: quedan pendientes de probar en el equipo
  la reproducción 4K real, el aviso (D-pad, foco inicial, apertura con
  VLC/XPlayer) y el cambio en caliente de pista de audio/calidad con el mando
  (tanto en el reproductor de IPTV/Magis como en el nativo de embeds).
