# 3.30 — Actualizador in-app desde GitHub y mejoras de fluidez

## Actualizador in-app

Nueva tarjeta **Ajustes › General › Actualizaciones** para mantener la app al día
sin salir de ella:

1. **Comprobación**: al abrir Ajustes se consulta (en segundo plano) el
   manifiesto `dist/update.json` del repositorio en GitHub. Si no existe o está
   incompleto, se usa como respaldo la última *release* de GitHub
   (`/releases/latest`) y su asset `.apk` con el digest SHA-256 que publica
   GitHub. También hay botón manual «Buscar de nuevo».
2. **Descarga**: el APK se descarga a `cacheDir/updates/` con un cliente OkHttp
   propio (sin el límite de 35 s del cliente de API, que cortaba descargas
   lentas), mostrando porcentaje y MB descargados.
3. **Verificación**: mientras se descarga se calcula SHA-256 y se comparan
   huella y tamaño con los publicados. Si no coinciden, el archivo parcial se
   borra y no se ofrece instalar.
4. **Instalación**: se comparte el APK con el instalador del sistema mediante
   `FileProvider` (`${applicationId}.fileprovider`, solo `cache/updates/`). En
   Android 8+ se comprueba `REQUEST_INSTALL_PACKAGES`; si falta, se abre la
   pantalla del sistema «Instalar apps desconocidas» y al volver se refresca el
   aviso. En Android TV y móvil funciona igual.
5. **Errores**: sin conexión, GitHub caído, descarga cortada, huella incorrecta
   o ausencia de instalador se muestran como mensaje legible con «Reintentar»,
   nunca como bloqueo ni bucle.

### Flujo de publicación de una versión

1. Subir `versionCode`/`versionName` en `app/build.gradle.kts`.
2. `.\gradlew.bat testDebugUnitTest assemblePerf --console=plain`.
3. Copiar `app/build/outputs/apk/perf/app-perf.apk` a
   `dist/BloodersTv-II-v<versión>.apk`.
4. Actualizar `dist/update.json` con `versionCode`, `versionName`, `apkUrl`
   (raw o relativa a `dist/`), `sha256` (minúsculas), `sizeBytes` y `notes`.
5. Commit y `git push origin main`.

Los usuarios con una versión anterior del actualizador verán la nueva versión
en cuanto el push llegue a `main`; no hace falta tocar el APK ya publicado.

## Rendimiento y fluidez

Auditoría de los puntos calientes restantes (los grandes —Coil dimensionado,
cachés de catálogo de 5 min, carga en IO, `HttpClients` compartido con IPv4
primero, sincronización TV con debounce— ya venían de versiones anteriores):

- **`MainActivity`**: la sincronización con el launcher de Android TV, el
  historial web y el precalentado de agrupación de series se movieron a
  `LauncherSyncEffect`, un composable sin interfaz. Antes se recogían en la raíz
  y cada escritura del historial (una cada 3 s durante un VOD) recomponía la
  raíz completa, incluido `FullscreenPlayerScreen`. Ahora solo se recompone ese
  nodo y el reproductor queda aislado.
- **`NovatvCatalogCache`**: al refrescar se conservan las filas visibles en
  lugar de vaciarlas, y un fallo de red mantiene el catálogo anterior y deja
  `loadedAt` intacto para reintentar en la siguiente entrada.
- **`UnlimplayCatalogCache`, `VimeusCatalogCache`, `NsrPlayCatalogCache`**:
  reutilizan un único repositorio por proceso en vez de crear uno nuevo en cada
  `ensureLoaded`/`loadMore`. Así se aprovechan sus cachés en memoria de
  episodios y búsquedas (antes se descartaban en cada llamada).
- **`IptvSeriesGrouping.groupCached`**: además del `hashCode`, la validez de la
  caché comprueba el tamaño de la lista, reduciendo el riesgo de reutilizar una
  agrupación obsoleta ante colisiones.
- **`largeHeap="true"`** se mantiene: no reserva memoria por sí solo (solo sube
  el límite del montón) y retirarlo podría provocar OOM en TV box con muchas
  carátulas. No se ha tocado para no arriesgar estabilidad.

## Archivos

- `app/src/main/java/com/example/data/update/UpdateLogic.kt` (nuevo)
- `app/src/main/java/com/example/data/update/UpdateManager.kt` (nuevo)
- `app/src/main/java/com/example/ui/components/UpdateCard.kt` (nuevo)
- `app/src/main/res/xml/file_paths.xml` (nuevo)
- `app/src/main/AndroidManifest.xml` (`REQUEST_INSTALL_PACKAGES` + `FileProvider`)
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt` (tarjeta en General)
- `app/src/main/java/com/example/MainActivity.kt` (`LauncherSyncEffect`)
- `app/src/main/java/com/example/data/novatv/NovatvCatalogCache.kt`
- `app/src/main/java/com/example/data/unlimplay/UnlimplayCatalogCache.kt`
- `app/src/main/java/com/example/data/vimeus/VimeusCatalogCache.kt`
- `app/src/main/java/com/example/data/nsrplay/NsrPlayCatalogCache.kt`
- `app/src/main/java/com/example/data/iptv/IptvSeriesGrouping.kt`
- `app/src/test/java/com/example/data/update/UpdateLogicTest.kt` (nuevo)
- `app/src/test/java/com/example/data/iptv/IptvSeriesGroupingCacheTest.kt` (nuevo)
- `app/build.gradle.kts` (`versionCode = 133`, `versionName = "3.30"`)
- `dist/update.json` (nuevo), `dist/BloodersTv-II-v3.30.apk`

## Verificación

- `testDebugUnitTest`: **BUILD SUCCESSFUL** (117 pruebas, 0 fallos; incluidas
  las nuevas de `UpdateLogicTest` —manifiesto, release de respaldo, comparación
  de versiones, registro de `FileProvider`— y `IptvSeriesGroupingCacheTest`).
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.30.apk` (12 837 882 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 133`,
  `versionName = "3.30"`; manifiesto del APK con
  `REQUEST_INSTALL_PACKAGES` y `FileProvider` (`…kjmnqx.fileprovider`).
- SHA-256 del APK:
  `F98775CEDA49984A9BAC785174BE7CB84630E9BE1CBAFB28B63D91314696D8B8`.
- `dist/update.json` publicado con ese mismo hash y tamaño.
- Sin emulador/dispositivo disponible en este entorno: la comprobación en vivo
  de la descarga/instalación queda pendiente para el TV box o un móvil.
