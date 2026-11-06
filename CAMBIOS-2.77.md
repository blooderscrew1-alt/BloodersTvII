# BloodersTv II 2.77 — cambios de esta versión

## 1. Botón Compartir en los reproductores

- **Reproductor a pantalla completa (IPTV/nativo)** y **reproductor web**: se agregó un botón con el icono de compartir.
- Al pulsarlo se abre un cuadro con dos acciones:
  - **Compartir**: envía el enlace del video al selector de Android.
  - **Abrir en pantalla completa**: entrega el enlace a VLC, MX Player, Chrome u otra app instalada para que lo abra en su propia pantalla completa.
- También está disponible en el reproductor nativo de respaldo (HLS).

## 2. Controles web accesibles con el control de la TV

- Nuevo **modo puntero**: un cursor en pantalla que se mueve con la cruceta del control.
  - **OK** = tocar en la posición del cursor.
  - **Atrás** o **MENÚ** = salir del puntero.
- Se activa con el botón de puntero de la barra superior del reproductor o pulsando **MENÚ** en el control remoto.
- Al abrir un reproductor embebido aparece un aviso recordando cómo activarlo.
- Permite pulsar botones que antes solo aceptaban toques, como **Idioma**, **Servidores** o los controles propios del sitio.

## 3. Vimeus

- `vimeus.com` ya no existe (el dominio devuelve NXDOMAIN). El dominio nuevo es `https://vimeus.net` y la app ahora lo usa por defecto.
- El servicio de Vimeus está respondiendo **503** tanto en su API de catálogo como en sus reproductores `/e/...`. Para que la sección siga siendo útil:
  - El catálogo y la búsqueda usan **TMDB** como respaldo cuando la API de Vimeus falla.
  - Las temporadas y episodios también se obtienen de TMDB si Vimeus no responde.
  - Al reproducir, si el reproductor de Vimeus falla, la app busca el mismo título por TMDB/IMDb y lo reproduce desde **Unlimplay** con ExoPlayer, en lugar de dejar al usuario en una pantalla 503.

## 4. Unlimplay

- El botón de play dentro del iframe ya no es necesario.
- La app lee el bloque `EMBEDS` que genera el propio embed de Unlimplay, elige un servidor HLS disponible y lo reproduce con **ExoPlayer** (controles nativos para TV, avance/retroceso, pantalla completa y botón Compartir).
- Se conserva el iframe como respaldo si el embed no expone ningún HLS válido.

## APK y firma

- APK generado: `app/build/outputs/apk/perf/app-perf.apk` (2.77, versionCode 80).
- El APK está firmado con la llave de depuración del proyecto. Si se instala sobre una copia anterior firmada con otra llave, Android rechazará la actualización: **exporta un respaldo desde la app anterior y después desinstálala** antes de instalar esta versión.
- Compilar de nuevo:

```bash
cd BloodersTvII-src
gradlew.bat :app:assemblePerf
```

Las claves de NSRPlay, Vimeus y TMDB se toman del archivo `.env` (no se guardan en el repositorio).
