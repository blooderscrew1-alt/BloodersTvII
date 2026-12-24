# 3.24 — El reproductor nativo vuelve a reproducir: bajada real por la escalera de calidades

## Causa
La implementación de «máxima calidad» (3.21) hacía que el resolvedor entregara
la variante más alta del máster (4K/HEVC o bitrate muy alto) como primer
candidato. En equipos o conexiones que no pueden con esa variante, ExoPlayer
falla al decodificar o se queda cargando. Las versiones 3.22 y 3.23 intentaron
bajar de calidad, pero el fallback estaba mal encadenado:

1. En 3.23, al reducir la calidad se saltaba directamente al máster del
   servidor y, con `reducedQuality = true`, `nextCandidateIndex` **omitía todas
   las variantes fijas restantes** (1080p, 720p...). Si el máster no se
   reproducía, nunca se probaba la variante inferior que antes sí funcionaba
   (la que usaba 3.20 con el tope de 1080p).
2. La reducción por atasco (watchdog) activaba a la vez cabeceras alternas
   (otro `Referer`/User-Agent), lo que puede hacer que el CDN rechace la
   petición; y el watchdog bajaba a 15 s, provocando saltos prematuros antes de
   que un enlace terminara de cargar.
3. La página actual de Unlimplay ya no publica `const EMBEDS`, sino
   `finalizePlayer({...})`. El resolvedor no la reconocía y solo usaba el
   primer `.m3u8` del HTML, perdiendo el resto de servidores/idiomas.

## Correcciones
- **Escalera secuencial de verdad** (`NativeHlsActivity`):
  - Candidatos por servidor: `variante máxima → siguientes variantes → máster`.
  - Ante un error de decodificador se pasa a la **siguiente variante inferior**
    (o al máster si ya no hay más) con el selector limitado a 1080p; ya no se
    salta ninguna variante.
  - Ante un error de red o un atasco del watchdog se abandona la variante fija
    pesada y se pasa a la siguiente de la escalera, sin cambiar las cabeceras.
  - Los enlaces directos y los másters conservan el reintento con cabeceras
    alternas antes de pasar al siguiente candidato, como en 3.20.
  - Al renovar el enlace con la calidad ya reducida se arranca un escalón por
    debajo de la variante máxima, no directamente en el máster.
  - Watchdog de atasco de vuelta a 20 s.
- **Unlimplay** (`UnlimplayResolver`):
  - `extractEmbeds` lee también `finalizePlayer({...})`, de modo que vuelven a
    usarse todos los servidores e idiomas (Latino/ES/sub) ordenados por calidad
    y el failover entre servidores funciona con la página actual.
  - Las sondas devuelven toda la escalera de variantes por servidor.
- Se mantiene la máxima calidad como primer intento para todas las fuentes
  (Unlimplay, Vimeus, FacilitoPlay, MovieMaster, TukiPlay y genéricos).

## Archivos
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/build.gradle.kts` (`versionCode = 127`, `versionName = "3.24"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.24.apk` (12 837 394 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 127`,
  `versionName = "3.24"`.
- SHA-256 del APK:
  `7370C5690455CA1549EAD2F5A1142971F0BBE4EFD2CEE94EF2CA4B88982C7192`.
