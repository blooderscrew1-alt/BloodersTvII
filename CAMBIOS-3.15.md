# 3.15 — 4K seguro en TV box: sin cierres y con calidad adaptada al equipo

## Problema
En TV box, al reproducir contenido 4K la app se cerraba automáticamente. Había
tres causas combinadas:

1. `NativeHlsResolver` elegía **siempre** la variante de mayor banda ancha del
   master HLS (la 4K si existía) sin mirar si el equipo podía decodificarla.
2. `NativeHlsActivity` (reproductor nativo de proveedores) creaba ExoPlayer
   **sin** `PlaybackTuning`: sin selector de códecs hardware-first, sin
   `setEnableDecoderFallback(true)`, sin límites de resolución por dispositivo
   y sin cambio de refresco solo si es seamless.
3. Si el decodificador hardware fallaba (HEVC 10-bit/HDR, perfiles no
   soportados, poca RAM), no había reintento a 1080p ni a decodificación por
   software; el fallo nativo de `MediaCodec`/OOM podía tumbar el proceso. En
   modo embed, un WebView 4K sin memoria también cerraba la app porque no se
   manejaba `onRenderProcessGone`.

## Fix 1 — Selección de variante HLS según el dispositivo
- `NativeHlsResolver` ahora acepta `PlaybackTuning.VideoLimits` en `resolve`,
  `resolveTmdbEmbed` y `extractBestVariantFromText`.
- `parseVariants` + `chooseVariant` eligen la mejor variante que quepa en
  resolución y bitrate del equipo (1080p en TV box sin 4K); si ninguna cabe
  (master solo 4K) se elige la más ligera para intentar reproducir igualmente.
- Sin límites (`null`) se conserva el comportamiento anterior de "mayor
  bandwidth", por compatibilidad con pruebas y llamadas existentes.
- `PlayerWebActivity`, `TmdbEmbedDetailScreen` y `UnlimplayResolver` pasan los
  límites reales del dispositivo.

## Fix 2 — Reproductor nativo con el mismo tuning que IPTV
- `NativeHlsActivity` usa `DefaultRenderersFactory` con
  `setEnableDecoderFallback(true)` y `PlaybackTuning.codecSelector()`,
  `PlaybackTuning.trackSelector(this, limits)` y
  `C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS`.
- Ante un error de decodificador (`PlaybackTuning.isDecoderError`):
  1. si el equipo es 4K, baja a 1080p (`fullHdLimits()`) y recrea el player;
  2. si sigue fallando, reintenta con decodificador por software;
  3. después continúa el reintento normal con cabeceras alternas y, si no,
     muestra el error en pantalla con opción a «Otra app» (nunca cierra).
- `prepare()`, `release()` y la creación del player están protegidos con
  `try/catch`/`runCatching`.

## Fix 3 — IPTV (`SmartPlayerManager`) con red de seguridad 4K
- Ante error de decodificador, recrea el player con tope 1080p y luego con
  decodificador por software, conservando posición y fuente alternativa.
- `attachCurrentMedia`, `releasePlayer` y el cálculo de posición protegidos.

## Fix 4 — WebView 4K sin tumbar la app
- `PlayerWebActivity` y `EmbedPreviewView` implementan `onRenderProcessGone`:
  si el renderer del WebView muere por memoria, se destruye el WebView, se
  muestra un aviso y se vuelve a la app en lugar del cierre automático.
- `PlaybackTuning.supports4kDecoder()` comprueba también H.264 y VP9 además de
  HEVC/AV1, y `isDecoderError` incluye recursos de decodificación reclamados.

## Archivos
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/data/player/SmartPlayerManager.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/webplayer/EmbedPreviewView.kt`
- `app/src/main/java/com/example/ui/screens/TmdbEmbedDetailScreen.kt`
- `app/src/main/AndroidManifest.xml`
- `app/src/test/java/com/example/data/nativeplayer/NativeHlsResolverM3u8Test.kt`

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (incluye pruebas nuevas de elección
  de variante 1080p/4K y masters solo 4K).
- `assemblePerf`: **BUILD SUCCESSFUL**; APK copiado a
  `dist/BloodersTv-II-v3.15.apk`.
