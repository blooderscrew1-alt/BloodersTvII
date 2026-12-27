# 3.37 - Botón «Servidores» en el reproductor nativo y en Magis/NovaTV

## Elegir otro servidor de la fuente seleccionada

- **Reproductor nativo (HLS)**: nuevo botón **Servidores** en la barra
  superior del reproductor. Abre un diálogo con todos los servidores que
  ofrece la fuente seleccionada, marca el que está en reproducción y permite
  cambiar a otro manteniendo la posición actual (se reinicia el reproductor
  en el mejor enlace del servidor elegido).
- **Unlimplay**: cada enlace de `EMBEDS` conserva su idioma y servidor
  (`Latino · Vimeos`, `Español · FileLions`, `Subtitulado · ...`). Toda la
  escalera de calidad de un mismo servidor se agrupa como una sola entrada;
  si el enlace falla, el failover automático sigue con los demás enlaces de
  ese servidor y después con los siguientes.
- **TukiPlay**: además del servidor preferido (Latino/ES y servidores live
  antes que los espejos Vimeos), se resuelven en paralelo hasta 5 servidores
  de `PELIX_CONFIG` con un margen corto (1,5 s) para que un espejo lento no
  retrase la reproducción. El arranque sigue usando el mismo servidor
  preferido de siempre; los demás aparecen en el selector con su nombre
  (`Latino · StreamWish`, `Español · FileLions`, `Español · Vimeos`, ...).
- **Genéricos / TMDB / Vimeus / enlaces directos**: cada enlace se etiqueta
  con su host (`Opción 1 · host`, o solo el host si hay uno) y se agrupan por
  host cuando no hay identificador de servidor.
- **Magis / NovaTV (reproductor Compose)**: nuevo botón **Servidores** en la
  fila de acciones de pantalla completa. Lista el enlace principal y todos
  los espejos `backupUrls` con su host, marca el que está reproduciendo y
  cambia de servidor conservando la posición y las cabeceras firmadas de cada
  espejo. El failover automático continúa desde el siguiente espejo.

## Compatibilidad

- `NativeStreamCandidate` añade `serverId` y `serverName` con valores por
  defecto: los candidatos antiguos (sin identificador) se agrupan por host y
  la serialización existente sigue funcionando.
- `StreamCandidate` añade `label` opcional para los backups.
- El resto de la interfaz y funciones del reproductor no cambia.

## Verificación

- Pruebas nuevas `ServerSelectionTest`: agrupación de candidatos del mismo
  servidor (Unlimplay), servidores TukiPlay con sus enlaces, agrupación por
  host de candidatos antiguos, lista vacía/no reproducible, orden de
  servidores TukiPlay (live antes que Vimeos) y nombres/ids de Unlimplay.
- Suites unitarias completas en verde y APK `perf` compilada.
