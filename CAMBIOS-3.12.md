# 3.12 — Bloqueo de Pin-Up en el reproductor y las vistas previas

## Problema
La publicidad de casino de `https://pin-up.world/es-mx/casino` tapaba el
video en las fuentes web agregadas a la app. El filtro anterior solo miraba el
host de cada petición: si el anuncio llegaba dentro de un iframe, una imagen o
un script de una red publicitaria desconocida, la URL del recurso no contenía
`pin-up.world` y el overlay seguía apareciendo. Las vistas previas de los
canales web tampoco tenían filtro de red ni guardián del DOM.

## Solución
- **Pin-Up como bloqueo fijo** (`PlayerAdBlocker.isPinUpUrl`):
  - bloquea `pin-up.world`, sus subdominios y clones con el token
    `pin-up`/`pinup` (`pinup.world`, `pin-up123.casino`, etc.);
  - se aplica siempre, aunque el interruptor opcional de apuestas/casino esté
    apagado y aunque el proveedor use el modo compatible sin bloqueo cosmético.
- **Redirecciones camufladas** (`isGamblingBlocked`): inspecciona hasta cuatro
  capas de `percent-decoding` en la URL y detecta el casino escondido en
  parámetros, rutas o fragmentos (`tracker.example/go?u=https%3A%2F%2Fpin-up.world...`,
  doble codificación o destinos sin esquema como `u=pin-up.world/...`).
  Se bloquea la petición al tracker antes de que cargue el anuncio.
- **Guardián DOM pasivo** (`PlayerAdBlocker.gamblingGuardScript`):
  - se inyecta al inicio del documento en todos los frames del reproductor
    web y de `EmbedPreviewView` mediante `WebViewCompat`, además de ejecutarse
    al terminar la carga como respaldo para WebViews antiguos;
  - elimina anclas, imágenes, formularios e iframes que apuntan a Pin-Up o a
    una redirección suya, incluso si los crea dinámicamente un script;
  - retira el contenedor flotante que cubre el video; nunca elimina un
    contenedor que tenga un `<video>` dentro;
  - intercepta clics, pulsaciones y envíos de formulario hacia el casino;
  - no reemplaza `window.open` ni `window.alert`, para no activar las
    detecciones anti-adblock de los proveedores.
- **Vistas previas protegidas** (`EmbedPreviewView`): filtro de red y guardián
  DOM en `EmbedPreviewHolder`, con bloqueo de ventanas emergentes.
- **Recuperación de redirecciones** (`PlayerWebActivity`): si una navegación
  POST/JS logra llevar el WebView a una página de casino, se detiene y se
  recarga la fuente original; si la fuente recibida es directamente un enlace
  de casino, se muestra un error claro en lugar de abrirla.
- **Ajustes**: el texto del bloqueo indica que Pin-Up queda siempre bloqueado
  y que el interruptor controla las demás marcas.

## Archivos
- `app/src/main/java/com/example/webplayer/PlayerAdBlocker.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/webplayer/EmbedPreviewView.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/test/java/com/example/PlayerAdBlockerTest.kt`
- `app/build.gradle.kts` (`versionCode = 115`, `versionName = "3.12"`)

## Verificación
- `testDebugUnitTest`: **81 pruebas, 0 fallos, 0 errores**.
- Pruebas nuevas de `PlayerAdBlockerTest`: Pin-Up directo y clones, redirecciones
  con codificación simple/doble, respeto del interruptor para otras marcas y
  URLs normales de video sin falsos positivos.
- Guardián JavaScript validado en Microsoft Edge headless con un anuncio
  simulado: overlay flotante, ancla, iframe, elementos dinámicos y clic
  camuflado eliminados/bloqueados; el iframe del reproductor, el enlace normal
  y el clic legítimo permanecen intactos. También se comprobó que con el
  interruptor apagado Pin-Up se bloquea y Mostbet no.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK optimizado: `dist/BloodersTv-II-v3.12.apk` (12.8 MB), firmado solo v2
  con el mismo certificado que 3.11 (SHA-256 del certificado
  `17445c6a3fec64586df2dc747b617987a101064b2e55a2b17b0ff1b9fff96c35`).
- Paquete: `com.aistudio.blooderstv.kjmnqx`, `versionCode = 115`,
  `versionName = "3.12"`, `minSdk 24`, `targetSdk 36`.
- `zipalign -c 4`: verificación correcta.
- SHA-256 del APK: `0915CB44378C2FD9D1C4A4E6E2926B8711C59E31B6071877D71BE50CBC111799`.
- No había dispositivo/emulador Android conectado, por lo que la prueba en
  WebView real queda pendiente de instalación; la lógica de red está cubierta
  por las pruebas unitarias y el guardián DOM por el navegador headless.
