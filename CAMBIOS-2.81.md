# BloodersTv II 2.81 — Nueva fuente MovieMaster

## MovieMaster

- Se agregó **MovieMaster** (`https://api.moviemaster.lat`) como proveedor de video por id de TMDB.
- No requiere cuenta ni API key: el reproductor funciona dentro de un iframe, igual que en la web oficial.
- Películas: `https://api.moviemaster.lat/e/movie/{tmdb}?autoplay=1`
- Series y anime: `https://api.moviemaster.lat/e/tv/{tmdb}/{temporada}/{capítulo}?autoplay=1`
- El reproductor permite elegir **Idioma** y **Servidores** desde su barra superior. En TV, usa MENÚ o el puntero de la barra superior para llegar a esos controles, como en las demás fuentes web.
- MovieMaster solo reproduce dentro de un iframe; la app lo abre con su contenedor de iframe y `referrerpolicy="origin"`, por lo que no se abre en una pestaña externa.

## Dónde aparece

- **Búsqueda unificada**: nueva sección MovieMaster con los resultados de TMDB/Unlimplay.
- **Ajustes → General → Fuente principal**: opción **MovieMaster** para las pestañas Películas y Series.
- **Ajustes → General → Fuentes de video**: se puede activar/desactivar y cambiar de orden como las demás.
- Los usuarios existentes reciben la fuente nueva automáticamente al iniciar; no hace falta reinstalar ni borrar datos.

## Notas

- Los enlaces internos de MovieMaster caducan y están atados a la conexión del visitante; la app nunca intenta extraerlos, solo incrusta su reproductor.
- El servicio tiene límites de uso por visitante; si se alcanza un límite, el propio reproductor lo muestra y se recupera solo.
- Las demás fuentes no se modificaron.

## APK

- `app/build/outputs/apk/perf/app-perf.apk` (2.81, versionCode 84).
- Firmado con la llave de depuración del proyecto.
