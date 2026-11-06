# BloodersTv II 2.79 — FacilitoPlay

## FacilitoPlay

- **Causa del “No disponible / no hay contenido”**: la app abría el embed de FacilitoPlay con el referer de su propio dominio (`https://facilitoplay.com/`). FacilitoPlay rechaza ese caso y devuelve una página 403 con el texto *“No disponible · Ábrelo desde la página donde está incrustado”*.
- Ahora los títulos de FacilitoPlay se abren con un referer externo neutro, por lo que el embed carga su reproductor real.
- FacilitoPlay comprueba si el navegador bloquea anuncios/ventanas y, si es así, muestra *“Disable ADBlock plugin and allow pop-ups”* en lugar del video. Para que el video arranque, los títulos abiertos desde **FacilitoPlay** usan un **modo compatible**:
  - no se aplica el bloqueo cosmético de anuncios ni el escudo de pop-ups dentro de ese reproductor;
  - no se filtran las peticiones publicitarias de ese embed.
- Esto aplica **solo a FacilitoPlay**. Unlimplay, Vimeus, NSRPlay, TukiPlay y el bloqueo general de la app no cambian.
- Consecuencia: FacilitoPlay puede mostrar algún anuncio del propio proveedor antes del video. Es el precio de que su reproductor acepte iniciar la reproducción.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.79, versionCode 82).
- Firmado con la llave de depuración del proyecto. Si se instala sobre una versión firmada con otra llave, Android rechaza la actualización: exporta el respaldo, desinstala la versión anterior e instala esta; después importa el respaldo.

## Compilar

```bash
cd BloodersTvII-src
gradlew.bat :app:assemblePerf
```

Las claves de NSRPlay, Vimeus y TMDB se leen de `.env`.
