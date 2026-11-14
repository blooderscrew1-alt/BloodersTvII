# BloodersTv II 2.84 – Controles del reproductor de Unlimplay

## El problema

Unlimplay se reproducía, pero nunca aparecía su barra: idioma, servidores,
expandir y PiP.

## La causa

Al abrir un enlace `/f/embed/`, `PlayerWebActivity` detectaba el proveedor y
resolvía la lista HLS del HTML del embed para reproducirla con ExoPlayer
(`NativeHlsActivity`). Ese camino es rápido y funciona con el control remoto,
pero el reproductor de Unlimplay nunca llega a dibujarse: sus controles viven
dentro de su propio reproductor web, así que no existían en pantalla.

## La solución

Nuevo ajuste **Ajustes → Unlimplay → Reproductor de Unlimplay**:

- **Embed Unlimplay**: carga el embed completo dentro del WebView, igual que la
  página de ejemplo del proveedor. Aparecen idioma, servidores, expandir y PiP.
- **Reproductor nativo** (por defecto): conserva el comportamiento anterior,
  leyendo la lista HLS del embed y reproduciéndola con ExoPlayer.

El cambio se aplica al abrir el siguiente título; no hace falta reiniciar la
app ni borrar la configuración.

## Detalles

- En modo embed ya no se lanzan los toques automáticos de la esquina inferior
  derecha (posición del "Saltar anuncio"), porque esa zona es parte de la barra
  de Unlimplay. El toque central que arranca la reproducción se mantiene.
- Con control remoto, los controles del embed están dentro de un iframe de otro
  origen: se alcanzan con el modo puntero (**MENÚ**) y OK para hacer clic.
- **Restaurar valores por defecto** en Unlimplay también devuelve el modo del
  reproductor a "nativo".

## Limitaciones conocidas

- El avance automático al siguiente episodio no funciona dentro del embed de
  Unlimplay, porque el iframe es de otro origen y la app no puede leer su
  reproductor. En modo nativo sigue funcionando.
- El embed necesita conexión y tarda algo más en mostrar la barra que
  ExoPlayer; si tarda, se ve la página del proveedor con el botón de reintentar.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.84, versionCode 87).
