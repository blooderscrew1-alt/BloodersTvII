# BloodersTv II 2.82 — Sin barras negras y auto ajuste

## Qué se agregó

- Detección rápida del video que está reproduciendo, tanto en el reproductor IPTV
  nativo como en los reproductores web.
- Modos de imagen:
  - **Auto:** detecta la relación del video y elimina las barras negras cuando
    hace falta.
  - **Ajustar:** muestra el video completo, aunque queden barras.
  - **Estirar:** llena toda la pantalla con el video completo (puede deformar).
  - **Rellenar:** llena la pantalla recortando los bordes.
  - **Desactivado:** no modifica el video.
- El modo se guarda en la app y se incluye en los respaldos.

## Controles sobre el reproductor

- **IPTV / listas:** botón de relación de aspecto en la barra inferior; abre el
  panel “Sin barras negras”.
- **Reproductor web / proveedores:** botón flotante a la derecha del video. Se
  mantiene visible aunque los controles de la app se oculten y también abre el
  panel.
- **Reproductor HLS nativo:** botón de recorte en la esquina superior y menú de
  modos.
- El panel muestra si hay un video detectado reproduciendo y permite cambiar o
  desactivar el ajuste en el momento.

## Cómo funciona en web

- Se inyecta un detector en **todos los frames**, incluidos los iframes
  cross-origin de los proveedores.
- El detector busca el `<video>` principal, comprueba que esté reproduciendo y
  aplica `object-fit` (`fill`, `cover` o `contain`) sin extraer enlaces ni
  ejecutar código del proveedor.
- En modo Auto solo cambia la imagen cuando la relación del video no coincide
  con la pantalla; si ya coincide, no toca nada.

## Notas

- La extensión original solo activaba pantalla completa según patrones de URL.
  En Android los reproductores ya son pantalla completa; por eso se integró su
  objetivo como detección + ajuste automático y se añadieron los controles
  solicitados.
- El ajuste es reversible desde el mismo panel (Desactivado o Ajustar).
- No se modificaron las fuentes, los enlaces ni el bloqueo de anuncios.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.82, versionCode 85).
- Firmado con la llave de depuración del proyecto.
