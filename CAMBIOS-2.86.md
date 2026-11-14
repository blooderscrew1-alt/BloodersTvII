# BloodersTv II 2.86 – Vimeus reproduce y MENÚ abre la barra

## Qué cambia

- **Vimeus vuelve a reproducir**: ya no aparece el aviso "Disable ADBlock
  plugin and allow pop-ups in your browser to watch video." y se ve el
  reproductor propio de Vimeus con sus controles (idioma, servidores,
  expandir, PiP).
- **MENÚ / TV_CONTENTS_MENU abre la barra superior** del reproductor
  (volver, recargar, compartir, puntero, velocidad, modo escritorio, PiP y
  cerrar). Si el puntero está activo, MENÚ lo desactiva y devuelve la barra.
- Con la barra abierta por MENÚ o Atrás, el foco del control remoto se mueve
  a sus botones y la barra no se oculta mientras se navega por ella.
- El botón de puntero de la barra sigue funcionando: al activarlo se oculta
  la barra para dejar limpio el vídeo.

## Por qué fallaba Vimeus

El reproductor de Vimeus usa el mismo sistema de detección que FacilitoPlay:
comprueba `window.open` y los bloqueadores cosméticos. Los escudos internos
de la app sustituyen `window.open` por una función que devuelve `null`, así
que el proveedor interpretaba "pop-ups bloqueados" y mostraba el aviso en
lugar del vídeo.

## Cómo se aplica

Igual que en FacilitoPlay: `VimeusDetailScreen` envía
`EXTRA_DISABLE_BUILTIN_ADBLOCK = true`, lo que desactiva los escudos internos
(uBlock Video Shield y Anti-Popup) solo para el reproductor de Vimeus. Las
extensiones que el usuario haya activado a mano siguen aplicándose. El resto
de proveedores no cambia.

## Detalles del mando

- MENÚ con la barra oculta: la muestra y pide foco para el D-pad.
- MENÚ con la barra visible: la oculta y devuelve el foco al WebView
  (izquierda/derecha siguen avanzando y retrocediendo 10 s).
- MENÚ en modo puntero: sale del puntero y muestra la barra.
- La barra solo se auto-oculta a los 5 s si el foco no está dentro de ella
  (por ejemplo, cuando se abre tocando el botón flotante).

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.86, versionCode 89).
