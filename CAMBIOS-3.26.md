# 3.26 — Audio restaurado en el reproductor nativo

## Causa
Muchas fuentes de video (por ejemplo los másters de Unlimplay) publican el
audio como una rendición HLS separada (`#EXT-X-MEDIA:TYPE=AUDIO,...URI=...`)
y los `#EXT-X-STREAM-INF` de video la referencian con `AUDIO="..."`. Desde la
escalera de máxima calidad, el resolvedor entregaba como primer candidato la
URL de una variante de video concreta. Esa lista de variante solo contiene los
segmentos de video: ExoPlayer la reproducía directamente y nunca cargaba la
pista de audio del máster, por lo que se veía la imagen sin sonido.

## Correcciones
- `NativeHlsResolver.hasSeparateAudio(master)` detecta másters con audio
  separado (rendición `TYPE=AUDIO` con `URI` o variantes que referencian un
  grupo `AUDIO`).
- Cuando el máster usa audio separado:
  - `variantLadder` devuelve una lista vacía para que el reproductor use la
    URL del máster (selecciona la máxima calidad y el audio a la vez).
  - `preferConcreteVariant` conserva el máster original.
  - `extractBestVariantFromText` devuelve el máster en lugar de una variante.
  - `UnlimplayResolver.probe` sigue usando la calidad de la mejor variante
    para ordenar servidores, pero entrega el máster al reproductor.
- Los másters con audio integrado (sin grupo `AUDIO` separado) mantienen la
  escalera de variantes de máxima calidad a inferior.
- Pruebas nuevas en `NativeHlsResolverM3u8Test` para el máster con audio
  separado (estilo Unlimplay) y para la detección de audio separado frente a
  subtítulos.

## Archivos
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/test/java/com/example/data/nativeplayer/NativeHlsResolverM3u8Test.kt`
- `app/build.gradle.kts` (`versionCode = 129`, `versionName = "3.26"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (incluye las pruebas nuevas de
  audio separado).
- `assemblePerf`: **BUILD SUCCESSFUL**.
- Comprobación en vivo con Unlimplay (película 603): el máster con audio
  separado (`mmv.php`) se entrega ahora como URL de máster (`direct`), mientras
  que el servidor con audio integrado (`cps.php`) conserva su escalera de
  variantes de máxima calidad.
- APK copiado a `dist/BloodersTv-II-v3.26.apk` (12 837 394 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 129`,
  `versionName = "3.26"`.
- SHA-256 del APK:
  `7E93170FB13605401CB66CB10A772F7980AF1AD4DFCF004D2C1A361D2FA05195`.
