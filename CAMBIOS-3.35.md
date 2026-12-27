# 3.35 - Reproducción directa desde la búsqueda unificada, VISTO y estabilidad del reproductor nativo

## Búsqueda unificada: sin pantalla de detalle intermedia

- Antes, al elegir una fuente en la ficha unificada se abría la ficha de esa
  fuente (póster, sinopsis y botón "Ver en X" / "Reproducir") y había que
  pulsar otra vez para reproducir.
- Ahora, al elegir la fuente:
  - **Película**: se reproduce directamente. La pantalla se cierra en cuanto
    el reproductor arranca (`Unlimplay`, `Vimeus` y `Magis`/NovaTV resuelven y
    lanzan; `NSRPlay` espera a resolver el enlace del reproductor; `TMDB embed`
    resuelve el enlace nativo antes de cerrar). Si la resolución falla, el
    error o el embed se queda en pantalla en lugar de cerrarse.
  - **Serie**: se muestra directamente la lista de temporadas y episodios de
    esa fuente (sin póster, sinopsis ni botón intermedio). Al pulsar un
    capítulo se reproduce y se vuelve a la lista; se mantienen la cola y el
    auto-next.
- Implementado con el parámetro `unifiedLaunch: Boolean = false` en
  `UnlimplayDetailScreen`, `VimeusDetailScreen`, `NsrPlayDetailScreen`,
  `TmdbEmbedDetailScreen` y `NovatvDetailScreen`; `SearchScreen` lo activa
  solo cuando la pantalla se abre desde la ficha unificada. Las pantallas de
  detalle completas siguen usándose desde Películas y Series.

## Etiqueta VISTO en todas las fuentes

- `TmdbEmbedDetailScreen`: las filas de episodios muestran VISTO si el
  episodio ya se vio y se marca al reproducir (el reproductor nativo no pasa
  por `PlayerWebActivity`).
- `NovatvDetailScreen` (Magis): nuevo proveedor `PROVIDER_NOVATV` en
  `WebEpisodeWatchStore`; el episodio se marca al pulsarlo y se muestra VISTO.
- NSRPlay, Vimeus y Unlimplay ya mostraban VISTO.

## Reproductor nativo: pausas cada pocos segundos

- Hipótesis corregida: el tope de memoria de `PlaybackTuning` (64 MB normal /
  24 MB en dispositivos low-RAM) se aplicaba con
  `setPrioritizeTimeOverSizeThresholds(false)`, por encima de los umbrales de
  tiempo (15 s / 8 s de `minBufferMs`). En streams de bitrate alto el búfer
  llenaba el cupo de bytes antes de llegar a `minBufferMs`, el cargador se
  detenía, el búfer se drenaba hasta el umbral de rebuffer y volvía a
  arrancar: ciclo de pausas/recargas cada pocos segundos.
- `PlaybackTuning.loadControl`: ahora prioriza tiempo sobre tamaño
  (`setPrioritizeTimeOverSizeThresholds(true)`), con `minBufferMs` limitado a
  8 s (normal) / 5 s (low-RAM) y nunca inferior a `afterRebufferMs`, y back
  buffer reducido a 2 s / 1 s. El cupo de bytes sigue acotando la memoria; el
  exceso sobre el cupo queda limitado a `minBufferMs` de bitrate.
- `NativeHlsActivity`: `minBufferMs` 6 s / 4 s low-RAM y `afterRebufferMs`
  3 s / 2 s low-RAM (antes 15/8 s y 3 s fijos).
- `PlaybackTuningTest`: actualizado y con prueba nueva de prioridad de tiempo
  y back buffer.

## TukiPlay: cabeceras del clean-player sin distinguir mayúsculas

- `NativeHlsResolver.buildTukiLinks` lee `Referer` y `User-Agent` de
  `data-config` con la nueva `headerString()`, que ignora mayúsculas,
  minúsculas, guiones y guiones bajos (`referer`, `user-agent`, `userAgent`…).
  Algunos mirrors enviaban las claves en minúsculas y el reproductor usaba las
  cabeceras de respaldo, recibiendo 403 del CDN.
- `TukiPlayCandidatesTest`: prueba nueva con cabeceras en minúsculas.

## Archivos

- `app/src/main/java/com/example/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/example/ui/screens/UnifiedSearchDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/UnlimplayDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/VimeusDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/NsrPlayDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/TmdbEmbedDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/NovatvDetailScreen.kt`
- `app/src/main/java/com/example/data/webepisodes/WebEpisodeWatchStore.kt`
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/test/java/com/example/PlaybackTuningTest.kt`
- `app/src/test/java/com/example/data/nativeplayer/TukiPlayCandidatesTest.kt`
- `app/build.gradle.kts` (`versionCode = 138`, `versionName = "3.35"`)

## Verificación

- `gradlew :app:testDebugUnitTest`: **BUILD SUCCESSFUL** (24 suites, 157
  pruebas, 0 fallos).
- `gradlew :app:assemblePerf`: **BUILD SUCCESSFUL**.
- APK en `dist/BloodersTv-II-v3.35.apk` (versionCode 138, versionName 3.35,
  firmado con `debug.keystore`) y `dist/update.json` actualizado (versionCode
  138) para el actualizador in-app.
- En BlueStacks no se pudo reproducir el síntoma de pausas ni la carga de
  TukiPlay (el CDN devuelve 403 desde ese entorno y el emulador no tiene
  decodificadores de vídeo hardware): pendiente de confirmar en el TV box.
