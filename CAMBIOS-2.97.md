# BloodersTv II 2.97 - Etiquetas de serie, película y directo restauradas

Mantiene **todas las funciones de la 2.96** (reproductor externo secundario, reproductores nativos, listas IPTV/Xtream, catálogos NSRPlay/Vimeus/Unlimplay/TukiPlay/MovieMaster y control parental) y devuelve las etiquetas visibles que indican el tipo de contenido en todas las tarjetas.

## Etiquetas restauradas

- **Películas:** las portadas de `Películas` vuelven a mostrar `PELÍCULA`, tanto en destacadas como en las secciones por categoría.
- **Series:** se conserva y unifica la etiqueta `SERIE` en las tarjetas de series.
- **Adultos:** ya no aparece el genérico `VIDEO`. Los canales muestran `EN VIVO`; las películas y series muestran su tipo original (`PELÍCULA` / `SERIE`) aunque la lista los hubiera movido a la sección de adultos.
- **Continuar viendo:** las tarjetas IPTV muestran `PELÍCULA`, `SERIE` o `EN VIVO`; las de proveedores muestran el proveedor **y** el tipo, por ejemplo `NSRPLAY · PELÍCULA`.
- **Filas de proveedores:** NSRPlay, Vimeus, Unlimplay, TukiPlay y MovieMaster mantienen su insignia (`NSRPLAY`, `VIMEUS`, etc.) pero ahora incluyen el tipo, por ejemplo `VIMEUS · SERIE`. El subtítulo también empieza por `PELÍCULA` o `SERIE`, seguido del año, la valoración o las temporadas cuando están disponibles.

## Colores de las etiquetas

- `PELÍCULA` — cian (`#00E5FF`)
- `SERIE` — morado (`#B343D6`)
- `EN VIVO` — rojo (`#FFFF3B30`)

Las insignias de proveedor conservan sus colores anteriores; solo se añade el texto del tipo de contenido.

## Archivos principales

- `app/src/main/java/com/example/ui/components/MediaPosterCard.kt` (helper `contentTypeBadge` y color de etiqueta; `NumberedPosterCard` ya admite insignia)
- `app/src/main/java/com/example/ui/screens/MoviesScreen.kt`
- `app/src/main/java/com/example/ui/screens/AdultScreen.kt`
- `app/src/main/java/com/example/ui/components/ContinueWatchingGrid.kt`
- `app/src/main/java/com/example/ui/components/NsrPlayRow.kt`
- `app/src/main/java/com/example/ui/components/VimeusRow.kt`
- `app/src/main/java/com/example/ui/components/UnlimplayRow.kt`
- `app/src/main/java/com/example/ui/components/TukiPlayRow.kt`
- `app/build.gradle.kts` (versión 2.97, versionCode 100)

## Verificación final

- `assembleRelease` correcto con firma release.
- `testDebugUnitTest` correcto: 7 suites, 38 pruebas, 0 fallos y 0 errores.
- Verificado con `aapt2`: paquete `com.aistudio.blooderstv.kjmnqx`, versión **2.97**, `versionCode 100`.
- Verificado con `apksigner`: firma válida (v2), 1 firmante, huella SHA-256 `D1:74:D0:83:CD:09:88:57:CA:34:32:D7:4D:DC:50:FE:71:A8:91:69:DB:FD:41:A6:CB:A0:90:20:D5:1F:03:22`.

## APK

- `app/build/outputs/apk/release/app-release.apk` (15,1 MB).
- Copia en la raíz del workspace: `BloodersTvII-2.97.apk`.
