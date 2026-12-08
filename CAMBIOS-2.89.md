# BloodersTv II 2.89 - Vista previa de canales web en el mini reproductor

## Qué cambia

Antes, al elegir un canal de la lista M3U que es un embed HTML (`<iframe ...>`),
el mini reproductor de la pestaña **Televisión** mostraba una tarjeta
"Reproductor Web" y el canal sólo se veía al abrir la pantalla completa. En
algunos casos, tocar el canal abría el reproductor web directamente, así que
nunca había una vista previa.

Ahora el mini reproductor carga el canal real (`EmbedPreviewView`,
`com/example/webplayer/EmbedPreviewView.kt`) y se actualiza igual que un canal
nativo:

- El canal se ve en la pantalla pequeña antes de abrirlo en grande.
- El audio queda **silenciado** en la vista previa (`muted`, `volume = 0` en
  todos los `<video>`/`<audio>`, incluidos los iframes de otro origen) y se
  muestra una etiqueta "Vista previa sin audio".
- Sigue reproduciéndose mientras esté visible, pero se **pausa** al salir de la
  app o al abrir la pantalla completa, y el WebView se vacía al quedar en
  segundo plano para liberar el decodificador de video. Muchos TV boxes sólo
  permiten uno o dos decodificadores a la vez, así que el reproductor a
  pantalla completa no se queda sin recursos. Al volver, la vista previa se
  recarga sola en modo silencioso.
- Así el proveedor tampoco recibe dos conexiones simultáneas del mismo canal.
- Tocar la vista previa (o el botón **Expandir / Pantalla Completa**) abre el
  reproductor web en pantalla completa, con la cola de canales de la misma
  categoría para cambiar con el control remoto, como antes.

## Cómo funciona el preview

Se usa el mismo modelo de carga que el reproductor web a pantalla completa:

- Documento contenedor con un `<iframe>` que apunta al embed del proveedor,
  `allow="autoplay; fullscreen; encrypted-media; picture-in-picture"` y
  `referrerpolicy="origin"`.
- Mismo User-Agent móvil y el `Referer` del propio host del embed, porque
  muchos proveedores rechazan un referer ajeno.
- `mediaPlaybackRequiresUserGesture = false` para que el canal arranque solo.
- Un tap sintético en el centro (1,8 s después de cargar) pulsa el botón de
  reproducción del proveedor cuando el player vive dentro de un iframe de otro
  origen.
- JavaScript inyectado al inicio del documento en **todos** los frames para
  silenciar y arrancar el video; el preview se apoya en un puente nativo
  (`BloodersPreview`) para saber cuándo debe pausar.

## Seguridad y navegación

La vista previa es sólo para mirar:

- No toma el foco, así que el D-pad y el botón OK siguen navegando la interfaz
  de la app.
- Se descartan las navegaciones del marco principal: el canal vive dentro del
  iframe del contenedor, por lo que cualquier intento de llevar el WebView a
  otra página es una redirección publicitaria.
- No se permiten ventanas emergentes ni esquemas `intent://`, `market://`,
  etc.
- Si el proveedor intenta abrir su propio fullscreen HTML5, se cancela para no
  tapar el mini reproductor.
- El WebView se destruye al salir de la pestaña Televisión.

## Comportamiento al arrancar

El último canal recordado se restaura y, si es un canal web, se previsualiza
silenciado en el mini reproductor. No se abre la pantalla completa
automáticamente: eso sólo ocurre al tocar la vista previa o el botón de
expandir.
