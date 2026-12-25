# 3.31 - 4K sin cierres en TV box (RK3576): memoria acotada, hardware estricto y un solo decodificador

## Investigación

El cierre al reproducir películas 4K en algunos TV box (especialmente RK3576)
no era falta de soporte del equipo: la misma película se reproduce bien en otra
app. Las causas encontradas en la app eran tres y se sumaban:

1. **Memoria del búfer sin límite real en bytes.** Tanto `NativeHlsActivity`
   como `SmartPlayerManager` configuraban `DefaultLoadControl` con buffers de
   hasta 45-60 s y `setPrioritizeTimeOverSizeThresholds(true)`, que ignora el
   límite de tamaño. Un 4K HDR de 50-100 Mbps necesita 300-700 MB solo para
   muestras de vídeo; al abrir la película o durante una pequeña recarga el
   proceso moría por memoria (OOM/abort nativo), no por un error de ExoPlayer.
2. **Reintento de vídeo con decodificador por software.** Si el hardware
   rechazaba el 4K (perfil 10-bit/HDR, pico de bitrate...), `NativeHlsActivity`
   y `SmartPlayerManager` podían marcar `forceSoftwareDecoder` /
   `preferSoftwareDecoder` y reintentar el vídeo en CPU. Decodificar HEVC/AV1
   4K por software agota la memoria y tumba el proceso al instante en
   Rockchip/Amlogic. Además `currentVideoIs4k` solo se conocía tras
   `onTracksChanged`, así que un fallo temprano podía saltarse la protección.
3. **Dos decodificadores 4K vivos a la vez.** `MainActivity.onStop()` solo
   pausaba su `ExoPlayer`, sin liberar el `MediaCodec` ni sus buffers, cuando
   se abría el reproductor nativo o el web. El RK3576 tiene instancias de VPU
   limitadas: el segundo 4K (o la reconfiguración con el primero todavía vivo)
   provocaba el fallo nativo. Al volver, el `PlayerView` además seguía atado al
   reproductor liberado.

## Correcciones

### 1. Búfer acotado por bytes (`PlaybackTuning`)
- Nuevo `PlaybackTuning.loadControl(...)` y política pura
  `loadControlPolicy(...)`, usados por `NativeHlsActivity` y
  `SmartPlayerManager`:
  - tiempo máximo igual que antes (45 s / 25 s low-RAM) pero
    `setPrioritizeTimeOverSizeThresholds(false)` para que el límite de bytes
    se respete de verdad;
  - `setTargetBufferBytes`: **64 MB** en equipos normales y **24 MB** en
    low-RAM, y nunca más de ~1/8 (1/10 en low-RAM) del heap máximo del proceso
    (mínimo 12 MB);
  - búfer trasero reducido a 10 s / 5 s low-RAM.
  - En un 4K de 80 Mbps siguen cabiendo ~6 s en memoria normal (~2,4 s en
    low-RAM), suficiente para absorber cortes cortos del CDN sin acercarse al
    OOM.

### 2. Vídeo siempre por hardware, sin caídas a software
- `NativeHlsActivity`: eliminado el reintento con decodificador por software.
  Ante un error de decodificador baja a 1080p / siguiente variante de la
  escalera y, si sigue fallando, pasa al siguiente servidor o muestra el aviso
  con «Otra app». Ya no existe ninguna ruta que decodifique 4K por CPU.
- `SmartPlayerManager` (IPTV): igual; tras el intento a 1080p no repite la
  misma URL con reintentos genéricos, pasa a los servidores de respaldo o
  muestra el error.
- `PlaybackTuning.codecSelector`: preferencia estable por **Codec2**
  (`c2.rk.*`) antes que el OMX antiguo (`OMX.rk.*`) dentro del hardware, que
  es el camino que bloquea/crashea la VPU en Rockchip; el software de vídeo
  queda fuera de la selección normal.

### 3. Un único decodificador y liberación real al salir
- `SmartPlayerManager` expone `player: StateFlow<ExoPlayer?>` y
  `suspendForBackground()`: guarda la posición exacta y libera el decodificador
  y sus buffers nativos.
- `MainActivity.onStop()` llama a `suspendForBackground()` (antes `pause()`),
  de modo que al abrir `NativeHlsActivity` / `PlayerWebActivity` o salir al
  launcher no queda un 4K pausado ocupando la VPU. Al pulsar Play se reconstruye
  en la misma posición, conservando la calidad reducida si ya se había bajado a
  1080p.
- `VideoPlayerView` se reengancha al reproductor vivo mediante `LaunchedEffect`
  sobre ese `StateFlow`, evitando el `PlayerView` atado a un `ExoPlayer`
  liberado.
- `recreatePlayerAt()` usa `releasePlayer()` para mantener el estado de la UI y
  el flujo sincronizados.

### 4. Texto de Ajustes y versión
- Ajustes ya no menciona la bajada a software; explica la bajada a 1080p y el
  cambio de servidor.
- `versionCode = 134`, `versionName = "3.31"`.

## Archivos
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/data/player/SmartPlayerManager.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/ui/components/VideoPlayerView.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/test/java/com/example/PlaybackTuningTest.kt`
- `app/build.gradle.kts`
- `dist/BloodersTv-II-v3.31.apk`, `dist/update.json`

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (incluidas 5 pruebas nuevas de
  `PlaybackTuningTest`: presupuesto de bytes normal/low-RAM/heap pequeño,
  prioridad Codec2 > OMX > software en vídeo y orden de audio).
- `assemblePerf`: **BUILD SUCCESSFUL** (R8 + lint vital).
- APK copiado a `dist/BloodersTv-II-v3.31.apk` (12 854 270 bytes).
- `versionCode = 134`, `versionName = "3.31"`.
- SHA-256 del APK:
  `1cd01b9dd5a0eb86ebc9490cf18303ce72bc507e21db7d4597120f7f04e0e1e8`.
- `dist/update.json` actualizado con ese hash y tamaño.
- No hay TV box ni emulador conectado en este entorno: la comprobación en vivo
  en RK3576 (4K HDR/10-bit de alto bitrate, inicio y vuelta desde segundo plano)
  queda pendiente para el dispositivo.
