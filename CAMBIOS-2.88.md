# BloodersTv II 2.88 – Listas IPTV con formato iframe

## Qué cambia

La app acepta listas M3U cuyas entradas son un embed HTML en vez de un stream
directo, como esta:

```
#EXTM3U

#EXTINF:-1, ESPN PREMIUM LAT
<iframe src="https://embed.saohgdasregions.fun/embed/espnpremium.php" width="100%" height="100%" scrolling="no" frameborder="0" allowfullscreen="true"></iframe>
```

Antes estas entradas se guardaban con el `<iframe ...>` completo como URL y
ExoPlayer fallaba al intentar reproducirlas.

### Parser (`M3uParser.kt`)

- Detecta el bloque `<iframe …>` en la línea de URL, extrae su `src` y lo
  guarda como `streamUrl`.
- `&amp;` se decodifica a `&`, para que los embeds con varios parámetros
  funcionen.
- `PlaylistItem.isEmbed` marca la entrada y se persiste en el JSON de canales
  (`IptvRepository`), así sobrevive a reinicios y a listas ya importadas.

### Reproducción

Las entradas iframe se abren con `PlayerWebActivity.openEmbed(...)` en modo
iframe del proveedor, nunca con ExoPlayer:

| Pantalla | Comportamiento |
|---|---|
| `MainActivity.startPlayback` | Películas, series y búsqueda abren el WebView |
| `TelevisionScreen` | El canal embebido muestra una tarjeta "Reproductor Web" en la vista previa y al pulsarla se abre el player |
| `FullscreenPlayerScreen.switchTo` | Cierra el player nativo y abre el WebView |
| `PlaylistsScreen` / importación | Acepta la lista sin cambios (mismo parser) |

La vista previa del canal embebido **no** abre el WebView automáticamente al
entrar a TV ni al restaurar el último canal: solo se muestra la tarjeta. Así el
arranque de la app no salta a pantalla completa.

### Escudos publicitarios

Estos embeds (`embed.<host>/embed/<canal>.php`) usan la misma pila de uqload
que Vimeus: su script de "cebo" de publicidad es lo que arranca el video, y si
se bloquea la página muestra *"disable ADBlock plugin and allow pop-ups"*.
Por eso `openEmbed` desactiva los escudos cosméticos integrados
(`ext_ublock_video`, `ext_popup_redirect_shield` y el shim de `window.open`),
igual que ya se hacía en Vimeus y FacilitoPlay.

### Anterior / siguiente

`openEmbed` acepta ahora una cola (`queueUrls`, `queueTitles`, `queueIndex`).
Con ella los botones multimedia **anterior/siguiente** del control cambian de
canal o de episodio sin salir del reproductor web:

- Canales embebidos de TV: se encola el resto de canales embebidos de la misma
  categoría (`TelevisionScreen`).
- Series: se encola la lista de episodios (`MainActivity`, `FullscreenPlayerScreen`).
- Solo se encadenan entradas que también son embeds; una vecina nativa no se
  puede reproducir dentro del WebView.

Los demás botones del control (play/pausa, avance/retroceso, flechas, OK y
MENÚ) siguen funcionando igual que en 2.87 porque el camino web es el mismo.

## Limitaciones

- El embed es una página del proveedor: si está caída o cambia de dominio, el
  canal no carga. No hay fallback nativo porque no existe stream HLS.
- Con el control remoto, los controles propios del embed (calidad, servidores)
  están dentro de un iframe de otro origen: se alcanzan con el **modo puntero**
  (tecla MENÚ).
- Avance/retroceso dentro del embed depende de que su `<video>` acepte
  `currentTime`; en transmisiones en vivo no aplica.

## Versión

- `versionCode` 91, `versionName` 2.88.
- APK: `app/build/outputs/apk/perf/app-perf.apk`, firmada con la misma clave
  (se instala como actualización de 2.87).
