# BloodersTv II 2.83 — Ambilight IPTV, menú, historial y rendimiento

## Fix Ambilight en listas IPTV

- El reproductor IPTV (`FullscreenPlayerScreen`) ahora usa el layout
  `view_player_texture` con `surface_type="texture_view"` cuando la opción
  **Fix Ambilight** está activa.
- También aplica `LAYER_TYPE_NONE`, igual que el reproductor HLS nativo y el
  APK 2.76 que sí funcionaba.
- El reproductor web no se modificó.
- El cambio se aplica al abrir el video; si se activa con una reproducción en
  curso, hay que volver a entrar al canal para recrear la superficie.

## Menú del reproductor IPTV

- OK ya no cierra el menú: cuando los controles están visibles, el evento se
  deja al botón enfocado.
- Arriba/Abajo navegan por el menú cuando está abierto; el cambio rápido de
  canal sigue funcionando con los controles ocultos.
- Al abrir los controles se enfoca “Lista de canales/episodios” para que el
  control remoto pueda entrar directo.
- El temporizador de ocultado se pausa mientras la lista lateral está abierta.
- Tocar el fondo del video ya no roba el foco del menú.

## Historial de búsqueda

- La barra de búsqueda guarda automáticamente las últimas 10 búsquedas
  confirmadas.
- Se muestran como chips cuando el campo está vacío.
- Cada chip se puede abrir con un toque/OK y tiene su botón **✕** para borrarlo.
- **Borrar todo** elimina el historial completo.
- El historial se guarda localmente y no se comparte con los proveedores.

## Rendimiento / gama baja

- Solo se construyen las listas de pósters de las fuentes visibles; antes se
  duplicaban los mismos resultados para FacilitoPlay, MovieMaster y TukiPlay
  aunque estuvieran desactivados.
- El detector de video web pasó de un `MutationObserver` que se ejecutaba en
  cada cambio del DOM a un poll de 800 ms + eventos de reproducción. Se evita
  trabajo cuando la página está oculta.
- `clear()` del ajuste web ya no escribe estilos si el video ya estaba limpio.
- El historial se limita a 10 entradas y la búsqueda IPTV ya estaba limitada a
  150 resultados.
- Se mantiene el escalonado de búsquedas (NSRPlay, luego Unlimplay y Vimeus)
  para no saturar TV boxes de gama baja.
- El fix Ambilight usa TextureView solo cuando está activo; con la opción
  apagada se conserva SurfaceView, que es más liviano.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.83, versionCode 86).
