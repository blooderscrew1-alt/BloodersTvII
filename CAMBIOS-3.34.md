# 3.34 - Búsqueda unificada, TukiPlay nativo, Ajustes contraíbles y optimización

## Búsqueda unificada (fuentes de video)

- Antes, cada fuente (NSRPlay, Vimeus, Unlimplay, FacilitoPlay, MovieMaster,
  TukiPlay, Magis) mostraba su propia sección con cabecera y estado propio: la
  misma película/serie aparecía repetida varias veces y había que recorrer
  sección por sección.
- Ahora todas las fuentes excepto IPTV se agrupan en un único resultado por
  título (normalizado sin acentos ni puntuación, separando película y serie):
  - `app/src/main/java/com/example/data/search/UnifiedSearch.kt` (nuevo):
    agrupación, orden de fuentes según lo configurado en Ajustes
    (Fuentes de video: activas, orden y visibilidad) y etiquetas.
  - Al pulsar el resultado se abre una ficha a pantalla completa con el póster
    de la película/serie, el título, año, nota, sinopsis y, en la parte
    inferior, un carrusel con los cuadros de portada de cada fuente (etiqueta
    del nombre de la fuente, insignia VISTO si procede, foco con escala y
    borde). El orden de los cuadros sigue el orden de fuentes de Ajustes.
    - `app/src/main/java/com/example/ui/screens/UnifiedSearchDetailScreen.kt`
      (nuevo).
  - Un carrusel único "FUENTES" sustituye a las secciones por proveedor en
    `SearchScreen`; los errores de cada proveedor se muestran como avisos con
    botón de reintentar.
- El cuadro de búsqueda de contenido vuelve al `OutlinedTextField` clásico:
  es la excepción pedida al teclado diferido de 3.33, así que el mando lo
  selecciona directamente y abre el teclado al pulsarlo (igual que antes).
- En la ficha unificada solo se muestra un cuadro por fuente: dos entradas del
  mismo proveedor con el mismo título colapsan en una sola (antes rompería el
  carrusel por clave duplicada).

## TukiPlay con el reproductor nativo

- Diagnóstico del flujo real de tukiplay.com: `PELIX_CONFIG` en la página del
  embed (servidores por idioma), `POST /edge-data` con token (devuelve
  `stream_url`, `cdn_url` y cookie `PHPSESSID`) y página clean-player con
  `data-config` (URL del CDN fresco, proxy y cabeceras Referer/Origin/UA).
- Causa raíz por la que no reproducía: el extractor genérico se quedaba con el
  CDN crudo de `PELIX_CONFIG` sin cabeceras y cortocircuitaba el flujo de la
  web. Ahora el flujo de la web va primero y la extracción genérica es solo el
  último recurso.
- Flujo implementado en `NativeHlsResolver`: servidor Latino/ES más popular →
  `POST /edge-data` (con cookie jar en memoria) → clean-player → candidatos en
  este orden: proxy del reproductor (con cookie y cabeceras), `src` del
  `data-config` (Referer/Origin/UA propios), `cdn_url` de edge y extras de
  `PELIX_CONFIG`; con fallback al enlace directo del servidor.
- `NativeHlsCandidate` gana los campos `cookie` y `exactHeaders`: el reproductor
  nativo envía la cookie (`OkHttpDataSource`) y el failover no re-intenta el
  mismo candidato con "alternate headers" cuando exige cabeceras exactas.
- Nuevo test `TukiPlayCandidatesTest` (8 pruebas Robolectric) que cubre el
  `data-config`, el orden de candidatos, duplicados y la serialización.

## Ajustes contraíbles

- Todas las tarjetas de Ajustes (`SettingsCard`) son contraíbles para ahorrar
  espacio: cabecera enfocable con el mando, chevron indicador y contenido solo
  compuesto cuando está desplegada. Contraídas por defecto.
- Afecta también a Actualizaciones, Copia de seguridad, Extensiones, NovaTV,
  NSRPlay, TMDB embeds, Unlimplay y Vimeus.
- La comprobación silenciosa de actualizaciones se hace al desplegar la tarjeta
  de Actualizaciones (antes se disparaba al abrir Ajustes).

## Fluidez y recursos (auditoría)

- Historial durante la reproducción: se persistía cada 3 s, y cada escritura
  re-serializaba el historial completo en `SharedPreferences` y re-lanzaba la
  sincronización con el launcher de Android TV (consultas al TvProvider y
  reescritura de filas) varias veces por minuto. Ahora el historial se guarda
  cada 15 s manteniendo la posición exacta en memoria (se escribe al salir del
  reproductor).
- Sincronización con el launcher (`MainActivity` + `TvLauncherSync`):
  - Firma de los datos que el launcher muestra (historial con posición
    agrupada en minutos, favoritos, opciones, historial web): si no cambia, no
    se re-sincroniza. Antes, cada tick de progreso volvía a escribir todas las
    filas del TvProvider aunque fueran idénticas.
  - Dentro de `TvLauncherSync`, cada tabla (Seguir viendo, recomendaciones,
    canales en vivo, favoritos) se reconcilia solo si sus filas deseadas
    cambiaron desde la última sincronización.
- Conectores NovaTV (`Http`): los clientes OkHttp con timeout por petición se
  cachean en lugar de construir uno por llamada.
- Pruebas: cada clase de test corre ahora en su propia JVM (`forkEvery = 1` en
  `app/build.gradle.kts`). Compartiendo JVM, el test de humo de `MainActivity`
  seguido de los tests de PlayerAdBlocker dejaba estado estático que hacía que
  los tests Compose posteriores (`TvOutlinedTextFieldTest`) nunca llegaran a
  "idle" (`AppNotIdleException`) — pasaban en aislado y fallaban en la suite.

## Archivos

- `app/src/main/java/com/example/data/search/UnifiedSearch.kt` (nuevo)
- `app/src/main/java/com/example/ui/screens/UnifiedSearchDetailScreen.kt` (nuevo)
- `app/src/main/java/com/example/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/example/ui/components/TvOutlinedTextField.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeHlsResolver.kt`
- `app/src/main/java/com/example/data/nativeplayer/NativeStreamCandidate.kt`
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/ui/screens/FullscreenPlayerScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/data/tv/TvLauncherSync.kt`
- `app/src/main/java/com/example/data/novatv/connectors/Http.kt`
- `app/src/test/java/com/example/data/nativeplayer/TukiPlayCandidatesTest.kt` (nuevo)
- `app/build.gradle.kts` (`versionCode = 137`, `versionName = "3.34"`)

## Verificación

- `gradlew :app:testDebugUnitTest`: **BUILD SUCCESSFUL** (24 suites, 155
  pruebas, 0 fallos; cada clase en su propia JVM).
- `gradlew :app:assemblePerf`: **BUILD SUCCESSFUL**.
- APK en `dist/BloodersTv-II-v3.34.apk` (versionCode 137, versionName 3.34,
  firmado con `debug.keystore`, 12 903 290 bytes, SHA-256
  `1e0009fca63fb81ede11367d09373b8775e068db4be1b0de56566159c5110375`), con
  `dist/update.json` actualizado (versionCode 137) para el actualizador
  in-app.
- Sin TV box ni emulador conectado: pendiente probar en el dispositivo la
  ficha unificada con el mando, la reproducción real de TukiPlay y el
  colapso de Ajustes.
