# 3.22 — Corregido el bloqueo del reproductor nativo en 3.21

## Causa
Los cambios de 3.21 introdujeron tres cosas que impedían que el reproductor
nativo llegara a reproducir:

1. `PlaybackTuning.maxQualityLimits()` usaba `Int.MAX_VALUE` en resolución,
   bitrate y fps, valores extremos que el selector de pistas de ExoPlayer no
   maneja bien y dejaban el video sin pista válida.
2. `PlaybackTuning.trackSelector` forzaba `setForceHighestSupportedBitrate(true)`,
   cambiando la selección de pistas de forma incompatible con algunos streams.
3. `preferConcreteVariant` se aplicaba también a TukiPlay. Ese enlace es un
   proxy que exige la cookie de sesión de `/edge-data`; probarlo sin cookie
   devolvía una variante concreta inválida y ExoPlayer se quedaba cargando
   hasta agotar el watchdog y mostrar «Renovando enlace...».

## Correcciones
- `maxQualityLimits()` vuelve a los límites seguros de 3.17/3.20:
  7680×4320, 500 Mbps y 120 fps (sin tope real para 4K/8K).
- Se elimina `setForceHighestSupportedBitrate(true)` del track selector.
- TukiPlay vuelve a conservar su proxy/CDN tal cual (sin convertirlo a variante
  concreta); el resto de fuentes mantiene la variante de mayor calidad como
  primer candidato y el máster original como respaldo.
- Se mantienen el resto de mejoras: calidad máxima siempre activa en el
  reproductor nativo, elección por mayor resolución/bitrate y bajada segura a
  1080p/software solo si el decodificador falla.

## Archivos
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/build.gradle.kts` (`versionCode = 125`, `versionName = "3.22"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.22.apk` (12 837 394 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 125`,
  `versionName = "3.22"`.
- SHA-256 del APK:
  `B8BCF890C852511188F08C418D488D8C92DC978D87D0E1B94C6844B188AB1422`.
