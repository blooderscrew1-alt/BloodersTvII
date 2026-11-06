# BloodersTv II 2.78 — cambios

## Navegación con la tecla Atrás

- **Una pulsación de Atrás ya no cierra el reproductor**: muestra la barra de iconos/controles.
- **Solo una doble pulsación rápida (menos de 2 segundos) sale del reproductor**, para evitar cortar la reproducción por accidente.
- Aparece el aviso **“Pulsa Atrás otra vez para salir”** durante 2 segundos.
- Funciona en:
  - reproductor web (`PlayerWebActivity`);
  - reproductor a pantalla completa de IPTV (`FullscreenPlayerScreen`);
  - reproductor nativo HLS (`NativeHlsActivity`, usado por Unlimplay/Vimeus).
- En el puntero, la primera pulsación de Atrás lo desactiva y muestra los controles; la segunda rápida sale del reproductor.
- En pantalla completa HTML5, la primera pulsación sale de esa pantalla completa y muestra el menú.

## Cambios anteriores incluidos (2.77)

1. **Compartir**: botón con icono en los reproductores; permite compartir el enlace o abrirlo en otra app a pantalla completa.
2. **Puntero para TV**: la cruceta mueve un cursor, **OK** hace clic y **MENÚ** activa/desactiva el puntero. Sirve para Idioma, Servidores y controles que solo aceptaban toques.
3. **Vimeus**: `vimeus.com` ya no existe; se usa `vimeus.net`. Como el servicio responde 503, el catálogo/búsqueda/episodios usan TMDB como respaldo y la reproducción usa Unlimplay cuando Vimeus falla.
4. **Unlimplay**: la app lee los `EMBEDS` del embed, elige un HLS válido y reproduce con ExoPlayer (controles nativos y pantalla completa), sin depender del botón de play del iframe.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.78, versionCode 81).
- Firmado con la llave de depuración del proyecto. Si se instala sobre una versión firmada con otra llave, Android rechaza la actualización: exporta el respaldo, desinstala la versión anterior e instala esta; después importa el respaldo.

## Compilar

```bash
cd BloodersTvII-src
gradlew.bat :app:assemblePerf
```

Las claves de NSRPlay, Vimeus y TMDB se leen de `.env`.
