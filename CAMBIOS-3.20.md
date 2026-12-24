# 3.20 — Corregido el bloqueo en «Renovando enlace» de 3.19

## Causa
En 3.19, para evitar los fotogramas verdes, las listas maestras HLS se
sustituían por la URL de una variante concreta. En Unlimplay (y fuentes
equivalentes) los enlaces de servidor suelen ser redirecciones (`cps.php` u
otras) hacia un CDN:

- las variantes relativas se resolvían contra la URL del redireccionador y no
  contra la URL final tras las redirecciones, generando una URL inexistente;
- al fallar todas las variantes, el reproductor entraba en el ciclo de
  reintentos → «Renovando enlace…» → misma URL inválida, y el vídeo nunca
  empezaba.

## Correcciones
- **URL base tras redirecciones**:
  - `UnlimplayResolver.probe` resuelve las variantes con
    `response.request.url` (URL final real).
  - `NativeHlsResolver.preferConcreteVariant` usa un nuevo
    `getWithFinalUrl(...)` que devuelve el cuerpo del playlist y la URL final
    tras redirecciones.
- **La URL maestra original se conserva como respaldo**:
  - En Unlimplay, cada servidor con máster genera dos candidatos consecutivos:
    `[variante concreta, máster original]`.
  - En `NativeHlsResolver` (Vimeus, genéricos y fuentes TMDB) ocurre lo mismo:
    si la variante concreta falla, el siguiente candidato es el máster original
    que ya funcionaba antes.
- Se mantiene la mejora contra pantalla verde (variante fija y adaptación solo
  seamless) sin sacrificar la reproducción.

## Archivos
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/build.gradle.kts` (`versionCode = 123`, `versionName = "3.20"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.20.apk` (12 821 002 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 123`,
  `versionName = "3.20"`.
- SHA-256 del APK:
  `ED52876786807210A4322740709EF5CEAF86872CAF9FF1A5160C02BC28EFE6F5`.
