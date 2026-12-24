# 3.28 — Inicio más rápido en el reproductor nativo

## Causa
Al elegir una película con la opción **reproductor nativo**, Unlimplay resolvía
la página y luego sondeaba en paralelo hasta 8 servidores esperando a que
**todos** terminaran (`awaitAll`) antes de abrir el reproductor. Varios
servidores antiguos (streamwish, eanrvids, voe, filemoon, hqq...) no responden
y agotaban el tiempo de espera de 12 s, así que la reproducción tardaba más de
13 s aunque el mejor servidor ya hubiera contestado en menos de 2 s.

## Correcciones
- **`UnlimplayResolver.fastestProbes`**: los sondeos se lanzan en paralelo,
  pero en cuanto **un** servidor responde se espera como máximo 700 ms para
  que los demás compitan en el ranking (calidad máxima primero) y se cancelan
  los que sigan pendientes. Si ninguno responde, se corta a los 8 s.
- **`UnlimplayResolver.probe`** ahora es asíncrono con OkHttp `enqueue` y
  `suspendCancellableCoroutine`: al cancelar la corrutina se cancela también la
  petición HTTP real, sin bloquear el hilo hasta el timeout.
- Timeouts del sondeo reducidos a 4 s de conexión, 5 s de lectura y 7 s
  totales.
- **`NativeHlsResolver.resolveAll` / `resolveTmdbEmbedAll`**: las listas de
  variantes de todos los másters se leen en paralelo (antes una tras otra).
- Pruebas nuevas en `UnlimplayFastStartTest`: salida temprana con servidores
  colgados y cancelados, ventana de gracia para servidores algo más lentos,
  todos fallando y lista vacía.

## Archivos
- `app/src/main/java/com/example/data/nativeplayer/UnlimplayResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/test/java/com/example/data/nativeplayer/UnlimplayFastStartTest.kt`
- `app/build.gradle.kts` (`versionCode = 131`, `versionName = "3.28"`)

## Verificación
- Medición en vivo con Unlimplay (película 603):
  - Página: ~1,4 s.
  - `resolveCandidates` antes: **13 527 ms**; ahora: **~4,4 s** (incluye los
    700 ms de gracia; el primer servidor útil responde en ~1-2 s).
- `testDebugUnitTest`: **BUILD SUCCESSFUL** (104 pruebas, 0 fallos).
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.28.apk` (12 837 398 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 131`,
  `versionName = "3.28"`.
- SHA-256 del APK:
  `589929B7D280112602F5F677F6B59E9C1950FCBE8F3388B378F91179C5EA5078`.
