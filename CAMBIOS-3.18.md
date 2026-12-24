# 3.18 — Botones auto-ocultables y estabilidad del reproductor nativo

## Botones de la ventana nativa
- La barra superior del reproductor nativo (título, compartir, ajuste de
  pantalla y «abrir en otra app») ahora se oculta automáticamente tras 4 s de
  inactividad, igual que los controles de ExoPlayer.
- Vuelve a mostrarse al pulsar cualquier tecla del control físico (D-pad, OK,
  teclas multimedia, Atrás) o al tocar la pantalla; cada interacción reinicia
  el temporizador.
- Al ocultarse se libera el foco de los botones para que una pulsación de OK
  no active un botón invisible.

## Estabilidad: cortes/cuelgues tras varios minutos
- **Watchdog de reproducción**: cada 3 s comprueba el estado del reproductor;
  si permanece 25 s en `BUFFERING` o con la posición congelada estando en
  reproducción, se considera colgado y se recupera automáticamente (aviso
  «La reproducción se detuvo, reconectando…»).
- **Búfer mayor y adaptado**: 15 s/45 s en equipos normales y 8 s/25 s en
  equipos low-RAM (antes 8 s/20 s), con búfer trasero para retroceder sin
  recargar.
- **Red con OkHttp** (`HttpClients.stream`): DNS con prioridad IPv4, reutiliza
  conexiones, reintenta GET ante fallos y aplica timeout de lectura de 20 s,
  evitando cuelgues silenciosos por rutas IPv6 rotas en TV boxes.
- **Reintentos HLS**: `DefaultLoadErrorHandlingPolicy(5)` reintenta con espera
  creciente fallos transitorios de playlist/segmento antes de dar error.
- **Renovación de enlace caducado**: si se agotan todos los servidores/enlaces
  (por ejemplo, tokens HLS caducados tras minutos), se vuelve a resolver la
  página del proveedor (hasta 2 intentos) y se reanuda en la misma posición.
  Cubierto para TMDB (FacilitoPlay/MovieMaster/TukiPlay), Unlimplay, Vimeus y
  genéricos.
- El contador de reintentos solo se reinicia tras 20 s de reproducción sana,
  evitando bucles de «READY → atasco → READY».
- El watchdog se detiene al salir de la actividad y se reanuda al volver.

## Archivos
- `app/src/main/java/com/example/player/NativeHlsActivity.kt`
- `app/src/main/java/com/example/data/network/HttpClients.kt`
- `app/src/main/java/com/example/webplayer/PlayerWebActivity.kt`
- `app/src/main/java/com/example/ui/screens/TmdbEmbedDetailScreen.kt`
- `app/build.gradle.kts` (`versionCode = 121`, `versionName = "3.18"`)

## Verificación
- `testDebugUnitTest`: **BUILD SUCCESSFUL**.
- `assemblePerf`: **BUILD SUCCESSFUL**.
- APK copiado a `dist/BloodersTv-II-v3.18.apk` (12 820 986 bytes).
- Paquete `com.aistudio.blooderstv.kjmnqx`, `versionCode = 121`,
  `versionName = "3.18"`.
- SHA-256 del APK:
  `E37AAE18C2A0089078DFD305C2E23E48EA325B6491585EAD78E5D6CF9951DF6F`.
