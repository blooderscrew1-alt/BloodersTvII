# 3.09 — Launcher: sin duplicados, deep link real y fuentes web

## 1. Tarjetas duplicadas de la misma película
**Causa:** `TvLauncherContent` guarda las tarjetas “Seguir viendo” con el id
interno `blooders|continue|…`, pero `TvLauncherSync` reconciliaba solo
`blooders|watch|…`. Nunca encontraba las filas existentes, así que **cada
sincronización insertaba tarjetas nuevas** y las viejas no se borraban.

- El prefijo ahora es una constante compartida
  (`TvLauncherContent.CONTINUE_PREFIX`) usada por ambos lados.
- Se acepta también el prefijo antiguo `blooders|watch|` para **borrar** las
  filas duplicadas ya publicadas en el launcher.
- Extra: `watchNext` deduplica por título y por serie (una tarjeta por serie,
  la del capítulo más reciente), por si el historial antiguo tenía filas
  repetidas.

## 2. La tarjeta abría la app pero no el contenido
**Causa:** el efecto que procesa el deep link se ejecutaba cuando
`isContentLoaded` era `true` pero la lista de ítems todavía estaba vacía.
Consumía el id y limpiaba `deepLinkId`, así que nunca se reproducía nada.

- Ahora espera a que el ítem exista (o a que el catálogo esté cargado y
  confirmar que el id ya no existe).
- Se re-ejecuta cuando cambia el tamaño de la lista de ítems.
- Cada tarjeta del launcher incrementa un contador (`deepLinkNonce`). Antes,
  pulsar una segunda tarjeta con la app ya abierta se ignoraba porque el
  primer deep link ya estaba “consumido”.

## 3. Fuentes web en el launcher
- Nuevas tarjetas para contenido de **Vimeus** y **Unlimplay** en
  «Seguir viendo» y «Contenido sugerido», junto a las de IPTV.
- Cada tarjeta lleva un id `web:<proveedor>:<tipo>:<id>` que MainActivity
  convierte de nuevo en el embed del proveedor (`TvWebLauncher`), con título,
  póster y tipo (película/serie).
- Los historiales de los proveedores se envían en cada sincronización
  automática y en «Sincronizar ahora».

## Verificación
- Pruebas nuevas: deduplicación de película y serie, prefijo de continuar,
  tarjetas web en ambas filas y mapeo de historiales de proveedores.
- `testDebugUnitTest` y `assembleRelease` ejecutados.
- APK firmado solo v2 con el mismo certificado que 2.95–3.08.
