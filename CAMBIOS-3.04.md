# 3.04 — AdBlock invisible y dominio Vimeus

## Problema
Unlimplay mostraba «bloqueador de anuncios detectado» y no iniciaba el vídeo.
La causa no era el bloqueo en sí, sino sus huellas:

1. Las extensiones anti-popup reemplazaban `window.open` y `window.alert` con
   funciones JavaScript. Los detectores (BlockAdBlock/FuckAdBlock) llaman a
   `Function.prototype.toString()` y rechazan la reproducción cuando el
   resultado ya no dice `[native code]`.
2. Las peticiones bloqueadas se respondían con un cuerpo vacío. Los scripts
   «cebo» nunca disparaban `load` y las imágenes «cebo» disparaban `error`,
   que es la segunda comprobación típica.
3. El filtro cosmético ocultaba selectores genéricos (`[class*="ad-"]`,
   `.adsbygoogle`), incluidos los elementos cebo que el detector mide: si su
   altura era 0, concluía que había un bloqueador.

## Solución
- Nueva extensión integrada **AdBlock Invisible** (`ext_adblock_stealth`),
  activa por defecto y ejecutada antes que los demás filtros:
  - `Function.prototype.toString` devuelve `[native code]` para cualquier
    función parcheada.
  - Publica `adsbygoogle`, `canRunAds`, `adBlockDetected = false`, etc.
  - Da geometría creíble (1 px) solo a los elementos cebo ocultos, sin
    afectar al resto de la página.
  - Elimina, como último recurso, el aviso flotante de adblock si aun así
    aparece.
- El bloqueo de red responde ahora con **stubs válidos** en vez de cuerpos
  vacíos: JavaScript no-op para scripts, GIF transparente 1×1 válido para
  imágenes y documento HTML vacío para iframes. La página cree que el recurso
  cargó y el anuncio no se ejecuta ni se pinta.
- Se eliminaron los parches de `window.open`/`window.alert`. Los pop-ups los
  sigue bloqueando el WebView (`setSupportMultipleWindows(false)` +
  `onCreateWindow` = false) y los diálogos JS se responden de forma nativa
  desde `WebChromeClient` (`onJsAlert`, `onJsConfirm`, `onJsPrompt`).
- Los filtros cosméticos (uBlock Video Shield y el CSS integrado) ya no usan
  selectores genéricos ni `.adsbygoogle`: solo ocultan contenedores de anuncio
  conocidos (VAST, overlays de vídeo, YouTube, iframes publicitarios).
- La capa invisible también se inyecta en `onPageCommitVisible` y
  `onPageFinished` para WebViews antiguos sin `DOCUMENT_START_SCRIPT`.

Ninguna protección se desactiva: el bloqueo de dominios, las reglas
declarativeNetRequest y el auto-skip siguen activos.

## Vimeus
- El dominio por defecto ya era `vimeus.net` en `BuildConfig`, pero las
  instalaciones antiguas conservaban `vimeus.com` en preferencias.
- `VimeusConfigStore.normalizeBaseUrl` migra automáticamente cualquier valor
  `vimeus.com` a `vimeus.net`, y al guardar se elimina el valor redundante.
- Compatibilidad: se siguen aceptando URLs y hosts `vimeus.com` antiguos.

## Verificación
- Pruebas unitarias nuevas: `AdBlockStealthTest` (stubs de script/imagen/
  iframe, lista de anuncios y migración de dominio) y ampliaciones de
  `ExtensionEngineTest` (orden de la extensión invisible y ausencia de los
  parches detectables).
- `assembleRelease` y `testDebugUnitTest` ejecutados en esta versión.
- APK firmado solo v2 con el mismo certificado que 2.95–3.03.
