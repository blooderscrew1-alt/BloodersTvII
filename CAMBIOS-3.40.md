# 3.40 - Magis: se corrige «aaa100083 … ya inició sesión en otro dispositivo»

## Síntoma

En **Televisión > Magis** la lista de canales quedaba vacía y mostraba:

`aaa100083 您的账号已经在其他设备登录`

(«la cuenta ya inició sesión en otro dispositivo»). El reproductor, que conservaba
el último canal seleccionado (`GOLDEN PLUS P`), mostraba el mensaje rojo
**«Source error. Usa «Otra app» si continúa»**. Pulsar **Reintentar** no lo
solucionaba.

## Causa

El conector de BloodersTvII era un port antiguo de `service/magis.js` de LuaTV
y se había quedado atrás en la gestión de sesión:

1. **Usaba primero una semilla pública.** Las semillas del feed son cuentas
   compartidas por muchos clientes. Al entrar otro dispositivo con la misma
   semilla, el portal responde `aaa100083` («cuenta ya iniciada en otro
   dispositivo»). BloodersTvII se quedaba con esa semilla y el error subía tal
   cual a la interfaz.
2. **`aaa100083` no estaba en `DEAD_CODES`.** Tampoco `aaa100080` ni
   `aaa100082`. El texto de `aaa100083` no contiene palabras como `login`,
   `token` o `sesión`, así que la detección por mensaje tampoco lo atrapaba:
   no se descartaba la semilla muerta ni se reintentaba.
3. **No se intentaba una activación propia al morir una semilla.** LuaTV 1.3.0
   ya lo hace: primero `v3/snToken` + `v8/active`; si el dispositivo no puede
   activarse, prueba la cuenta compartida (`v8/login`) y, como último recurso,
   una semilla. Al morir una semilla vuelve a intentar la activación real.

La sonda contra el portal real reprodujo el fallo exactamente: primera llamada
a `liveCategories()` → `aaa100083 您的账号已经在其他设备登录`, con
`usingSeed=true`.

## Solución (solo `MagisConnector.kt`)

Se alineó la gestión de sesión con LuaTV 1.3.0:

- **Orden de sesión de LuaTV**: activación real del dispositivo → cuenta
  compartida (`v8/login`, MD5 de la contraseña + sal) → semilla pública →
  descarga forzada del feed si no queda ninguna utilizable. Un solo hilo crea
  la sesión y los demás reutilizan el resultado.
- **`DEAD_CODES` completo**: se añadieron `aaa100080`, `aaa100082` y
  `aaa100083` (además de los que ya había). Cualquiera de ellos descarta la
  semilla, la borra de la caché en disco, pide semillas frescas y reintenta.
  Como el siguiente intento vuelve a pasar por la activación real, una semilla
  prestada que muera por otro dispositivo se cambia por una sesión propia.
- **Vigencia de sesión de 6 h**, igual que `SESSION_MAX_AGE_MS` de LuaTV.
- Se mantienen las mejoras propias del port (carrera de hosts, caché de
  búsqueda, caducidad de semillas por `exp`, etc.).

Las pruebas existentes de recuperación (`aaa100027`) siguen pasando sin
cambios. Se añadió una regresión nueva que simula el caso de la captura: la
primera activación falla, se usa una semilla que responde `aaa100083` y el
siguiente intento activa una sesión propia; la lista de canales vuelve a
cargar y la semilla muerta desaparece de la caché.

## Comparación con LuaTV 1.3.0 y decisión sobre «XuperTV»

Se comparó el módulo `service/magis.js` de
`LuaTV-1.3.0-windows-x64` con el conector de BloodersTvII y se consultó el
portal real con ambos (JVM/Robolectric para BloodersTvII y Node para LuaTV):

| Comprobación | LuaTV 1.3.0 | BloodersTvII 3.40 |
|---|---|---|
| Categorías de `getNextColumns(masnew_live)` | 38 | 37 |
| Categorías útiles (sin `ChannelList`) | 37 | 37, mismos `id` y nombre |
| Canales de `ChannelList` (muestra de 20) | 20 | 20, mismos códigos y nombres |
| Canales de `Deportes` (muestra de 20) | 20 | 20, mismos códigos y nombres |
| Canales de `Vivo gratis` (muestra de 10) | 10 | 10, mismos códigos y nombres |
| Canales de `Cine y Series` (muestra de 20) | 20 | 20, mismos códigos y nombres |
| Resolución de reproducción del primer canal | correcta | correcta (`resolveLive` devuelve URL, cabeceras y respaldo) |

La única diferencia es `ChannelList` (id `76182`), la columna genérica que
BloodersTvII excluye a propósito para no duplicar todos los canales; no es una
fuente distinta. **Son el mismo portal y el mismo catálogo**, así que se deja
Magis como está y **no se agrega una fuente “XuperTV” duplicada**. Las
categorías extra que LuaTV mezcla desde `live-fallback` (TvPlus, Argentina,
IPTV-Org) ya tienen su propio lugar en BloodersTvII como **TvPlus**,
**TV Mundial**, **Tigre** y el fallback en vivo.

## Verificación

- Sonda real antes del arreglo: `aaa100083` inmediato, sin canales.
- Sonda real después del arreglo: 37 categorías útiles, 20 canales en
  `ChannelList`, `Deportes`, `Cine y Series` y 10 en `Vivo gratis`; sesión
  propia (`usingSeed=false`), sin tocar datos de la app.
- `resolveLive` real del primer canal: respuesta `ok=true` con URL HLS,
  cabeceras firmadas y CDN de respaldo.
- `MagisSessionRecoveryTest`: 3 pruebas, 0 fallos (incluye la nueva de
  `aaa100083`).
- Suite unitaria completa (`:app:testDebugUnitTest`): **28 suites, 172
  pruebas, 0 fallos, 0 errores, 0 omitidas**.
- `:app:assemblePerf`: correcto. `versionCode=143`, `versionName=3.40`,
  `minSdk 24`, `targetSdk 36`, firmado con `debug.keystore` como las versiones
  anteriores.

## Versión y archivos

- `app/build.gradle.kts`: `versionCode = 143`, `versionName = "3.40"`.
- APK: `dist/BloodersTv-II-v3.40.apk` — 12 919 750 bytes.
- SHA-256 del APK:
  `d0f35fd78c95287c88fb2237c4d401e3af0211b1bebdfd265689840ef548cc25`.
- `dist/update.json` actualizado con versión, URL, tamaño, SHA-256 y notas.
- Código: `MagisConnector.kt` (sesión) y `MagisSessionRecoveryTest.kt`
  (regresión `aaa100083`). No se modificaron TV, películas, series ni la lista
  de fuentes visibles.
