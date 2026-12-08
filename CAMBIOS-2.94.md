# BloodersTv II 2.94 - Listas ocultas, reanudación y capítulos

## Qué cambia

### 1. Ocultar listas IPTV sin borrarlas

El gestor de listas tiene un nuevo botón **ojo** junto a Editar y Copiar enlace.
Una lista oculta sigue guardada con todos sus canales y categorías, pero deja
de aparecer en Television, Películas, Series, Adultos y Búsqueda. Pulsando el
mismo botón se vuelve a mostrar. El estado también se conserva en los respaldos.

### 2. Reanudar después de salir de la app

Al salir de la app el reproductor ya no se detiene por completo: solo se pone en
pausa y mantiene la fuente preparada, así que al volver se reproduce con Play
sin mostrar `Source error`. Además, si ExoPlayer queda en estado inactivo o
reporta un error de fuente, se vuelve a adjuntar el vídeo antes de prepararlo de
nuevo (con un máximo de dos reintentos), en lugar de llamar solo a `prepare()`.

Las tarjetas de **Continuar viendo** resuelven la entrada completa de la lista
(no solo el pequeño fragmento del historial), por lo que se conservan el tipo de
reproducción web, la categoría y el origen. Los enlaces incrustados que antes
terminaban en `source error` vuelven a abrirse en el reproductor web.

### 3. Lista de capítulos en series

El botón «Lista de canales» del reproductor muestra ahora **Lista de
capítulos** cuando se reproduce una serie IPTV. La lista incluye todos los
capítulos de la serie, marcando el actual y los ya vistos.

Los reproductores web (NSRPlay, Vimeus, Unlimplay, FacilitoPlay, MovieMaster y
TukiPlay) también reciben el botón **Lista de capítulos** en la barra superior
cuando el contenido es una serie. Con el D-pad se recorre la lista y OK abre el
capítulo seleccionado.

## Archivos principales

- `data/model/PlaylistItem.kt`
- `data/repository/IptvRepository.kt`
- `data/player/SmartPlayerManager.kt`
- `data/iptv/IptvSeriesGrouping.kt`
- `data/backup/SettingsBackupManager.kt`
- `MainActivity.kt`
- `ui/screens/PlaylistsScreen.kt`
- `ui/screens/FullscreenPlayerScreen.kt`
- `ui/screens/MoviesScreen.kt`
- `ui/screens/SeriesScreen.kt`
- `webplayer/PlayerWebActivity.kt`
- `app/build.gradle.kts` (versión 2.94, versionCode 97)
- `app/proguard-rules.pro` (mantiene todo el código al ofuscar, evitando APK incompletos)
