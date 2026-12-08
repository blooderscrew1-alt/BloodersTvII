# BloodersTv II 2.96 - Reproductor externo y corrección de "Error de fuente"

Mantiene **todas las funciones de la 2.95** y añade la selección de un reproductor secundario desde el menú flotante de Android, además de mejoras de compatibilidad en los reproductores nativos.

## Novedades

- **Reproductor externo configurable:** en `Ajustes → General` aparece la tarjeta **Reproductor externo secundario**. El botón **Elegir reproductor** abre el chooser de Android con las apps instaladas y recuerda la elegida. **Preguntar siempre** borra la preferencia.
- **La elección no queda fija en VLC:** el reproductor elegido se usa desde los botones **Otra app**, desde **Compartir → Abrir** y para el fallback de audio MP2.
- **Botón en la pantalla completa nativa:** junto a **Lista de canales** se añadió **Otra app** (icono de abrir en nueva ventana). Funciona con canales, películas y series, también con el D-pad.
- **Botón en el reproductor HLS nativo:** `NativeHlsActivity` incorpora el mismo acceso directo junto a Compartir y Sin barras negras.
- **Acción sobre el error:** cuando aparece **Error de fuente**, el aviso incluye **Abrir en otra app** para no quedarse sin opción.

## Correcciones del reproductor nativo

- **Headers compatibles:** User-Agent tipo navegador y `Referer`/`Origin` derivados del host del stream, en `SmartPlayerManager` y en `NativeHlsActivity`.
- **Caché en directos:** los canales en vivo ya no usan la caché de disco, evitando segmentos obsoletos que cortaban la reproducción después de unos segundos.
- **HLS explícito:** se detectan URLs `.m3u8` y se habilita `AllowChunklessPreparation` para una preparación más tolerante.
- **Reintentos inteligentes:** hasta 3 intentos alternando configuración (UA, timeouts, sin caché), con reinicio del contador cuando la reproducción se estabiliza.
- **Fallback MP2:** ahora delega en el reproductor externo elegido en lugar de forzar VLC.

## Archivos principales

- `app/src/main/java/com/example/data/player/ExternalPlayerManager.kt` (nuevo)
- `app/src/main/java/com/example/data/player/SmartPlayerManager.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/ui/screens/FullscreenPlayerScreen.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/example/ui/components/VideoShareDialog.kt`
- `app/src/main/java/com/example/ui/components/VideoPlayerView.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ui/screens/TelevisionScreen.kt`
- `app/src/main/AndroidManifest.xml`
- `app/build.gradle.kts` (versión 2.96, versionCode 99)

## Verificación final

- `assembleRelease` correcto con firma release.
- `testDebugUnitTest` correcto.
- Verificado con `aapt2`: paquete `com.aistudio.blooderstv.kjmnqx`, versión **2.96**, `versionCode 99`.
- Verificado con `apksigner`: firma válida.

## APK

- `app/build/outputs/apk/release/app-release.apk` (15,1 MB).
- Copia en la raíz del workspace: `BloodersTvII-2.96.apk`.
