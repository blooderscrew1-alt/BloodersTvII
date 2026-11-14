# BloodersTv II 2.85 – Controles del reproductor de Vimeus

## Qué cambia

- **Vimeus** ahora puede reproducirse con su embed web, igual que Unlimplay:
  aparecen idioma, servidores, expandir y PiP del proveedor.
- **Ambos proveedores quedan en modo embed por defecto**: Unlimplay y Vimeus
  cargan su reproductor completo sin tocar nada.
- Nuevo ajuste **Ajustes → Vimeus → Reproductor de Vimeus** con dos botones:
  **Embed Vimeus** / **Reproductor nativo**.
- El ajuste de Unlimplay cambia su valor por defecto a **Embed Unlimplay**
  (quien ya lo haya cambiado a mano conserva su elección).

## Cómo se aplica

El cambio se aplica al abrir el siguiente título; no hace falta reiniciar la
app ni borrar la configuración. "Restaurar valores por defecto" en cualquiera
de los dos proveedores vuelve a dejar el modo en **embed**.

## Detalles

- `PlayerWebActivity` distingue ahora `unlimplayEmbedMode` y
  `vimeusEmbedMode`. En modo embed no se resuelve la lista HLS ni se abre
  `NativeHlsActivity`.
- En modo embed tampoco se lanzan los toques automáticos de la esquina
  inferior derecha (posición del "Saltar anuncio"), porque esa zona es parte
  de la barra del proveedor. El toque central que arranca la reproducción se
  mantiene.
- **TV boxes con WebView antiguo (Chrome < 79)**: se conserva el reproductor
  nativo aunque el modo sea embed, porque esos WebViews no dibujan bien los
  reproductores modernos.
- **Vimeus caído (503)**: si el embed de Vimeus falla al cargar, la app hace
  un solo intento de respaldo y reproduce el mismo título desde Unlimplay con
  ExoPlayer, en lugar de dejar al usuario en una página de error.
- Con control remoto, los controles del embed están dentro de un iframe de
  otro origen: se alcanzan con el modo puntero (**MENÚ**) y OK para hacer clic.

## Limitaciones conocidas

- El avance automático al siguiente episodio no funciona dentro de un embed de
  otro origen (Unlimplay o Vimeus), porque la app no puede leer su reproductor.
  En modo nativo sigue funcionando.
- Si el proveedor tarda, se ve su página con el botón de reintentar (el
  fallback de 20 s ya existía).
- La barra del proveedor puede incluir anuncios; el bloqueador integrado solo
  actúa sobre el documento propio, no dentro del iframe.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.85, versionCode 88).
