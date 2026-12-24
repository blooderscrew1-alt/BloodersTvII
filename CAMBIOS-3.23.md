# 3.23 — Escalera de calidades en el reproductor nativo

## Causa
Al forzar siempre la máxima calidad, el reproductor recibía como único
candidato la variante más alta del máster (4K/HEVC o bitrate muy alto). En
equipos o conexiones que no pueden con esa variante, ExoPlayer se quedaba
cargando sin emitir error de decodificador; el watchdog agotaba los reintentos
con la misma variante y entraba en el ciclo «Renovando enlace...» sin llegar
a reproducir. El embed original no fija una variante: usa la lista maestra y
baja de calidad si hace falta.

## Correcciones
- **Escalera completa de variantes**:
  - `NativeHlsResolver.variantLadder(...)` extrae todas las variantes de la
    lista maestra ordenadas de mayor a menor calidad (resolución y luego
    bitrate).
  - `UnlimplayResolver` guarda todas las variantes de cada máster y las
    devuelve en el mismo orden.
  - Los candidatos del reproductor pasan a ser:
    variante máxima → siguientes variantes → máster original → siguiente
    servidor. TukiPlay mantiene su proxy/CDN intacto.
- **Bajada rápida si la máxima no carga**:
  - Si la variante máxima falla o el watchdog detecta buffering/congelado
    (ahora 15 s), `NativeHlsActivity` pasa al máster de ese mismo servidor
    con tope 1080p y cabeceras alternas en un solo reintento, en lugar de
    repetir dos veces la misma variante pesada.
  - Si sigue fallando, avanza al siguiente servidor saltando variantes fijas
    de alta calidad cuando ya se redujo la calidad.
  - Al renovar el enlace con `reducedQuality` activo se arranca directamente
    desde el máster, no desde la variante máxima otra vez.
- Se mantiene la máxima calidad como primer intento y la bajada a software
  solo si el decodificador falla.

## Archivos
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/build.gradle.kts` (`versionCode = 126`, `versionName = "3.23"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.23.apk` (12 837 394 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 126`,
  `versionName = "3.23"`.
- SHA-256 del APK:
  `6D95C07F69ABC62DE31A94E9AB1E44AE41ABF4B312939298F8903BCBBA27C2A9`.
