# 3.29 — Fin de las cargas infinitas en el reproductor nativo (bajada adaptativa)

## Causa
Desde 3.19 `PlaybackTuning.trackSelector` desactiva la adaptación entre
variantes no uniformes (`setAllowVideoNonSeamlessAdaptiveness(false)`) para
evitar fotogramas verdes al reinicializar el decodificador. Además, desde 3.26
los másters HLS con **audio separado** (por ejemplo `mmv.php` de Unlimplay) se
reproducen con la URL del máster para no perder el sonido, y suponen un flujo
adaptativo con varias calidades (720p/480p/360p).

Con esa combinación ExoPlayer quedaba **fijado en la variante más alta** del
máster. Si la conexión o el CDN no sostienen ese bitrate (los segmentos de
720p de ese máster pesan ~2,7 MB cada 5 s y el servidor tarda ~2 s por
petición), el búfer se vacía una y otra vez: el vídeo se ve congelado con el
spinner de carga y solo el watchdog de 20 s intentaba cambiar de candidato.
El resultado era el vaivén de «cargando» constante.

## Correcciones
- **`PlaybackTuning.trackSelector`** acepta `allowVideoAdaptation`
  (por defecto `false`, sin cambios para IPTV):
  - El **reproductor nativo** (`NativeHlsActivity`) lo activa, de modo que en
    un máster adaptativo ExoPlayer puede bajar de 720p a 480p/360p cuando la
    red no aguanta la calidad máxima, en lugar de quedarse cargando.
  - Los candidatos de variante fija (`quality`) son listas de una sola
    rendición, así que la adaptación no les afecta y se mantiene la escalera
    máxima → inferior → máster.
  - La adaptación entre códecs distintos sigue desactivada para reducir el
    riesgo de reinicios de `MediaCodec`.
- Pruebas nuevas en `TrackSelectorAdaptationTest`.

## Archivos
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/test/java/com/example/TrackSelectorAdaptationTest.kt`
- `app/build.gradle.kts` (`versionCode = 132`, `versionName = "3.29"`)

## Verificación
- Medición en vivo del máster con audio separado de Unlimplay (`mmv.php`,
  película 603): máster 720p/480p/360p; segmento de vídeo 720p ~2,7 MB en
  ~2,4 s y audio ~36 KB en ~1 s (el servidor tarda ~2 s por petición), por lo
  que en conexiones lentas el 720p fijo no se sostiene y sin adaptación el
  búfer se vacía de forma continua.
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (106 pruebas, 0 fallos, incluidas
  las nuevas de `TrackSelectorAdaptationTest`).
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.29.apk` (12 837 398 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 132`,
  `versionName = "3.29"`.
- SHA-256 del APK:
  `AADE1D76E598C8DFD94208D9F7C26125895DD33082576DE9407363105170568B`.
