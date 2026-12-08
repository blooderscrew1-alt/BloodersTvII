# 3.07 — Reproducción 4K fluida y sin saltos

## Diagnóstico
Un 4K de IPTV puede dar tirones por tres causas distintas, no una:

1. **Decodificación por software o decodificador equivocado.** Un 4K HEVC a
   50 Mbps no se puede decodificar en tiempo real por CPU; si el equipo elige
   un decodificador lento o falla el preferido, el vídeo cae frames.
2. **Desajuste de frecuencia (judder).** Una película a 24 fps en un panel a
   60 Hz se muestra con *3:2 pulldown*: no hay buffering, pero la imagen
   “salta”. Es el caso típico de “se ve entrecortado pero no carga”.
3. **Reproducir una variante que el equipo no puede con su memoria.** Un
   equipo de 1–2 GB con 4K HDR acaba rebufferizando cada pocos segundos.

## Cambios

### Decodificador
- `DefaultRenderersFactory` con **fallback de decodificador** activado: si el
  decodificador HEVC preferido falla, ExoPlayer prueba el siguiente en vez de
  congelar la imagen.
- Selector de códecs propio que **ordena primero los decodificadores por
  hardware**; así se evita que una caja elija un decodificador software lento.

### Frecuencia de refresco
- `ExoPlayer.Builder.setVideoChangeFrameRateStrategy(
  VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)`.
  El panel cambia a 24/25/50/60 Hz cuando el cambio es transparente, lo que
  elimina el judder sin parpadeos. Si el cambio no es seamless, se mantiene la
  frecuencia actual.

### Selección de calidad según el equipo
- Nuevo `PlaybackTuning` que consulta `MediaCodecList` y `ActivityManager`:
  - 4K HEVC/AV1 **por hardware** + no low-RAM + ≥1.5 GB RAM → techo
    3840×2160, 90 Mbps, 60 fps.
  - Cualquier otro caso → techo **1920×1080**, 16 Mbps, 60 fps.
- `DefaultTrackSelector` aplica ese techo, así que en un equipo sin 4K
  ExoPlayer elige la variante 1080p del máster en vez de intentar 4K y
  rebufferizar. Si el máster solo tiene 4K, se permite exceder el límite como
  último recurso (`setExceedVideoConstraintsIfNecessary(true)`) para no dejar
  la pantalla en negro.
- `setAllowVideoNonSeamlessAdaptiveness(true)` permite bajar de resolución sin
  reiniciar el decodificador; no se habilita la mezcla de códecs (H.264/HEVC)
  a mitad de reproducción para evitar reinit y tirones.

### Red y errores
- `DefaultLoadErrorHandlingPolicy`: **8 reintentos en vivo** (antes el fallo
  de un solo segmento se mostraba como corte) y 3 en VOD.
- Se conservan los timeouts, el cambio de User-Agent alterno y la caché
  desactivada para vivo.

### Interfaz
- Ajustes → Buffer muestra el diagnóstico del equipo:
  “4K compatible · HEVC por hardware · hasta 3840×2160” o
  “Equipo sin 4K por hardware · se reproducirá 1080p fluido automáticamente”.

## Nota honesta
Ningún software puede decodificar 4K HEVC por CPU de forma fluida. En equipos
sin decodificador 4K la app ahora **baja a 1080p automáticamente** para que se
vea fluido; el 4K real queda para equipos con hardware compatible.

## Verificación
- 5 pruebas nuevas de la política de capacidades (4K, low-RAM, sin decodificador,
  poca RAM, 60 fps en 1080p).
- `testDebugUnitTest` y `assembleRelease` ejecutados.
- APK firmado solo v2 con el mismo certificado que 2.95–3.06.

## Referencias consultadas
- Track selection (media3): https://developer.android.com/media/media3/exoplayer/track-selection
- Frame-rate strategy en el builder de ExoPlayer (PR de Expo):
  https://github.com/expo/expo/pull/52545
- Refresh rate switching en Google TV (Emby):
  https://emby.media/community/topic/126348-refresh-rate-switching-google-tv/
