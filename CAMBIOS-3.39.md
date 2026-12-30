# 3.39 - Magis: el error «aaa100027 … sesión caducada» se cura solo, sin borrar datos

## Síntoma

En Televisión > Magis aparecía el aviso del portal
`aaa100027 登录已过期，请重新登录!` (sesión caducada) y no desaparecía al pulsar
**Reintentar**. Solo se arreglaba borrando los datos de la app (o tras muchos
reintentos). Una vez limpia la caché, Magis volvía a cargar su contenido.

## Causa

Desde la 3.36 las semillas de Magis se guardan en disco
(`Store.cachedMagisSeeds`, preferencia `magis_seeds`) para no descargarlas en
cada apertura. El problema tenía dos partes:

1. **Las semillas muertas volvían a la caché.** `persistSeedsLocked()` escribía
   toda la lista `seeds`, incluidas las que el portal ya había rechazado. Al
   reiniciar la app, `deadSeeds` (solo en memoria) se vaciaba y esas semillas
   caducadas volvían a considerarse «frescas» y utilizables. `parseSeeds()`
   además fusionaba la lista nueva con la vieja, resucitándolas.
2. **No se pedían semillas frescas al caducar la sesión.** `api()` se limitaba
   a marcar la semilla rechazada y a probar otra de la misma caché. Con una
   caché grande (el feed publica ~143 semillas) el intento se agotaba a los 4
   rechazos (`aaa100027`) y mostraba el error. Pulsar Reintentar gastaba otras
   4 semillas caducadas; el feed solo se volvía a descargar cuando *todas* las
   semillas de la caché estaban marcadas como muertas. Borrar los datos de la
   app era la única forma práctica de saltarse esa lista envenenada.

## Solución

Todo en `MagisConnector`:

- **`aaa100027` / sesión caducada ⇒ refrescar el feed de inmediato.** Al
  invalidar una semilla se activa `seedsNeedRefresh`; `ensureSession()` pide
  entonces el feed público y el siguiente intento del mismo `api()` ya usa una
  semilla fresca (no hace falta pulsar Reintentar ni reiniciar).
- **La descarga sustituye la caché.** `parseSeeds(body, replace = true)`
  reemplaza la lista cacheada por la del feed; las semillas marcadas como
  caducadas (`deadSeeds`) nunca se vuelven a añadir.
- **La caché en disco ya no guarda semillas muertas.** `persistSeedsLocked()`
  las excluye y guarda también la lista vacía, para que un reinicio no pueda
  resucitar la caché envenenada. La identidad de la semilla para `deadSeeds`
  pasa a ser completa (`userId|sn|userToken`), sin colisiones por el sufijo del
  token.
- **Un solo hilo descarga el feed**, con una espera de 15 s tras un fallo de red
  para no martillear GitHub; `warmUp()` y las peticiones concurrentes reutilizan
  el resultado.
- Al rotar la sesión se limpia también la caché de `slb` (URLs firmadas de la
  sesión anterior).
- `reset()` (puente `magisReset`) ahora olvida también las semillas en memoria y
  en disco, de modo que el siguiente intento parte de un feed limpio.
- Se añadieron costuras solo para pruebas (`hostsOverride`, `seedsUrlOverride`)
  que permiten apuntar el conector a un portal falso local; no afectan a la app.

## Verificación

- Nueva prueba `MagisSessionRecoveryTest` (Robolectric + `HttpServer` local que
  implementa el protocolo cifrado 3DES del portal):
  - `cachedExpiredSeedsDoNotBlockMagisAnymore`: caché en disco con 12 semillas
    caducadas; la primera llamada a `liveChannels()` renueva el feed, devuelve
    canales, deja la caché sin semillas muertas y un reinicio posterior usa la
    semilla fresca guardada sin volver al feed.
  - `sessionThatExpiresWhileRunningRefreshesTheFeed`: una sesión que caduca en
    caliente hace que la siguiente llamada descargue semillas nuevas y se
    recupere en el momento.
- Sonda manual contra el portal real (Robolectric, JVM): `liveCategories()`
  devolvió 37 categorías y `liveChannels()` 5 canales; el registro de estado
  mostró `seedsDead=1` y la lista renovada desde el feed, es decir, el primer
  `aaa100027` se recuperó automáticamente. La sonda temporal se eliminó.
- `MagisSearchFastTest` sigue pasando.
- Suites unitarias completas (`:app:testDebugUnitTest`): **28 suites, 171
  pruebas, 0 fallos, 0 errores, 0 omitidas**.
- `:app:assemblePerf`: correcto. APK `app-perf.apk` de 12 919 750 bytes,
  `versionCode=142`, `versionName=3.39`, `minSdk 24`, `targetSdk 36`, firmado
  con el mismo `debug.keystore` que las versiones anteriores
  (SHA-256 del certificado `17445c6a…f96c35`).

## Versión

- `app/build.gradle.kts`: `versionCode = 142`, `versionName = "3.39"`.
- APK publicado en `dist/BloodersTv-II-v3.39.apk` y `dist/update.json`
  actualizado con su tamaño y SHA-256.
  SHA-256 del APK: `18501431a802fd58fd66d870032c5744108d1f214b251f315008e748f4454160`.
