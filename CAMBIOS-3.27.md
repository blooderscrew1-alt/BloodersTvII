# 3.27 — 4K de listas IPTV sin cierres de la app

## Causa
Al seleccionar una película 4K de una lista IPTV, ExoPlayer podía caer a un
decodificador por **software** (por ejemplo cuando el equipo no tiene
decodificador hardware HEVC 4K o el hardware rechaza el perfil 10-bit/HDR).
`setEnableDecoderFallback(true)` probaba automáticamente el decodificador
software incluido en `codecSelector`, y decodificar 4K HEVC/AV1 por CPU agota
la memoria del TV box y tumba el proceso: la app se cerraba al instante.

Además, la red de seguridad de `SmartPlayerManager` solo bajaba a 1080p si el
equipo se anunciaba como 4K (`fourKCapable`); en los demás casos pasaba
directamente a software, y tampoco impedía reintentar 4K por software cuando el
archivo es un 4K fijo sin variantes inferiores.

## Correcciones
- **`PlaybackTuning.codecSelector`**:
  - En reproducción normal solo ofrece decodificadores de vídeo por
    **hardware** (los de audio no cambian). Ya no hay caída automática y
    silenciosa a software dentro del 4K.
  - El decodificador por software solo se usa en el reintento explícito
    (`preferSoftware = true`).
- **`PlaybackTuning.isDecoderError`**: incluye
  `ERROR_CODE_DECODER_QUERY_FAILED`, que es el error que ExoPlayer emite
  cuando no hay decodificador hardware disponible para el códec.
- **Detección de 4K** (`PlaybackTuning.is4kVideo`, `onTracksChanged`):
  - `SmartPlayerManager` (IPTV) y `NativeHlsActivity` detectan si la pista de
    vídeo es 4K (UHD 3840×2160 o DCI 4096×2160).
- **`SmartPlayerManager` (IPTV)**:
  - Ante un error de decodificador siempre intenta primero el nivel 1080p
    (en HLS adaptativo elige la variante inferior; mantiene el hardware).
  - Nunca reintenta un 4K con decodificador por software: si el 4K fijo
    falla, continúa con servidores alternos/reintentos y muestra el error en
    pantalla con la opción «Otra app» en lugar de cerrar la app.
- **`NativeHlsActivity`** aplica la misma protección: no pasa a software
  mientras la pista actual sea 4K.
- Prueba nueva en `PlaybackTuningTest` para la detección de 4K.

## Archivos
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/data/player/SmartPlayerManager.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/test/java/com/example/PlaybackTuningTest.kt`
- `app/build.gradle.kts` (`versionCode = 130`, `versionName = "3.27"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (incluye la prueba nueva de
  detección de 4K; 16 clases de pruebas sin fallos).
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.27.apk` (12 837 398 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 130`,
  `versionName = "3.27"`.
- SHA-256 del APK:
  `EDEA87C5A36F5B2DFCEFD9EA25CB5E12E6E5322A258B2AC797ED53135ADB206D`.
