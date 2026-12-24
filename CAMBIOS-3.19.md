# 3.19 — Corrección de fotogramas verdes/corruptos en el reproductor nativo

## Causa
Los bloques verdes intermitentes los produce el decodificador de hardware
cuando se reinicializa a mitad de reproducción (cambio de resolución/códec por
ABR) o cuando se le fuerza una variante que el equipo no decodifica de forma
estable:

1. `PlaybackTuning.trackSelector` tenía
   `setAllowVideoNonSeamlessAdaptiveness(true)`: ExoPlayer podía cambiar de
   resolución o códec en caliente, reiniciando `MediaCodec` (pantalla verde).
2. `nativePlayerLimits` activaba por defecto el techo de «máxima calidad»
   (hasta 8K). En equipos sin decodificador 4K real se seleccionaba una
   variante 4K que el equipo no podía decodificar con estabilidad.
3. Los enlaces que eran listas maestras HLS se reproducían con ABR (cambios de
   variante durante la reproducción) en lugar de fijar una única variante.
4. El selector de códecs ordenaba los decodificadores por nombre, pudiendo
   elegir un decodificador secundario/antiguo con salida corrupta.

## Cambios
- **Adaptación solo seamless**: `setAllowVideoNonSeamlessAdaptiveness(false)` y
  `setAllowVideoMixedMimeTypeAdaptiveness(false)`. El decodificador ya no se
  reinicia a mitad de reproducción por cambios de resolución o códec.
- **Calidad adaptada al equipo por defecto**: «Máxima calidad en el reproductor
  nativo» queda desactivada de fábrica (1080p en equipos sin 4K, 4K solo en
  equipos 4K reales). Sigue disponible para quien quiera forzar la variante
  más alta.
- **Variante fija desde listas maestras**:
  - `NativeHlsResolver.preferConcreteVariant(...)` convierte una URL de máster
    HLS en la URL de la variante elegida (Vimeus, genéricos y fuentes TMDB).
  - `UnlimplayResolver.probe` devuelve también la URL de la mejor variante y
    se reproduce directamente, sin ABR.
  - TukiPlay mantiene su proxy/CDN tal cual (requieren la cookie de sesión).
- **Orden de decodificadores respetado**: `PlaybackTuning.codecSelector`
  mantiene el orden del fabricante dentro de hardware y software (ordenación
  estable), en lugar de ordenar alfabéticamente.
- Texto de Ajustes actualizado para explicar el nuevo comportamiento.

## Archivos
- `app/src/main/java/com/example/data/player/PlaybackTuning.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/data/repository/IptvRepository.kt`
- `app/src/main/java/com/example/data/backup/SettingsBackupManager.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/build.gradle.kts` (`versionCode = 122`, `versionName = "3.19"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.19.apk` (12 837 386 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 122`,
  `versionName = "3.19"`.
- SHA-256 del APK:
  `3FE7A7DFB5167B168C8E8A3191CE30D99C01FEC7BFA501770C97BAE8A3C8FE9C`.
