# 3.21 — Calidad máxima siempre en el reproductor nativo

## Causa
El modo nativo de cada fuente (Unlimplay, Vimeus, FacilitoPlay, MovieMaster,
TukiPlay y enlaces genéricos) aplicaba por defecto el tope por dispositivo
(1080p/16 Mbps en equipos sin decodificador 4K) y un ajuste opcional
desactivado. El embed original reproduce la lista maestra HLS y aprovecha la
calidad más alta ofrecida por el enlace, por lo que el nativo se veía peor.

## Cambios
- **Sin tope de calidad en el reproductor nativo**:
  - `PlaybackTuning.nativePlayerLimits(...)` devuelve siempre
    `maxQualityLimits()` (sin límite real de resolución, bitrate ni fps), sin
    importar el valor antiguo guardado de `native_max_quality`.
  - El ajuste de Ajustes ya no permite bajar la calidad: informa que el
    reproductor nativo usa siempre la variante más alta ofrecida.
- **Selección de la mejor variante**:
  - `NativeHlsResolver.chooseVariant` prioriza la mayor resolución ofrecida y,
    a igualdad, el mayor bitrate. Así una variante 1080p con mucho bitrate no
    gana a una 1440p/4K del mismo máster.
  - `preferConcreteVariant` se aplica también a TukiPlay (si el enlace
    protegido no se puede leer, se conserva tal cual) y mantiene el máster
    original justo detrás como respaldo.
  - `UnlimplayResolver` ya elegía la variante de mayor resolución/bitrate de
    cada servidor; se etiquetan los candidatos como calidad/máster.
- **Track selector**:
  - `PlaybackTuning.trackSelector` activa `setForceHighestSupportedBitrate(true)`
    para que las listas maestras que no se fijan a una variante concreta
    (por ejemplo TukiPlay o IPTV) elijan la rendition más alta permitida en
    lugar de una inferior "para mantener adaptación".
- **Bajada segura solo si el decodificador falla**:
  - Si la máxima calidad no se puede decodificar, `NativeHlsActivity` pasa al
    candidato máster de ese mismo enlace con tope 1080p y, si aún falla, a
    decodificación por software. No se cierra la app.

## Archivos
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/test/java/com/example/data/nativeplayer/NativePlayerFailoverTest.kt`
- `app/src/test/java/com/example/data/nativeplayer/NativeHlsResolverM3u8Test.kt`
- `app/build.gradle.kts` (`versionCode = 124`, `versionName = "3.21"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.21.apk` (12 837 394 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 124`,
  `versionName = "3.21"`.
- SHA-256 del APK:
  `34A129545CAC4B10384FBDD173AB7587A98990F26E209BE91D3DB400335899C1`.
