# BloodersTv II — versión 2.99

## Objetivo
Corregir definitivamente el error «se produjo un error durante el análisis del paquete» al instalar en la caja Android TV, manteniendo todas las funciones de 2.98 (reproductor externo secundario, etiquetas de contenido, mejoras de rendimiento, etc.).

## Causa encontrada
Comparando los manifiestos compilados de 2.95 (última versión funcional) y 2.96/2.97/2.98 (rechazadas incluso con instalación limpia), 2.96 introdujo dos cambios en `AndroidManifest.xml` que el instalador del dispositivo no acepta al analizar el paquete:

1. Un elemento `<queries>` con intents `ACTION_VIEW`.
2. Un `<receiver>` declarado (`ExternalPlayerChosenReceiver`).

2.98 añadió además `minSdk 23` (2.95 usaba 24) y bloques de firma v1/v3, pero esos cambios por sí solos no explican el fallo: 2.96 y 2.97 ya fallaban sin ellos.

## Cambios aplicados
- `AndroidManifest.xml`: eliminados `<queries>` y el `<receiver>` de `ExternalPlayerChosenReceiver`. El manifiesto compilado de 2.99 es **idéntico al de 2.95** salvo `versionCode`/`versionName`.
- `ExternalPlayerManager.kt`: el receptor que recuerda la app elegida ahora se **registra en tiempo de ejecución** (`Context.registerReceiver`) en vez de declararse en el manifiesto; se da de baja al recibir la selección o después de 2 minutos si se cancela el menú. La función sigue funcionando igual: menú flotante de Android, guardado del reproductor favorito y botón «Otra app» en pantalla completa.
- `build.gradle.kts`:
  - `minSdk` vuelve a **24**, igual que 2.95.
  - Firma vuelve al esquema de 2.95: **solo v2** (`enableV1Signing = false`, `enableV2Signing = true`, `enableV3Signing = false`).
  - Versión **2.99** (`versionCode 102`).

## Verificación
- `assembleRelease`: `BUILD SUCCESSFUL`.
- `testDebugUnitTest`: compilación y ejecución correctas (38 pruebas).
- `aapt2 dump xmltree`: diff contra 2.95 = únicamente las dos líneas de versión.
- `aapt2 dump badging`: `com.aistudio.blooderstv.kjmnqx`, `versionCode=102`, `versionName=2.99`.
- `apksigner verify`: firma válida, esquema v2, mismo certificado que 2.95–2.98 (SHA-256 `d174d083cd098857ca3432d74ddc50fe71a89169dbfd41a6cba09020d51f0322`).

## Archivo entregado
`BloodersTvII-2.99.apk` en la raíz del workspace (copia de `app/build/outputs/apk/release/app-release.apk`).
