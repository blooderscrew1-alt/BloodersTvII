# 3.02 — Reproductor nativo/Embed aplicado de verdad

## Fix principal
- La preferencia “Reproducción directa / Embed” de cada fuente ahora se aplica
  en **todos** los puntos de entrada, no solo en la pantalla de detalle:
  - FacilitoPlay, MovieMaster y TukiPlay se detectan también en enlaces
    profundos, historial y reproducción iniciada desde el reproductor web.
  - Unlimplay y Vimeus ya no entran en la ruta nativa cuando el ajuste dice
    “Embed”.
- Si el modo nativo está activo, se intenta primero la resolución del stream
  directo y solo se abre el embed cuando no existe enlace directo, mostrando
  un aviso claro.

## Resolutor HLS reforzado
- Soporta configs con claves `file`, `src`, `url`, `source`, `hls`,
  `playback_url`, `stream_url`, `embed_url` y `play`.
- Lee listas maestras `#EXT-X-STREAM-INF` y elige la variante de mayor
  ancho de banda/resolución.
- Resuelve URLs relativas contra la página del reproductor.
- Decodifica barras y entidades escapadas (`\/`, `\u002F`, `&amp;`, etc.).
- Mantiene el parseo dedicado de `PELIX_CONFIG` (TukiPlay) y el empaquetador
  de Vimeus.
- Unlimplay usa el mismo extractor cuando la página ya no trae el JSON
  `EMBEDS` clásico.

## Pruebas y compilación
- 54 tests unitarios OK.
- Release compilada y firmada con el mismo certificado que 2.95/3.01.
- Firma v2 únicamente; `minSdk 24`, `targetSdk 36`, paquete
  `com.aistudio.blooderstv.kjmnqx`.
- APK: `BloodersTvII-3.02.apk` (`versionCode 105`).
