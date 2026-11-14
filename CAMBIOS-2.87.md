# BloodersTv II 2.87 – Botones multimedia del control en todos los reproductores

## Qué cambia

Los botones multimedia del control dejan de ser decorativos y funcionan en
los tres reproductores de la app:

- **Reproductores web** (Unlimplay, Vimeus, NSRPlay y el embed de TMDB).
- **Reproductor nativo HLS** (`NativeHlsActivity`).
- **Reproductor IPTV** de películas y series (`FullscreenPlayerScreen`).

| Botón | Acción |
|---|---|
| Play/Pausa (`MEDIA_PLAY_PAUSE`, `MEDIA_PLAY`, `MEDIA_PAUSE`, `MEDIA_STOP`) | Reproduce o pausa |
| Avanzar / Retroceder (`MEDIA_FAST_FORWARD`, `MEDIA_REWIND`) | Salta 10 s |
| Siguiente / Anterior (`MEDIA_NEXT`, `MEDIA_PREVIOUS`) | Cambia de episodio en series, de canal/película en listas IPTV y de título en la cola del proveedor; sin cola salta 10 s |
| Flecha derecha / izquierda | Avanza o retrocede 10 s cuando la barra no tiene el foco |
| OK | Play/pausa con la barra oculta; con la barra abierta activa el botón enfocado |
| MENÚ / `TV_CONTENTS_MENU` | Abre o cierra la barra superior de la app |

## Cómo llegan las teclas al reproductor web

Los reproductores de Unlimplay y Vimeus viven en un **iframe de otro origen**:
la app no puede ejecutar JavaScript sobre ellos. Por eso cada frame recibe
`PLAYER_KEYS_SCRIPT`, un ayudante que consulta el puente nativo
(`window.BloodersKeys.poll()`) y aplica el comando al `<video>` de ese frame.
El comando se publica con un identificador creciente; el frame lo aplica una
sola vez, así que mantener pulsado no repite la acción.

Si ningún frame tiene vídeo (WebView antiguo o página que bloquea el script),
se conserva el respaldo anterior: `evaluateJavascript` sobre el documento
propio o un toque central.

## Cola de episodios

`UnlimplayDetailScreen`, `VimeusDetailScreen`, `NsrPlayDetailScreen` y
`TmdbEmbedDetailScreen` envían a `PlayerWebActivity`:

- `EXTRA_EPISODE_URLS`: URL de cada capítulo.
- `EXTRA_EPISODE_TITLES`: título de cada capítulo.
- `EXTRA_EPISODE_WATCH_KEYS`: claves de historial.
- `EXTRA_EPISODE_INDEX`: capítulo actual.

Con esa cola, anterior/siguiente recarga el capítulo contiguo y actualiza el
historial. Un enfriamiento de 1.5 s evita saltos dobles al mantener la tecla.
En IPTV la cola es `episodeQueue`; en películas y canales se usa la lista de la
misma categoría.

## Barra de IPTV

La barra del reproductor IPTV ya no se auto-oculta a los 4.5 s mientras tiene
el foco del D-pad: se puede recorrer con las flechas y activar con OK sin que
desaparezca. Se oculta igual que antes cuando el vídeo tiene el foco.

## Foco de la barra web

Al pulsar MENÚ la barra se compone en el mismo frame en que llega la petición
de foco, así que la primera petición podía fallar y las flechas seguían
mandando "seek" al vídeo. Ahora se espera a que la barra esté compuesta, se
pide el foco y se reintenta una vez si no lo obtuvo. Mientras la barra tiene el
foco, izquierda/derecha recorren sus botones y OK activa el enfocado; al
cerrarla con MENÚ, las flechas vuelven a saltar 10 s.

## Limitaciones

- En **modo nativo HLS** (ajuste "Reproductor nativo" o WebView antiguo) no
  existe la cola de episodios: anterior/siguiente retrocede o avanza 10 s,
  igual que las teclas de avance.
- En un iframe de otro origen la app no puede leer duración ni estado real;
  solo aplica comandos al `<video>` del frame.
- En TV boxes muy lentas el primer comando puede tardar hasta un ciclo de
  sondeo del ayudante (250 ms).

## Versión

- `versionCode` 90, `versionName` 2.87.
- APK: `app/build/outputs/apk/perf/app-perf.apk` (firmada con la misma clave,
  se instala como actualización de 2.86).
