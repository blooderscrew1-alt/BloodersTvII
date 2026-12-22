# 3.14 — TukiPlay: reproducir con el nuevo Clean Player (embed y nativo)

## Por qué TukiPlay dejó de reproducir
TukiPlay rediseñó por completo su embed a un **“Clean Player” (PelixPlay)**
cliente 100 % en JS: la página `/embed/movie/{id}` ya no contiene un `.m3u8`
directo. Ahora carga hls.js + Plyr, lee `window.PELIX_CONFIG` y resuelve el
stream real con un **POST a `/edge-data`** (token de corta validez + el `link`
base64 del servidor). El stream se sirve desde CDNs ajenos (`vimeos`,
`acek-cdn`, …) a través de un **proxy de misma‑origen** (`/clean-player/stream/s_…`)
que exige la cookie de sesión que ese POST coloca.

Se reprodujo en **BlueStacks** (app instalada 3.13): al abrir un título de
TukiPlay la app quedaba en `PlayerWebActivity` con el área de video
**negra** (`MediaSession` decía *playing* pero `buffered=0`): se creó el
`<video>`, se llamó a `play()`, pero los segmentos nunca llegaban.

## Fix 1 — Modo embed (WebView), el que usas por defecto
El modo por defecto de TukiPlay es **embed**. El problema: `onPageFinished`
inyecta **taps sintéticos** sobre el player (`tapCenter()` a los 1.8 s y
`tapSkipArea()` repetidos) para los proveedores que necesitan un toque para
arrancar. Unlimplay/Vimeus ya los esquivan. El nuevo player de TukiPlay
**autoplaya solo** y su video se pausa con un toque en el centro / se tocan sus
propios controles en la esquina.

- Se añade el flag `tukiplayEmbedMode` (detectado por URL → `TUKIPLAY`).
- En `onPageFinished`, cuando `tukiplayEmbedMode` está activo se **omiten**
  `tapCenter()` y `tapSkipArea()`: se deja correr la página sin intervención,
  igual que Unlimplay/Vimeus.

## Fix 2 — Modo nativo
Antes `resolveTukiFromHtml` solo parseaba `PELIX_CONFIG`, descargaba los
`play` (páginas `clean-player`) y extraía el primer `.m3u8` → una URL del CDN
que **devuelve 403** sin el flujo de resolución.

- Ahora `resolveTukiFromHtml` sigue el protocolo real de `pelixplay.js`:
  1. parsea `PELIX_CONFIG` (token/validtime + servidores);
  2. elige servidor igual que la web (Latino/ES preferido, los “live” antes que
     `vimeos`, por `popular`/`picks`);
  3. hace **POST form‑urlencoded a `/edge-data`** con
     `{ streaming: link, validtime, token }` usando un cliente con
     **cookie jar** en memoria (opcional `warmProxy` para “templar” el proxy y
     que ExoPlayer no reciba un 403 en su primera petición);
  4. devuelve `stream_url` (proxy de misma‑origen) o `cdn_url` (CDN) como stream.
- Si no hay token/validtime o el `/edge-data` falla, se conserva el fallback
  anterior (parseo de URLs directas) para no romper versiones viejas.

## Archivos
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`

## Verificación
- `compilePerfKotlin`: **BUILD SUCCESSFUL** (Java 21).
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (siguen pasando las pruebas
  existentes, incluida `TmdbEmbedSourceRoutingTest` con la URL de TukiPlay).
- El flujo `POST /edge-data` replicado en vivo devuelve `codigo:200` con
  `stream_url`/`cdn_url` jugables siguiendo este mismo protocolo.