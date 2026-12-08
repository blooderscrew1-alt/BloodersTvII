# BloodersTv II — versión 3.00

## Objetivo
Mostrar siempre el tipo de contenido en los resultados de búsqueda y separar visualmente la **fuente** del vídeo (arriba) del **tipo** (abajo), con pastillas pequeñas que no estorben en pantallas de TV Box.

## Cambios aplicados
- `SearchPosterCarousel.kt`:
  - `SearchPosterItem` incorpora `sourceLabel`, `sourceColor` y `typeColor`.
  - La fuente aparece como pastilla pequeña arriba a la izquierda del póster; `VISTO` se movió arriba a la derecha para no solaparse.
  - El tipo (`Película`, `Serie`, `Capítulo`, `Canal`, `Anime`, `Adulto`) aparece como pastilla pequeña abajo, justo sobre el título; el subtítulo vuelve a ser texto gris sin el tipo concatenado.
- `SearchScreen.kt`:
  - Se rellenan fuente y colores para IPTV, NSRPlay, Vimeus, Unlimplay, FacilitoPlay, MovieMaster y TukiPlay.
  - Un resultado IPTV individual de una serie ahora dice **Capítulo**; el resultado agrupado sigue diciendo **Serie**.
- `MediaPosterCard.kt`:
  - `StandardPosterCard` y `NumberedPosterCard` admiten `typeBadge`/`typeBadgeColor` para pintar el tipo abajo.
  - `contentTypeLabelColor` reconoce también `Canal` y `Adulto`; se añade `IptvBadgeColor`.
- `NsrPlayRow.kt`, `VimeusRow.kt`, `UnlimplayRow.kt`, `TukiPlayRow.kt`, `ContinueWatchingGrid.kt`, `MoviesScreen.kt`, `SeriesScreen.kt`, `AdultScreen.kt`: misma convivencia de fuente arriba / tipo abajo en todas las filas y cuadrículas.
- `build.gradle.kts`: versión **3.00** (`versionCode 103`). Se mantienen `minSdk 24`, manifiesto sin cambios y firma solo v2, idéntica a 2.95–2.99.

## Verificación
- `assembleRelease`: `BUILD SUCCESSFUL`.
- `testDebugUnitTest`: `BUILD SUCCESSFUL` (38 pruebas).
- `aapt2 dump badging`: `com.aistudio.blooderstv.kjmnqx`, `versionCode=103`, `versionName=3.00`, `minSdkVersion=24`, `targetSdkVersion=36`.
- `apksigner verify --verbose --print-certs`: válido, **v2=true**, v1=false, v3=false, 1 firmante, SHA-256 `d174d083cd098857ca3432d74ddc50fe71a89169dbfd41a6cba09020d51f0322` (mismo certificado que 2.99).

## Archivo entregado
`BloodersTvII-3.00.apk` en la raíz del workspace (copia de `app/build/outputs/apk/release/app-release.apk`).
