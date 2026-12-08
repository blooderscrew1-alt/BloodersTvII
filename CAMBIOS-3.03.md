# 3.03 — Filas del launcher visibles de verdad

## Causa raíz
- Los canales de Android TV (`TvProvider`) se crean por defecto con
  `COLUMN_BROWSABLE = 0`, y la app nunca llamaba a
  `requestChannelBrowsable`. El launcher mostraba los títulos
  “Recomendaciones / Canales en vivo” pero ocultaba todas sus tarjetas.
- Escribir `COLUMN_BROWSABLE` en los `ContentValues` no es una alternativa:
  el provider lanza `SecurityException` sin permiso de sistema EPG. La única
  vía válida es la petición al sistema.

## Fix principal
- `TvLauncherSync.ensureChannel` ahora llama a
  `TvContractCompat.requestChannelBrowsable` al crear el canal y también
  cuando encuentra un canal antiguo (3.01/3.02) todavía oculto, sin borrarlo
  ni perder las preferencias del usuario.
- La petición se hace una sola vez por canal y proceso
  (`conjunto sincronizado de ids`) para no martillear al launcher.
- El botón **Sincronizar ahora** de Ajustes fuerza una nueva petición de
  todas las filas (`forceChannelRequest = true`), útil si el launcher no
  reaccionó al primer intento.
- Se añade un registro `Launcher sync: seguir viendo=…, recomendaciones=…,
  canales=…` para diagnosticar desde logcat.

## Tarjetas siempre visibles
- El enlace de app del canal usa ahora un `ACTION_MAIN` real a
  `MainActivity` (antes reutilizaba un enlace `play` vacío y el mosaico
  quedaba sin salida en algunos launchers).
- Canal con `description` y texto de enlace “Abrir Blooders TV”.
- Si una entrada no tiene carátula, se publica el icono de la app en vez de
  una tarjeta sin arte (los launchers suelen descartarlas).
- Se publican `posterArt` y `thumbnail` con sus proporciones
  (`MOVIE_POSTER` / `16:9`) y `setLive(true)` en los canales.
- “Seguir viendo” de series incluye temporada y episodio, y se marca como
  `TYPE_TV_EPISODE`; las películas siguen siendo `TYPE_MOVIE`.
- El agrupado de episodios solo se ejecuta para series, no sobre todo el
  catálogo.

## Ajustes
- Texto de la sección Launcher actualizado: recuerda que el launcher puede
  requerir activar las filas en “Personalizar canales”.
- Tras sincronizar, el aviso muestra los conteos publicados y esa pista.

## Pruebas y compilación
- 56 tests unitarios OK (`TvLauncherContentTest` ampliado con metadatos de
  serie y películas sin temporada).
- Release compilada y firmada con el mismo certificado que 2.95/3.01:
  `SHA-256 d174d083cd098857ca3432d74ddc50fe71a89169dbfd41a6cba09020d51f0322`.
- Firma v2 únicamente; `minSdk 24`, `targetSdk 36`, paquete
  `com.aistudio.blooderstv.kjmnqx`.
- Manifest sin `<queries>`; único permiso añadido:
  `com.android.providers.tv.permission.WRITE_EPG_DATA` (desde 3.01).
- APK: `BloodersTvII-3.03.apk` (`versionCode 106`).
