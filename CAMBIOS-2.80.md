# BloodersTv II 2.80 — Ambilight y resplandor de foco

## Fix Ambilight / captura LED

- Se restauró la opción **Ajustes → General → Fix Ambilight / Captura de Pantalla (ESP32 / LEDs)**.
- Descripción: permite que Hyperion, Ambilight ESP32, Hue Stream y apps de captura lean la imagen del video sin pantalla negra.
- La preferencia se guarda como `ambilight_fix` y también se incluye en el **Respaldo**.
- Al activarla, el reproductor HLS nativo (`NativeHlsActivity`) usa un `PlayerView` con `surface_type="texture_view"` y `LAYER_TYPE_NONE`. Es lo que permite que las apps de captura/ambilight reciban los fotogramas del video.
- El cambio se aplica al abrir de nuevo el reproductor; no afecta a las demás fuentes ni al bloqueo de anuncios.

## Resplandor de la tarjeta seleccionada

- Se restauró el **glow de foco** del carrusel de resultados de búsqueda.
- Al enfocar una tarjeta con el control remoto:
  - se dibujan tres halos concéntricos con el color de acento;
  - la tarjeta se amplía a 1.05, se endereza y se ilumina;
  - el efecto se anima al entrar/salir del foco.
- Se conserva el borde y el sombreado existentes.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.80, versionCode 83).
- Firmado con la llave de depuración del proyecto. Si se instala sobre una versión firmada con otra llave, Android rechaza la actualización: exporta el respaldo, desinstala la versión anterior e instala esta; después importa el respaldo.

## Compilar

```bash
cd BloodersTvII-src
gradlew.bat :app:assemblePerf
```

Las claves de NSRPlay, Vimeus y TMDB se leen de `.env`.
