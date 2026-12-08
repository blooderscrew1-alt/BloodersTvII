# BloodersTv II 2.95 - Fluidez en dispositivos de gama baja

Esta versión mantiene **todas las funciones y características** de la 2.94 y se centra solo en rendimiento.

## Optimizaciones aplicadas

- **Vista previa web reutilizable:** el mini reproductor de canales iframe ya no crea y destruye un `WebView` cada vez que cambias de canal. Ahora se reutiliza el mismo `WebView` y solo se carga la página nueva. Esto reduce mucho los tirones al zapear en TV Boxes con poca RAM.
- **Retardo breve al zapear:** las vistas previas esperan 180 ms antes de cargar, de modo que los canales por los que solo pasas el cursor no descargan páginas completas.
- **Imágenes con tamaño controlado:** los pósters de detalles (IPTV, NSRPlay, Vimeus, Unlimplay, TukiPlay y MovieMaster), el historial "Continuar viendo" y los logos pequeños del televisor ahora se decodifican al tamaño real mostrado. Evita bitmaps grandes en memoria y reduce el consumo de RAM.
- **Listas más estables:** se añadieron claves fijas a las listas de canales y a la lista de episodios del reproductor web, para que Compose reutilice filas al desplazarse o cambiar de selección.
- **Categorías calculadas una sola vez:** las listas de categorías de Películas y Series se memorizan en lugar de recalcularse en cada recomposición.
- **Sin cambios de funciones:** no se quitaron botones, proveedores, controles, ni ajustes.

## Archivos principales

- `app/src/main/java/com/example/webplayer/EmbedPreviewView.kt`
- `app/src/main/java/com/example/ui/components/ContinueWatchingGrid.kt`
- `app/src/main/java/com/example/ui/components/SizedImageRequest.kt` (reutilizado)
- `app/src/main/java/com/example/ui/screens/IptvSeriesDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/NsrPlayDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/TmdbEmbedDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/UnlimplayDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/VimeusDetailScreen.kt`
- `app/src/main/java/com/example/ui/screens/TelevisionScreen.kt`
- `app/src/main/java/com/example/ui/screens/MoviesScreen.kt`
- `app/src/main/java/com/example/ui/screens/SeriesScreen.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/build.gradle.kts` (versión 2.95, versionCode 98)

## Verificación final

- `testDebugUnitTest`: 38 pruebas, todas correctas. Se ajustaron las pruebas de persistencia para esperar a la carga asíncrona de ajustes (la optimización que evita bloquear el primer frame).
- El APK se verificó con `aapt2` (paquete `com.aistudio.blooderstv.kjmnqx`, versión 2.95, `versionCode 98`) y `apksigner` (firma válida).

## APK

- `app/build/outputs/apk/release/app-release.apk` (2.95, versionCode 98).
- Copia en la raíz del workspace: `BloodersTvII-2.95.apk`.
