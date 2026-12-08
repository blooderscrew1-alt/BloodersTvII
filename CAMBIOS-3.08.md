# 3.08 — Reproductor externo secundario funcional

## Causa
El flujo anterior usaba el selector de Android (`createChooser`) con una URL de
ejemplo (`https://example.com/blooders-player`):

1. Al tocar una app en el selector, Android la **abría inmediatamente** con esa
   URL falsa, por eso parecía “que intenta reproducir un vídeo al seleccionar”
   y la app elegida mostraba “no se puede reproducir”.
2. Muchos reproductores (XPlayer entre ellos) no declaran `http/https` con
   `video/*` en su manifest, así que no aparecían en ese selector.
3. El botón «Otra app» lanzaba `ACTION_VIEW` **sin tipo MIME** y con la URL del
   canal. Sin MIME, Android solo encontraba navegadores; en una caja sin
   navegador respondía “no hay una app que pueda realizar esto”.

## Solución

### Selector propio dentro de la app
- Nuevo diálogo en **Ajustes → Reproductor externo secundario** con la lista
  de apps instaladas que reproducen vídeo. **Elegir no abre nada**: solo
  guarda la app. Se acabó el vídeo de prueba.
- La lista se obtiene con varias consultas (`video/*`, `http/https`,
  `content://`, `file://`) y se completa con paquetes conocidos si están
  instalados (XPlayer `video.player.videoplayer`, VLC, MX Player, Just Player,
  mpv, Kodi, KMPlayer).
- Campo **“Paquete manual”** para cualquier reproductor que no aparezca.
- Si no aparece ninguno, el diálogo explica que hay que instalar uno.

### Visibilidad de paquetes (Android 11+)
- Se añadió un bloque `<queries>` al manifest para que
  `queryIntentActivities` vea los reproductores instalados. Sin él, Android 11
  y superiores solo devuelven apps del sistema.

### Lanzamiento correcto
- Se guarda el **ComponentName** de la actividad de vídeo, no solo el paquete.
- Al abrir se prueban variantes hasta que una funcione:
  1. componente + `video/*`;
  2. componente sin MIME;
  3. componente + `*/*`.
- Se envían `EXTRA_TITLE`, `title`, `filename` y ClipData para que el
  reproductor muestre el nombre del canal/película.
- Si la app guardada no puede abrir el enlace, se avisa y se muestra el menú
  de apps, sin borrar la selección.
- El botón «Otra app» del reproductor y el de `NativeHlsActivity` usan este
  mismo flujo.

## Verificación
- `testDebugUnitTest` y `assembleRelease` ejecutados.
- Manifest comprobado con `aapt2` (el bloque `<queries>` no añade componentes).
- APK firmado solo v2 con el mismo certificado que 2.95–3.07.
