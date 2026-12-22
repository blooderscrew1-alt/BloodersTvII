# 3.11 - NovaTV: TV en vivo y VOD (todos los conectores)

## Nuevo
Se portaron a BloodersTvII **todos los conectores de NovaTV** y se añadieron
a la app como una fuente de video más (`novatv`), con la misma mecánica que
NSRPlay, Vimeus, Unlimplay, MovieMaster y TukiPlay.

### Conectores incluidos
- **Magis** (portal en vivo y VOD, protocolo firmado con 3DES y sesión).
- **Catálogo empaquetado** (`catalog.json`, `portal.json` y respaldos).
- **MovieZone**.
- **Internet Archive / Videoteca**.
- **Xtream** (servidores propios del usuario, VOD y TV en vivo).
- **M3U** (listas propias del usuario).
- **API / JSON propio** con token opcional.
- **Addons de Stremio** (catálogo, metadatos, streams y TV).
- **TV Mundial** (IPTV-Org + Free-TV) y **TvPlus** (deportes).
- **ExtraSources / Tigre** (canales argentinos del M3U incluido).
- **Radio** (emisoras del catálogo NovaTV).

### Ajustes (Ajustes > Fuentes de video > NovaTV)
- Interruptor general **"NovaTV (TV y VOD)"** en la lista de Fuentes de video.
- **Contenido VOD (películas y series)**: activa o desactiva el catálogo VOD.
- **TV en vivo**: activa o desactiva las categorías NovaTV en la pestaña Televisión.
- **Conectores NovaTV**: cada conector se puede apagar por separado y hay un
  botón para recargar los catálogos.
- **Fuentes NovaTV**: alta y baja de servidores Xtream, listas M3U, API/JSON
  y addons de Stremio, con selección de la fuente activa.

### Pantallas
- **Películas / Series**: cuando la fuente principal es Magis se muestran
  las filas del catálogo VOD con tarjetas, estados de carga/error y reintento.
- **Detalle Magis**: sinopsis, temporadas, episodios y botón/lista de
  reproducción con resolución asíncrona del stream.
- **Búsqueda**: búsqueda escalonada en Magis con sección propia de resultados.
- **Marca visible**: en Películas, Series, Búsqueda, Detalle, Ajustes y
  Televisión las etiquetas visibles dicen **Magis** / **MAGIS** (los
  identificadores internos `novatv` se mantienen para no romper ajustes).
- **Televisión (exactamente dos filas)**: la **fila 1** muestra como primera
  tarjeta **Favoritos** (canales marcados con el corazón tanto en las listas
  IPTV como en Magis, TvPlus, TV Mundial, Addons TV y Xtream/M3U propios; los
  favoritos de Magis/NovaTV se guardan con sus datos para volver a mostrarlos y
  reproducirlos aunque se reinicie la app, con "Todos" y filtro por categoría
  en la fila 2) y luego las fuentes de TV
  con su nombre real (**Magis**, TvPlus, TV Mundial, Addons TV, Xtream/M3U
  propios y cada lista IPTV guardada por el usuario con el nombre de su lista,
  p. ej. "lista iptv 1", "lista iptv 2"). La **fila 2** muestra las
  categorías dentro de la fuente seleccionada (columnas de Magis: Deportes,
  Cine y Series, Noticias, países...; grupos de TV Mundial, Xtream, M3U,
  addons; categorías de cada lista IPTV) y los canales se cargan filtrados por
  la categoría activa, con paginación, "cargar más", reintento y resolución del
  canal al pulsar. Ya no se mezclan "Populares"/"Favoritos" ni categorías de
  listas distintas en la fila superior.
- **Reproductor**: los streams que requieren cabeceras (Referer, Origin,
  User-Agent, Cookie...) ahora las reciben desde el conector; el reproductor
  las combina con las suyas y el reintento alternativo puede cambiar el
  User-Agent (salvo que el conector imponga uno firmado, que se respeta).
- **Corrección VOD NovaTV (películas/series)**: Magis entrega una URL firmada
  por cada CDN espejo en `backupUrls`, cada una con su propio `Content-Auth`
  y `Content-License`. El primer CDN puede responder 403 aunque el título sí
  esté disponible; antes se descartaban los respaldos y se mostraba
  "Error de fuente". Ahora el reproductor conserva cada candidato con sus
  cabeceras y los recorre automáticamente al fallar el anterior.
- **Respaldo de ajustes**: exporta e importa los interruptores de NovaTV.

## Verificación
- `assembleDebug` y `assemblePerf`: BUILD SUCCESSFUL.
- APK optimizado (minificado): `dist/BloodersTv-II-v3.11.apk` (12.2 MB),
  firmado solo v2 con el mismo certificado que `dist/BloodersTv-II-v2.76.apk`
  (SHA-256 `17445c6a3fec64586df2dc747b617987a101064b2e55a2b17b0ff1b9fff96c35`).
- APK debug completo: `dist/BloodersTvII-3.11-novatv.apk` (23.3 MB).
- Assets NovaTV incluidos en ambos APK (`assets/www/data/...`, 35 entradas).
- Paquete: `com.aistudio.blooderstv.kjmnqx`, `versionCode = 114`,
  `versionName = "3.11"`.
- Nota: para firmar el build `release` con la clave oficial de AI Studio hace
  falta `my-upload-key.jks` (alias `upload`), que no está en esta máquina.
