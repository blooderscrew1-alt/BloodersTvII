# 3.41 - Magis: películas al instante, sin fallar dos CDN antes del bueno

## Síntoma

Al pulsar **Reproducir** en una película de Magis había que esperar a que el
reproductor fallara y saltara de servidor en servidor. La reproducción solo
empezaba al llegar al tercer intento, como si las dos primeras URL no
existieran.

## Causa comprobada contra el portal real

Se resolvieron seis películas reales de `Magis > Películas` y se probó cada
espejo devuelto por el portal. Los seis casos fueron idénticos:

| Orden | Host devuelto por Magis | Respuesta real |
|---|---|---|
| 1 (principal) | `cytb.nhwggf5gg.com` | **403 Forbidden** (openresty) |
| 2 (respaldo 1) | `eoqe.cbg2rcca2.com` | **403 Forbidden** (openresty) |
| 3 (respaldo 2) | `deuw.hetvomaug.com` | **206 Partial Content**, `video/MP2T`, responde en ~330–376 ms |
| 4 (respaldo 3) | `buec.kyalbhxgw.com` | **Error TLS**: el certificado no corresponde a ese hostname |

El resolver de Blooders (`MagisConnector.resolveVod`) devolvía los espejos en
el orden literal de `cdn_list` del portal: el 403 primero. El reproductor
(`SmartPlayerManager`) solo descubría que un espejo estaba muerto cuando
ExoPlayer fallaba; entonces pasaba al respaldo 1 (otro 403) y, al fallar de
nuevo, al respaldo 2 (el único sano). De ahí que la reproducción comenzara
«hasta el tercer intento». El resolver tardaba solo 103–224 ms: el retraso no
era del portal sino de encadenar dos fallos de CDN con sus reintentos.

## Solución (solo `MagisConnector.kt`)

Se añadió una selección de CDN sano antes de entregar la URL al reproductor:

- **Sonda en paralelo** de todos los espejos con una petición `GET Range:
  bytes=0-1023` (solo 1 KB) usando las cabeceras firmadas reales
  (`Content-Auth`, `Content-License`, `User-Agent`, `App`, `App-Version`).
  Un 2xx confirma host, TLS y firma; un 403, un error TLS o un timeout lo
  descartan.
- **El primero que responde 2xx pasa a ser la URL principal.** Los espejos que
  ya fallaron durante la sonda se omiten de los respaldos; los que sigan sanos
  se conservan.
- **Caché en memoria de 3 minutos** de la base del CDN bueno. La primera
  película paga una única sonda (~0,4 s adicionales); las siguientes reciben
  directamente ese CDN como principal sin volver a sondear. Las bases caídas
  se recuerdan el mismo tiempo para ponerlas al final, nunca como primer
  respaldo.
- **Cliente de sonda corto** (conexión 1,2 s, lectura 1,8 s, total 2 s) para
  que un espejo colgado no bloquee el arranque. Si ningún espejo contesta a la
  sonda, se mantiene el orden original y el reproductor conserva su mecanismo
  de respaldo.
- La caché se limpia en `resetForTests()` y en `magisReset`. No se tocó el
  catálogo, las fuentes, el reproductor ni la lista de CDN del portal.

## Verificación real después del cambio

Se repitió la sonda contra el portal real con las mismas seis películas:

| Película | Tiempo de resolver | Principal entregada | Sonda del principal |
|---|---|---|---|
| 1.ª (fría, con sonda de CDN) | 744 ms | `deuw.hetvomaug.com` | 206, 369 ms, 1024 bytes |
| 2.ª | 108 ms | `deuw.hetvomaug.com` | 206, 339 ms |
| 3.ª | 101 ms | `deuw.hetvomaug.com` | 206, 335 ms |
| 4.ª | 103 ms | `deuw.hetvomaug.com` | 206, 334 ms |
| 5.ª | 106 ms | `deuw.hetvomaug.com` | 206, 341 ms |
| 6.ª | 107 ms | `deuw.hetvomaug.com` | 206, 334 ms |

Antes el principal era siempre el host que devolvía 403 y el bueno quedaba en
tercer lugar; ahora la URL principal es directamente la que responde 206 y el
reproductor no tiene que fallar dos veces. En la primera película los tres
espejos muertos ya habían fallado cuando ganó el bueno, así que ni siquiera se
entregan como respaldos.

## Pruebas

Nueva suite `MagisVodOrderTest` (Robolectric), 4 pruebas:

- `deadMirrorsAreSkippedAndWorkingCdnIsPrimary`: con dos 403, un CDN sano y un
  error TLS, el sano queda primero y los muertos no se entregan.
- `cachedWorkingCdnStartsNextMovieWithoutProbingAgain`: la siguiente película
  usa el CDN recordado sin volver a sondear y deja los caídos al final.
- `ifNoMirrorAnswersProbeOriginalOrderIsKeptForPlayerFallback`: si nadie
  responde a la sonda se conserva el orden original.
- `slowerHealthyMirrorRemainsAsBackup`: un CDN sano pero más lento se conserva
  como respaldo.

Resultado: `:app:testDebugUnitTest` → **29 suites, 176 pruebas, 0 fallos, 0
errores, 0 omitidas**.

## Versión

- `app/build.gradle.kts`: `versionCode = 144`, `versionName = "3.41"`.
- APK: `dist/BloodersTv-II-v3.41.apk` — 12 936 206 bytes; firmado con
  `debug.keystore` como las versiones anteriores.
- SHA-256 del APK:
  `ab0a8c56b2f002096a3eab1b24e0954642d86253092431af129411df5e2bae93`.
- `:app:assemblePerf` correcto (`versionCode 144`, `versionName 3.41`).
- `dist/update.json` actualizado con versión, URL, tamaño, SHA-256 y notas.
